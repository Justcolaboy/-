package com.justcolaboy.boardnote.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.*
import org.opencv.imgproc.Imgproc
import de.lighti.clipper.Clipper
import de.lighti.clipper.ClipperOffset
import de.lighti.clipper.Path
import de.lighti.clipper.Paths
import de.lighti.clipper.Point.LongPoint
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.*

internal fun widerRecognitionWidth(confidence: Double, width: Int, height: Int): Int? {
    if (!(confidence < .88) || width >= 16.0 * height) return null
    val required = 32 * ceil(48.0 * width / height / 32).toInt()
    return required.coerceAtMost(768).takeIf { it > 320 }
}

internal fun compactLineMargin(confidence: Double, width: Int, height: Int): Int =
    if (confidence < .84 && width >= 1.4 * height && width <= 6.0 * height)
        (height * .16).roundToInt().coerceIn(1, 24) else 0

private const val formulaOperators = "=+-−×÷<>≤≥∈∑∫"
internal data class GlyphBox(val x: Int, val y: Int, val w: Int, val h: Int, val area: Int)
internal fun terminalDigit(text: String): Int? = if ('=' !in text) null else
    Regex("[A-Za-z][0-9](?=[\\s).,;]*$)").find(text)?.let { it.range.first + 1 }

internal fun digitPlacement(letter: GlyphBox, digit: GlyphBox): Int {
    val gap = digit.x - letter.x - letter.w
    val h = letter.h
    if (gap < -.10 * h || gap > .50 * h) return 0
    val shift = (digit.y + digit.h / 2.0 - letter.y - h / 2.0) / h
    if (digit.h.toDouble() in .30*h..1.05*h && digit.y+digit.h <= letter.y+.12*h && shift <= -.45) return -1
    if (digit.h.toDouble() in .30*h.. .86*h && digit.y+digit.h >= letter.y+h && shift >= .25) return 1
    return 0
}

internal fun findGlyph(boxes: List<GlyphBox>, x: Double, height: Int, tolerance: Double): GlyphBox? =
    boxes.singleOrNull {
        it.w <= .9*height && it.h.toDouble() in .18*height.. .90*height && it.area >= 4 &&
            (x in (it.x-.06*height)..(it.x+it.w+.06*height) || abs(it.x+it.w/2.0-x) <= tolerance)
    }
internal fun hasFormulaStructure(text: String): Boolean =
    text.any { it in 'a'..'z' || it in 'A'..'Z' || it in 'α'..'ω' } &&
        text.any { it in formulaOperators } && text.none { it in '\u4e00'..'\u9fff' }

internal fun keepsMathSymbols(before: String, after: String): Boolean {
    val important = formulaOperators + "→←⇒⇔↔≠'′″₀₁₂₃₄₅₆₇₈₉⁰¹²³⁴⁵⁶⁷⁸⁹^_0123456789:："
    fun protected(char: Char) = char in important || char in 'a'..'z' || char in 'A'..'Z' || char in 'α'..'ω'
    val required = before.filter(::protected)
    val candidate = after.filter(::protected)
    var index = 0
    for (symbol in candidate) if (index < required.length && required[index] == symbol) index++
    return index == required.length
}

internal fun addedPrimeIndex(before: String, after: String): Int? {
    if (after.length != before.length + 1) return null
    return (1 until after.lastIndex).singleOrNull { i ->
        after[i] in "'′" && after[i - 1] in "fFgGhH" && after[i + 1] == '(' &&
            after.removeRange(i, i + 1) == before
    }
}

internal fun acceptJoinedRecovery(text: String, confidence: Double, readable: List<String>): Boolean {
    if (confidence < .88 || text.isBlank()) return false
    var offset = 0
    var retained = 0
    for (part in readable) {
        val start = text.indexOf(part, offset)
        if (start < 0) return false
        offset = start + part.length
        retained += part.count { !it.isWhitespace() }
    }
    return text.count { !it.isWhitespace() } > retained
}

internal fun joinUncertainMath(first: String, second: String, firstConfidence: Double,
    secondConfidence: Double, gapInHeights: Double): String? {
    val symbols = "=+−-×÷<>≤≥∈∉∃∀∑∏∫√"
    fun symbolsIn(text: String) = text.count { it in symbols }
    return if (firstConfidence < .83 && secondConfidence < .83 && gapInHeights in -.15.. .22 &&
        first.length >= 6 && second.length >= 6 && first.length + second.length >= 24 &&
        symbolsIn(first) >= 1 && symbolsIn(second) >= 1 &&
        symbolsIn(first) + symbolsIn(second) >= 3) "$first $second" else null
}

class PpOcrExecutor internal constructor(
    context: Context,
    private val improveDetailedOcr: Boolean
) : RecognitionExecutor {
    constructor(context: Context) : this(context, improveDetailedOcr = true)

    /** Recognize only the stored block polygon. No document is changed by this operation. */
    suspend fun recognizeBlock(uri: android.net.Uri, block: com.justcolaboy.boardnote.data.model.ContentBlock): String =
        sessionLock.withLock {
            val polygon = block.localRecognitionPolygon()
            check(OpenCVLoader.initLocal()) { "OpenCV 初始化失败" }
            val loaded = ImageLoader.load(app, uri, 4096) ?: error("图片无法读取")
            val rgba = Mat()
            val bgr = Mat()
            try {
                val pair = models()
                Utils.bitmapToMat(loaded.bitmap, rgba)
                Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
                val points = polygon.map {
                    Point(it[0] * bgr.cols().toDouble() / loaded.originalWidth,
                        it[1] * bgr.rows().toDouble() / loaded.originalHeight)
                }.toTypedArray()
                pair.first.use { det ->
                    pair.second.use { rec ->
                        // A merged region can contain multiple lines. Detect inside its rectified
                        // crop, keeping every candidate inside the original block boundary.
                        val width = max(2, max(hypot(points[1].x-points[0].x, points[1].y-points[0].y),
                            hypot(points[2].x-points[3].x, points[2].y-points[3].y)).roundToInt())
                        val height = max(2, max(hypot(points[3].x-points[0].x, points[3].y-points[0].y),
                            hypot(points[2].x-points[1].x, points[2].y-points[1].y)).roundToInt())
                        val src = MatOfPoint2f(*points)
                        val dst = MatOfPoint2f(Point(0.0,0.0), Point(width-1.0,0.0),
                            Point(width-1.0,height-1.0), Point(0.0,height-1.0))
                        val transform = Imgproc.getPerspectiveTransform(src, dst)
                        val crop = Mat()
                        try {
                            Imgproc.warpPerspective(bgr, crop, transform, Size(width.toDouble(), height.toDouble()),
                                Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
                            currentCoroutineContext().ensureActive()
                            if (height > width * .45 && height >= 60) {
                                val boxes = detect(det, crop).sortedWith(compareBy({ it.minOf { p -> p.y } }, { it.minOf { p -> p.x } }))
                                boxes.map { box -> recognize(rec, crop, box, true).first }.filter { it.isNotBlank() }.joinToString("\n")
                            } else recognize(rec, crop, arrayOf(Point(0.0,0.0), Point(width-1.0,0.0),
                                Point(width-1.0,height-1.0), Point(0.0,height-1.0)), true).first
                        } finally { src.release(); dst.release(); transform.release(); crop.release() }
                    }
                }
            } finally { labels = emptyList(); rgba.release(); bgr.release(); loaded.bitmap.recycle() }
        }

    private data class LinePrediction(val text: String, val scoreSum: Double, val tokenCount: Int,
        val peaks: List<Int> = emptyList(), val primeMass: FloatArray = FloatArray(0)) {
        val confidence: Double get() = if (tokenCount == 0) 0.0 else scoreSum / tokenCount
    }

    private data class RecognizedLine(val polygon: Array<Point>, val text: String, val confidence: Double)

    private val app = context.applicationContext
    private val env by lazy { OrtEnvironment.getEnvironment() }
    private val sessionLock = Mutex()
    private var labels: List<String> = emptyList()

    private fun asset(name: String) = app.assets.open("ocr/$name").use { it.readBytes() }

    private fun models(): Pair<OrtSession, OrtSession> {

        check(OpenCVLoader.initLocal()) { "OpenCV 初始化失败" }
        val manifest = Json.parseToJsonElement(asset("model_manifest.json").decodeToString()).jsonObject
        val models = manifest.getValue("models").jsonObject
        fun verified(name: String, expected: String): ByteArray {
            val bytes = asset(name)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            require(hash == expected) { "模型文件校验失败 $name" }
            return bytes
        }
        fun model(key: String): ByteArray {
            val info = models.getValue(key).jsonObject
            return verified(info.getValue("file").jsonPrimitive.content, info.getValue("sha256").jsonPrimitive.content)
        }
        val assets = manifest.getValue("assets") as JsonArray
        val dictionary = assets.map { it.jsonObject }.first { it.getValue("file").jsonPrimitive.content == "character_dict.txt" }
        labels = listOf("") + verified("character_dict.txt", dictionary.getValue("sha256").jsonPrimitive.content)
            .decodeToString().trimEnd('\n', '\r').split('\n').map { it.trimEnd('\r') } + " "
        require(labels.size == 18710) { "字典长度不匹配" }
        val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
        return options.use {
            val det = env.createSession(model("det"), it)
            try {
                val rec = env.createSession(model("rec"), it)
                det to rec
            } catch (e: Exception) {
                det.close()
                throw e
            }
        }
    }

    override suspend fun execute(request: RecognitionRequest): RecognitionOutcome = sessionLock.withLock {
        val pair = try { models() } catch (e: CancellationException) { throw e }
        catch (e: Exception) { return RecognitionOutcome.Failure("MODEL_LOAD_FAILED", e.message.orEmpty(), true) }
        try {
            pair.first.use { det -> pair.second.use { rec -> recognizePage(request, det to rec) } }
        } finally {
            labels = emptyList()
        }
    }

    private suspend fun recognizePage(request: RecognitionRequest, pair: Pair<OrtSession, OrtSession>): RecognitionOutcome {
        val loaded = ImageLoader.load(app, request.imageUri, 2048)
            ?: return RecognitionOutcome.Failure("INVALID_IMAGE", "图片无法解码", false)
        val rgba = Mat()
        val bgr = Mat()
        try {
            Utils.bitmapToMat(loaded.bitmap, rgba)
            Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
            val boardPoints = request.quad.chunked(2).map {
                Point(it[0] * bgr.cols().toDouble() / loaded.originalWidth,
                    it[1] * bgr.rows().toDouble() / loaded.originalHeight)
            }
            val board = MatOfPoint2f(*boardPoints.toTypedArray())
            val enhanced = request.detailMode && improveDetailedOcr
            fun insideBoard(box: Array<Point>): Boolean {
                val center = Point(box.sumOf { it.x } / 4, box.sumOf { it.y } / 4)
                return Imgproc.pointPolygonTest(board, center, false) >= 0
            }
            val recovered: List<Array<Point>>
            val boxes = try {
                val candidates = if (request.detailMode) detectSelectedBoard(pair.first, bgr, boardPoints)
                    else detect(pair.first, bgr)
                recovered = if (enhanced) detectSelectedBoard(pair.first, bgr, boardPoints, enhanceContrast = true)
                    .filter(::insideBoard) else emptyList()
                candidates.filter(::insideBoard)
            } finally { board.release() }
            val recognitionBoxes = if (request.detailMode) {
                val fragments = boxes.map { box -> LineFragment(box.map { LinePoint(it.x, it.y) }) }
                mergeLineFragments(fragments).map { fragment ->
                    fragment.points.map { Point(it.x.coerceIn(0.0, bgr.cols().toDouble()),
                        it.y.coerceIn(0.0, bgr.rows().toDouble())) }.toTypedArray()
                }
            } else boxes
            val lines = mutableListOf<RecognizedLine>()
            for (box in recognitionBoxes) {
                currentCoroutineContext().ensureActive()
                val (text, confidence) = recognize(pair.second, bgr, box, enhanced)
                if (request.detailMode && text.isBlank()) continue
                lines += RecognizedLine(box, text, confidence)
            }
            if (!request.detailMode) {
                val fragments = boxes.mapIndexed { index, box ->
                    LineFragment(box.map { LinePoint(it.x, it.y) }, listOf(index))
                }
                val recoveredLines = mergeLineFragments(fragments).filter { merged -> fragments.none { it === merged } }
                val originals = lines.toList()
                fun replace(members: List<RecognizedLine>, replacement: RecognizedLine) {
                    val insertion = members.minOf { lines.indexOf(it) }
                    lines.removeAll(members.toSet())
                    lines.add(insertion, replacement)
                }
                for (merged in recoveredLines.take(12)) {
                    val polygon = merged.points.map { Point(it.x.coerceIn(0.0, bgr.cols().toDouble()),
                        it.y.coerceIn(0.0, bgr.rows().toDouble())) }.toTypedArray()
                    val region = MatOfPoint2f(*polygon)
                    val inside = merged.members.map(originals::get)
                    val hasOther = try {
                        originals.any { line ->
                            val center = Point(line.polygon.sumOf { it.x } / 4, line.polygon.sumOf { it.y } / 4)
                            line !in inside && Imgproc.pointPolygonTest(region, center, false) >= 0
                        }
                    } finally { region.release() }
                    if (hasOther || inside.any { it !in lines }) continue
                    if (inside.size == 2) {
                        val (left, right) = inside.sortedBy { line -> line.polygon.sumOf { it.x } }
                        fun height(line: RecognizedLine): Double {
                            val a = line.polygon[0]
                            val b = line.polygon[3]
                            return kotlin.math.hypot(a.x - b.x, a.y - b.y)
                        }
                        val height = minOf(height(left), height(right))
                        val gap = (right.polygon.minOf { it.x } - left.polygon.maxOf { it.x }) / height
                        val joined = joinUncertainMath(left.text, right.text, left.confidence, right.confidence, gap)
                        if (joined != null) {
                            replace(inside, RecognizedLine(polygon, joined, minOf(left.confidence, right.confidence)))
                            continue
                        }
                    }
                    if (inside.size < 2 || inside.none { it.text.isBlank() }) continue
                    currentCoroutineContext().ensureActive()
                    val (text, confidence) = recognize(pair.second, bgr, polygon, enhanced = false)
                    val readable = inside.filter { it.text.isNotBlank() }.sortedBy { it.polygon.sumOf { point -> point.x } }
                    if (!acceptJoinedRecovery(text, confidence, readable.map { it.text })) continue
                    replace(inside, RecognizedLine(polygon, text, confidence))
                }
            }
            var retries = 0
            for (box in recovered) {
                if (retries >= 12) break
                currentCoroutineContext().ensureActive()
                if (recognitionBoxes.any { sameRegion(it, box) } || lines.any { sameRegion(it.polygon, box) }) continue
                retries++
                val (text, confidence) = recognize(pair.second, bgr, box, enhanced)
                if (text.count { it.isLetterOrDigit() } > 0 && text.trim().length >= 2 && confidence >= .72) {
                    // Supplemental evidence still needs human review.
                    lines += RecognizedLine(box, text, min(confidence, .89))
                }
            }
            if (recovered.isNotEmpty()) lines.sortWith(compareBy({ it.polygon.minOf { p -> p.y } }, { it.polygon.minOf { p -> p.x } }))
            if (lines.isEmpty()) return RecognitionOutcome.Failure("NO_TEXT", "未检测到文字", true)
            val bounds = lines.map { line ->
                val box = line.polygon
                ReadingBounds(box.minOf { it.x }, box.minOf { it.y }, box.maxOf { it.x }, box.maxOf { it.y })
            }
            val blocks = readingOrder(bounds).mapIndexed { order, index ->
                val line = lines[index]
                buildJsonObject {
                    put("id", "line-%03d".format(index + 1))
                    put("type", "text")
                    put("order", order)
                    put("text", line.text)
                    put("confidence", line.confidence)
                    val suspicious = com.justcolaboy.boardnote.data.model.ContentBlock(
                        id = "", type = "text", order = order, text = line.text,
                        polygon = line.polygon.map { listOf(it.x.toFloat(), it.y.toFloat()) }
                    ).suspiciousLength()
                    put("review_state", if (line.confidence >= .9 && !suspicious) "accepted" else "pending")
                    put("polygon", buildJsonArray {
                        line.polygon.forEach { p -> add(buildJsonArray {
                            add(JsonPrimitive((p.x * loaded.originalWidth / bgr.cols()).coerceIn(0.0, loaded.originalWidth.toDouble())))
                            add(JsonPrimitive((p.y * loaded.originalHeight / bgr.rows()).coerceIn(0.0, loaded.originalHeight.toDouble())))
                        }) }
                    })
                }
            }
            val raw = buildJsonObject {
                put("schema_version", "0.1")
                put("status", "ok")
                put("image", buildJsonObject {
                    put("id", request.source.noteId)
                    put("path", request.source.imagePath)
                    put("width", loaded.originalWidth)
                    put("height", loaded.originalHeight)
                    put("orientation", "upright")
                })
                put("blocks", JsonArray(blocks))
                put("error", kotlinx.serialization.json.JsonNull)
            }.toString()
            return RecognitionOutcome.Success(request.source, raw)
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { return RecognitionOutcome.Failure("INFERENCE_FAILED", e.message.orEmpty(), true) }
        finally { rgba.release(); bgr.release(); loaded.bitmap.recycle() }
    }

    private fun run(session: OrtSession, data: FloatArray, shape: LongArray): Any {
        require(session.inputNames == setOf("x") && session.outputNames == setOf("fetch_name_0"))
        OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).use { tensor ->
            session.run(mapOf("x" to tensor)).use { result -> return result[0].value }
        }
    }

    private fun tensor(image: Mat, mean: FloatArray, std: FloatArray): FloatArray {
        val pixels = ByteArray(image.rows() * image.cols() * 3)
        image.get(0, 0, pixels)
        val count = image.rows() * image.cols()
        return FloatArray(count * 3) { i ->
            val channel = i / count
            ((pixels[(i % count) * 3 + channel].toInt() and 255) / 255f - mean[channel]) / std[channel]
        }
    }

    private suspend fun detectSelectedBoard(
        session: OrtSession, image: Mat, points: List<Point>, enhanceContrast: Boolean = false
    ): List<Array<Point>> {
        val bounds = boardDetectionBounds(image.cols(), image.rows(), points.map { it.x to it.y })
            ?: return if (enhanceContrast) emptyList() else detect(session, image)
        val region = image.submat(bounds.top, bounds.bottom, bounds.left, bounds.right)
        val balanced = Mat()
        return try {
            if (enhanceContrast) balanceLocalContrast(region, balanced)
            currentCoroutineContext().ensureActive()
            detect(session, if (enhanceContrast) balanced else region, sideLimit = 1280).map { box ->
                Array(box.size) { i -> Point(box[i].x + bounds.left, box[i].y + bounds.top) }
            }
        } finally {
            region.release()
            balanced.release()
        }
    }

    private fun balanceLocalContrast(image: Mat, result: Mat) {
        val lab = Mat()
        val luminance = Mat()
        val enhancer = Imgproc.createCLAHE(2.0, Size(8.0, 8.0))
        try {
            Imgproc.cvtColor(image, lab, Imgproc.COLOR_BGR2Lab)
            Core.extractChannel(lab, luminance, 0)
            enhancer.apply(luminance, luminance)
            Core.insertChannel(luminance, lab, 0)
            Imgproc.cvtColor(lab, result, Imgproc.COLOR_Lab2BGR)
        } finally {
            enhancer.collectGarbage()
            enhancer.clear()
            luminance.release()
            lab.release()
        }
    }

    private fun sameRegion(a: Array<Point>, b: Array<Point>): Boolean {
        if (a.maxOf { it.x } <= b.minOf { it.x } || b.maxOf { it.x } <= a.minOf { it.x } ||
            a.maxOf { it.y } <= b.minOf { it.y } || b.maxOf { it.y } <= a.minOf { it.y }) return false
        val first = MatOfPoint2f(*a)
        val second = MatOfPoint2f(*b)
        val intersection = Mat()
        return try {
            val smaller = min(Imgproc.contourArea(first), Imgproc.contourArea(second))
            smaller > 0 && Imgproc.intersectConvexConvex(first, second, intersection) >= .32 * smaller
        } finally {
            first.release()
            second.release()
            intersection.release()
        }
    }

    private fun detect(session: OrtSession, image: Mat, sideLimit: Int = 960): List<Array<Point>> {
        val scale = min(1.0, sideLimit.toDouble() / max(image.cols(), image.rows()))
        fun dimension(n: Int) = max(32, (floor(n * scale).div(32).roundToInt() * 32))
        val w = dimension(image.cols())
        val h = dimension(image.rows())
        val resized = Mat()
        val mask = Mat(h, w, CvType.CV_8UC1)
        val contours = mutableListOf<MatOfPoint>()
        val hierarchy = Mat()
        try {
            Imgproc.resize(image, resized, Size(w.toDouble(), h.toDouble()))
            @Suppress("UNCHECKED_CAST")
            val output = run(session, tensor(resized, floatArrayOf(.485f,.456f,.406f), floatArrayOf(.229f,.224f,.225f)),
                longArrayOf(1,3,h.toLong(),w.toLong())) as Array<Array<Array<FloatArray>>>
            val prob = output[0][0]
            require(prob.size == h && prob[0].size == w)
            mask.put(0, 0, ByteArray(w*h) { i -> if (prob[i/w][i%w] > .2f) 255.toByte() else 0 })
            Imgproc.findContours(mask, contours, hierarchy, Imgproc.RETR_LIST, Imgproc.CHAIN_APPROX_SIMPLE)
            val boxes = mutableListOf<Array<Point>>()
            for (contour in contours.take(3000)) {
                val points = MatOfPoint2f(*contour.toArray())
                try {
                    val rect = Imgproc.minAreaRect(points)
                    if (min(rect.size.width, rect.size.height) < 3) continue
                    val corners = Array(4) { Point() }
                    rect.points(corners)
                    val x0 = corners.minOf { floor(it.x).toInt() }.coerceIn(0, w - 1)
                    val y0 = corners.minOf { floor(it.y).toInt() }.coerceIn(0, h - 1)
                    val x1 = corners.maxOf { ceil(it.x).toInt() }.coerceIn(x0, w - 1)
                    val y1 = corners.maxOf { ceil(it.y).toInt() }.coerceIn(y0, h - 1)
                    val polygon = MatOfPoint(*corners.map { Point((it.x.toInt() - x0).toDouble(), (it.y.toInt() - y0).toDouble()) }.toTypedArray())
                    val region = Mat.zeros(y1 - y0 + 1, x1 - x0 + 1, CvType.CV_8UC1)
                    try {
                        Imgproc.fillPoly(region, listOf(polygon), Scalar(1.0))
                        val localWidth = x1 - x0 + 1
                        val bytes = ByteArray(localWidth * (y1 - y0 + 1))
                        region.get(0,0,bytes)
                        var sum = 0.0
                        var count = 0
                        for (i in bytes.indices) if (bytes[i].toInt() != 0) {
                            sum += prob[y0 + i / localWidth][x0 + i % localWidth]
                            count++
                        }
                        if (count == 0 || sum/count < .45) continue
                    } finally { polygon.release(); region.release() }
                    val floatingPolygon = MatOfPoint2f(*corners)
                    val distance = try {
                        val area = abs(Imgproc.contourArea(floatingPolygon))
                        val perimeter = Imgproc.arcLength(floatingPolygon, true)
                        if (perimeter <= 0) continue
                        area * 1.4 / perimeter
                    } finally { floatingPolygon.release() }
                    val path = Path().apply {
                        corners.forEach { add(LongPoint(it.x.toLong(), it.y.toLong())) }
                    }
                    val offset = ClipperOffset()
                    offset.addPath(path, Clipper.JoinType.ROUND, Clipper.EndType.CLOSED_POLYGON)
                    val paths = Paths()
                    offset.execute(paths, distance)
                    if (paths.isEmpty()) continue
                    val offsetMat = MatOfPoint2f(*paths.flatten().map { Point(it.x.toDouble(), it.y.toDouble()) }.toTypedArray())
                    val expanded = try { Imgproc.minAreaRect(offsetMat) } finally { offsetMat.release() }
                    if (min(expanded.size.width, expanded.size.height) < 5) continue
                    expanded.points(corners)
                    val sorted = corners.sortedBy { it.x }
                    val left = sorted.take(2).sortedBy { it.y }
                    val right = sorted.drop(2).sortedBy { it.y }
                    boxes += arrayOf(left[0], right[0], right[1], left[1]).map {
                        Point(round(it.x * image.cols()/w).coerceIn(0.0,image.cols().toDouble()),
                            round(it.y * image.rows()/h).coerceIn(0.0,image.rows().toDouble()))
                    }.toTypedArray()
                } finally { points.release() }
            }
            return boxes.sortedWith(compareBy({ it.minOf { p -> p.y } }, { it.minOf { p -> p.x } }))
        } finally { resized.release(); mask.release(); hierarchy.release(); contours.forEach { it.release() } }
    }

    private suspend fun recognize(session: OrtSession, image: Mat, box: Array<Point>, enhanced: Boolean): Pair<String, Double> {
        fun distance(a: Point, b: Point) = hypot(a.x-b.x, a.y-b.y)
        val w = max(2, max(distance(box[0],box[1]), distance(box[3],box[2])).roundToInt())
        val h = max(2, max(distance(box[0],box[3]), distance(box[1],box[2])).roundToInt())
        val src = MatOfPoint2f(*box)
        val dst = MatOfPoint2f(Point(0.0,0.0), Point(w-1.0,0.0), Point(w-1.0,h-1.0), Point(0.0,h-1.0))
        val transform = Imgproc.getPerspectiveTransform(src, dst)
        val crop = Mat()
        try {
            Imgproc.warpPerspective(image,crop,transform,Size(w.toDouble(),h.toDouble()),Imgproc.INTER_LINEAR,Core.BORDER_REPLICATE)
            val original = recognizeLine(session, crop)
            var best = original
            widerRecognitionWidth(original.confidence, w, h)?.let { requiredWidth ->
                currentCoroutineContext().ensureActive()
                val wider = recognizeCrop(session, crop, requiredWidth)
                val prime = addedPrimeIndex(original.text, wider.text)
                val confirmedPrime = prime != null && original.peaks.size == original.text.length &&
                    wider.peaks.size == wider.text.length && wider.primeMass[wider.peaks[prime]] >= .50f &&
                    (original.peaks[prime-1]..original.peaks[prime]).any { original.primeMass[it] >= .30f }
                if (isClearer(original, best, wider) || confirmedPrime) best = wider
            }
            val margin = compactLineMargin(best.confidence, w, h)
            if (margin > 0 && hasFormulaStructure(best.text)) {
                currentCoroutineContext().ensureActive()
                val padded = Mat()
                val corners = MatOfPoint2f(Point(0.0, margin.toDouble()), Point(w-1.0, margin.toDouble()),
                    Point(w-1.0, h-1.0+margin), Point(0.0, h-1.0+margin))
                val paddedTransform = Imgproc.getPerspectiveTransform(src, corners)
                try {
                    Imgproc.warpPerspective(image, padded, paddedTransform, Size(w.toDouble(), (h+2*margin).toDouble()),
                        Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
                    val candidate = recognizeCrop(session, padded)
                    if (keepsMathSymbols(best.text, candidate.text) && isClearer(original, best, candidate)) best = candidate
                } finally {
                    padded.release()
                    corners.release()
                    paddedTransform.release()
                }
            }
            if (enhanced && original.confidence < .88 && w < 16.0 * h) {
                if (best.confidence < .88) {
                    val adjusted = Mat()
                    try {
                        if (stretchContrast(crop, adjusted)) {
                            currentCoroutineContext().ensureActive()
                            val contrasted = recognizeCrop(session, adjusted)
                            if (isClearer(original, best, contrasted)) best = contrasted
                        }
                    } finally { adjusted.release() }
                }
            }
            val position = terminalDigit(best.text)
            val text = if (position != null && w < 16.0*h) {
                val width = max(320, 32 * ceil(48.0*w/h/32).toInt()).coerceAtMost(768)
                val aligned = recognizeCrop(session, crop, width)
                visualDigit(crop, best.text, position, aligned, width)
            } else best.text
            return text to best.confidence
        } finally {
            src.release(); dst.release(); transform.release(); crop.release()
        }
    }

    private fun isClearer(original: LinePrediction, best: LinePrediction, candidate: LinePrediction): Boolean =
        candidate.text.isNotBlank() && candidate.tokenCount * 5 >= original.tokenCount * 4 &&
            candidate.confidence >= max(.50, best.confidence + .06)

    private fun visualDigit(crop: Mat, text: String, digit: Int, aligned: LinePrediction, width: Int): String {
        val index = terminalDigit(aligned.text) ?: return text
        if (aligned.text.substring(index - 1) != text.substring(digit - 1) ||
            aligned.peaks.size != aligned.text.length || aligned.primeMass.isEmpty()) return text
        val gray = Mat()
        val mask = Mat()
        val components = Mat()
        val stats = Mat()
        val centers = Mat()
        try {
            Imgproc.cvtColor(crop, gray, Imgproc.COLOR_BGR2GRAY)
            Imgproc.threshold(gray, mask, 0.0, 255.0, Imgproc.THRESH_BINARY or Imgproc.THRESH_OTSU)
            if (Core.mean(mask).`val`[0] > 127) Core.bitwise_not(mask, mask)
            val count = Imgproc.connectedComponentsWithStats(mask, components, stats, centers)
            if (count > 5000) return text
            val boxes = (1 until count).map { row ->
                val values = IntArray(5)
                stats.get(row, 0, values)
                GlyphBox(values[0], values[1], values[2], values[3], values[4])
            }
            val height = crop.rows()
            val usedWidth = min(width, ceil(48.0*crop.cols()/height).toInt())
            val step = width.toDouble() / aligned.primeMass.size * crop.cols() / usedWidth
            fun glyph(at: Int) = findGlyph(boxes, (aligned.peaks[at] + .5)*step, height, min(.10*height, .25*step))
            val letter = glyph(index - 1) ?: return text
            val number = glyph(index) ?: return text
            val alphabet = when (digitPlacement(letter, number)) {
                -1 -> "⁰¹²³⁴⁵⁶⁷⁸⁹"
                1 -> "₀₁₂₃₄₅₆₇₈₉"
                else -> return text
            }
            return text.replaceRange(digit, digit + 1, alphabet[text[digit] - '0'].toString())
        } finally {
            gray.release(); mask.release(); components.release(); stats.release(); centers.release()
        }
    }

    private fun stretchContrast(crop: Mat, output: Mat): Boolean {
        val gray = Mat()
        val histogram = IntArray(256)
        try {
            Imgproc.cvtColor(crop, gray, Imgproc.COLOR_BGR2GRAY)
            val pixels = ByteArray(gray.rows() * gray.cols())
            gray.get(0, 0, pixels)
            for (pixel in pixels) histogram[pixel.toInt() and 255]++
            fun percentile(fraction: Double): Int {
                val target = (pixels.size * fraction).roundToInt()
                var total = 0
                return histogram.indices.first { index ->
                    total += histogram[index]
                    total >= target
                }
            }
            val low = percentile(.10)
            val high = percentile(.97)
            if (high - low !in 12..200) return false
            val scale = 255.0 / (high - low)
            crop.convertTo(output, CvType.CV_8UC3, scale, -low * scale)
            return true
        } finally { gray.release() }
    }

    private suspend fun recognizeLine(session: OrtSession, crop: Mat): LinePrediction {
        // Split lines whose aspect ratio would force more than twofold horizontal compression.
        if (crop.cols() < 16.0 * crop.rows()) return recognizeCrop(session, crop)
        val text = StringBuilder()
        var scoreSum = 0.0
        var tokenCount = 0
        var emptySegment = false
        val cuts = longLineCuts(crop)
        for (i in 0 until cuts.lastIndex) {
            currentCoroutineContext().ensureActive()
            val segment = crop.colRange(cuts[i], cuts[i + 1])
            val prediction = try { recognizeCrop(session, segment) } finally { segment.release() }
            text.append(prediction.text)
            scoreSum += prediction.scoreSum
            tokenCount += prediction.tokenCount
            emptySegment = emptySegment || prediction.text.isBlank()
        }
        return LinePrediction(text.toString(), if (emptySegment) 0.0 else scoreSum, tokenCount)
    }

    private fun longLineCuts(crop: Mat): List<Int> {
        val width = crop.cols()
        val height = crop.rows()
        val segmentCount = ceil(width / (7.0 * height)).toInt().coerceAtMost(8)
        val center = crop.rowRange((.08 * height).roundToInt(), (.87 * height).roundToInt())
        val ink = Mat()
        val projection = Mat()
        val density = FloatArray(width)
        try {
            // Exclude top and bottom ruling, then find gaps in the middle of the writing.
            Imgproc.cvtColor(center, ink, Imgproc.COLOR_BGR2GRAY)
            Imgproc.threshold(ink, ink, 0.0, 1.0, Imgproc.THRESH_BINARY_INV or Imgproc.THRESH_OTSU)
            Core.reduce(ink, projection, 0, Core.REDUCE_AVG, CvType.CV_32F)
            Imgproc.GaussianBlur(projection, projection, Size(5.0, 1.0), 0.0)
            projection.get(0, 0, density)
        } finally {
            center.release(); ink.release(); projection.release()
        }
        val cuts = mutableListOf(0)
        for (i in 1 until segmentCount) {
            val target = i * width.toDouble() / segmentCount
            val start = max(cuts.last() + height, (target - .6 * height).roundToInt())
            val end = min(width - height, (target + .6 * height).roundToInt())
            cuts += (start..end).minBy { x -> density[x] + .12 * abs(x - target) / height }
        }
        cuts += width
        return cuts
    }

    private fun recognizeCrop(session: OrtSession, crop: Mat, canvasWidth: Int = 320): LinePrediction {
        val resized = Mat()
        val canvas = Mat(48,canvasWidth,CvType.CV_8UC3, Scalar(127.5,127.5,127.5))
        try {
            val rw = min(canvasWidth, max(1, ceil(48.0 * crop.cols() / crop.rows()).toInt()))
            Imgproc.resize(crop,resized,Size(rw.toDouble(),48.0))
            val roi = canvas.submat(0,48,0,rw)
            try { resized.copyTo(roi) } finally { roi.release() }
            val data = tensor(canvas,floatArrayOf(.5f,.5f,.5f),floatArrayOf(.5f,.5f,.5f))
            for (channel in 0..2) for (row in 0 until 48) {
                java.util.Arrays.fill(data, (channel * 48 + row) * canvasWidth + rw, (channel * 48 + row + 1) * canvasWidth, 0f)
            }
            @Suppress("UNCHECKED_CAST")
            val output = run(session,data,
                longArrayOf(1,3,48,canvasWidth.toLong())) as Array<Array<FloatArray>>
            val text = StringBuilder()
            var previous = -1
            var sum = 0.0
            var count = 0
            val peaks = mutableListOf<Int>()
            val primeMass = FloatArray(output[0].size)
            val primes = listOf(labels.indexOf("'"), labels.indexOf("′")).filter { it > 0 }
            for ((time, step) in output[0].withIndex()) {
                require(step.size == labels.size)
                var index = 0
                for (candidate in 1 until step.size) {
                    if (java.lang.Float.compare(step[candidate], step[index]) > 0) index = candidate
                }
                if (index != 0 && index != previous) {
                    text.append(labels[index]); sum += step[index]; count++
                    peaks += time
                } else if (index != 0 && step[index] > output[0][peaks.last()][index]) {
                    peaks[peaks.lastIndex] = time
                }
                primeMass[time] = primes.sumOf { step[it].toDouble() }.toFloat()
                previous = index
            }
            return LinePrediction(text.toString(), sum, count, peaks, primeMass)
        } finally {
            resized.release(); canvas.release()
        }
    }
}
