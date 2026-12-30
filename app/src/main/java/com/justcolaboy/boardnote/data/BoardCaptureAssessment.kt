package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.util.LoadedImage
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfInt
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

internal data class BoardCaptureQuality(val isBlurry: Boolean = false, val hasGlare: Boolean = false)

internal class BoardCaptureAssessment(
    val suggestedQuad: List<Float>?,
    private val width: Int,
    private val height: Int,
    private val originalWidth: Int,
    private val originalHeight: Int,
    private val grayPixels: ByteArray
) {
    fun quality(quad: List<Float>): BoardCaptureQuality {
        if (quad.size != 8 || quad.any { !it.isFinite() }) return BoardCaptureQuality()
        val corners = quad.chunked(2).map { (x, y) ->
            Point(x.toDouble() * width / originalWidth, y.toDouble() * height / originalHeight)
        }
        val (tl, tr, br, bl) = corners
        val w = maxOf(distance(tl, tr), distance(bl, br)).roundToInt().coerceAtMost(width)
        val h = maxOf(distance(tl, bl), distance(tr, br)).roundToInt().coerceAtMost(height)
        if (minOf(w, h) < 80 || !isConvex(corners)) return BoardCaptureQuality()
        val gray = Mat(height, width, CvType.CV_8UC1)
        val from = MatOfPoint2f(*corners.toTypedArray())
        val to = MatOfPoint2f(Point(), Point(w - 1.0, 0.0), Point(w - 1.0, h - 1.0), Point(0.0, h - 1.0))
        val rectified = Mat()
        try {
            gray.put(0, 0, grayPixels)
            val transform = Imgproc.getPerspectiveTransform(from, to)
            try {
                Imgproc.warpPerspective(gray, rectified, transform, Size(w.toDouble(), h.toDouble()),
                    Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
            } finally { transform.release() }
            val inset = rectified.submat(h / 20, h - h / 20, w / 20, w - w / 20)
            try {
                return BoardCaptureQuality(isBlurry(inset), hasGlare(inset))
            } finally { inset.release() }
        } finally {
            rectified.release()
            to.release()
            from.release()
            gray.release()
        }
    }
}

internal fun analyzeBoardCapture(image: LoadedImage): BoardCaptureAssessment {
    check(OpenCVLoader.initLocal()) { "OpenCV 初始化失败" }
    val bitmap = image.bitmap
    val scale = minOf(1.0, 640.0 / maxOf(bitmap.width, bitmap.height))
    val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    val rgba = Mat()
    val resized = Mat()
    val gray = Mat()
    try {
        Utils.bitmapToMat(bitmap, rgba)
        Imgproc.resize(rgba, resized, Size(width.toDouble(), height.toDouble()), 0.0, 0.0, Imgproc.INTER_AREA)
        Imgproc.cvtColor(resized, gray, Imgproc.COLOR_RGBA2GRAY)
        val pixels = ByteArray(width * height)
        gray.get(0, 0, pixels)
        val candidate = if (minOf(width, height) < 80) null else
            coloredBoard(resized) ?: framedBoard(gray)
        val suggestion = candidate?.let { corners ->
            val center = Point(corners.map { it.x }.average(), corners.map { it.y }.average())
            corners.flatMap { p ->
                // Keep the frame and edge handwriting inside the suggested crop.
                val x = (center.x + (p.x - center.x) * 1.08).coerceIn(0.0, width.toDouble())
                val y = (center.y + (p.y - center.y) * 1.08).coerceIn(0.0, height.toDouble())
                listOf((x * image.originalWidth / width).toFloat(), (y * image.originalHeight / height).toFloat())
            }
        }
        return BoardCaptureAssessment(suggestion, width, height, image.originalWidth, image.originalHeight, pixels)
    } finally {
        gray.release()
        resized.release()
        rgba.release()
    }
}

private fun coloredBoard(rgba: Mat): List<Point>? {
    val width = rgba.cols()
    val height = rgba.rows()
    val raw = ByteArray(width * height * 4)
    rgba.get(0, 0, raw)
    val pixels = ByteArray(width * height) { i ->
        val r = raw[i * 4].toInt() and 255
        val g = raw[i * 4 + 1].toInt() and 255
        val b = raw[i * 4 + 2].toInt() and 255
        if (g - r >= 5 && g - b >= -2 && g in 33..214) -1 else 0
    }
    val mask = Mat(height, width, CvType.CV_8UC1)
    val kernelSize = (minOf(width, height) / 22).coerceIn(13, 23).or(1)
    val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(kernelSize.toDouble(), kernelSize.toDouble()))
    try {
        mask.put(0, 0, pixels)
        Imgproc.morphologyEx(mask, mask, Imgproc.MORPH_CLOSE, kernel)
        return findContours(mask, Imgproc.RETR_EXTERNAL) { contours ->
            val largest = contours.maxByOrNull { Imgproc.contourArea(it) } ?: return@findContours null
            val hullIndices = MatOfInt()
            val hull = MatOfPoint()
            try {
                Imgproc.convexHull(largest, hullIndices)
                val points = largest.toArray()
                hull.fromArray(*hullIndices.toArray().map { points[it] }.toTypedArray())
                val area = Imgproc.contourArea(hull)
                if (area <= 0.0 || Imgproc.contourArea(largest) / area < .88) return@findContours null
                boardQuad(hull, width, height)
            } finally {
                hull.release()
                hullIndices.release()
            }
        }
    } finally {
        kernel.release()
        mask.release()
    }
}

private fun framedBoard(gray: Mat): List<Point>? {
    val blurred = Mat()
    val edges = Mat()
    val closed = Mat()
    val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
    try {
        Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
        Imgproc.Canny(blurred, edges, 36.0, 105.0)
        Imgproc.morphologyEx(edges, closed, Imgproc.MORPH_CLOSE, kernel)
        return findContours(closed, Imgproc.RETR_LIST) { contours ->
            contours.sortedByDescending { Imgproc.contourArea(it) }.take(12).firstNotNullOfOrNull { outline ->
                boardQuad(outline, gray.cols(), gray.rows())?.takeIf { quad ->
                    quad.indices.count { i -> borderEvidence(edges, quad[i], quad[(i + 1) % 4]) } >= 3
                }
            }
        }
    } finally {
        kernel.release()
        closed.release()
        edges.release()
        blurred.release()
    }
}

private fun boardQuad(outline: MatOfPoint, width: Int, height: Int): List<Point>? {
    val coverage = Imgproc.contourArea(outline) / (width.toDouble() * height)
    if (coverage !in 0.38..0.94) return null
    val curve = MatOfPoint2f(*outline.toArray())
    val approx = MatOfPoint2f()
    try {
        Imgproc.approxPolyDP(curve, approx, Imgproc.arcLength(curve, true) * .022, true)
        val points = approx.toArray()
        if (points.size != 4 || abs(Imgproc.contourArea(approx) / Imgproc.contourArea(outline) - 1) > .14) return null
        val byY = points.sortedBy { it.y }
        val (tl, tr) = byY.take(2).sortedBy { it.x }
        val (bl, br) = byY.takeLast(2).sortedBy { it.x }
        val result = listOf(tl, tr, br, bl)
        if (!isConvex(result) || minOf(tr.x - tl.x, br.x - bl.x) < width * .45 ||
            minOf(bl.y - tl.y, br.y - tr.y) < height * .36) return null
        return result
    } finally {
        curve.release()
        approx.release()
    }
}

private fun isConvex(points: List<Point>): Boolean = points.indices.all { i ->
    val a = points[i]
    val b = points[(i + 1) % 4]
    val c = points[(i + 2) % 4]
    (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x) > 0
}

private fun borderEvidence(edges: Mat, a: Point, b: Point): Boolean =
    (1..23).count { i ->
        val x = (a.x + (b.x - a.x) * i / 24).roundToInt()
        val y = (a.y + (b.y - a.y) * i / 24).roundToInt()
        ((y - 3).coerceAtLeast(0)..(y + 3).coerceAtMost(edges.rows() - 1)).any { row ->
            ((x - 3).coerceAtLeast(0)..(x + 3).coerceAtMost(edges.cols() - 1)).any { col ->
                edges.get(row, col)[0] != 0.0
            }
        }
    } >= 16

private fun distance(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)

private inline fun <T> findContours(mask: Mat, mode: Int, use: (List<MatOfPoint>) -> T): T {
    val contours = ArrayList<MatOfPoint>()
    val hierarchy = Mat()
    try {
        Imgproc.findContours(mask, contours, hierarchy, mode, Imgproc.CHAIN_APPROX_SIMPLE)
        return use(contours)
    } finally {
        contours.forEach(MatOfPoint::release)
        hierarchy.release()
    }
}

private fun isBlurry(gray: Mat): Boolean {
    val laplacian = Mat()
    val dx = Mat()
    val dy = Mat()
    val gradient = Mat()
    val prominent = Mat()
    try {
        Imgproc.Laplacian(gray, laplacian, CvType.CV_32F)
        Core.absdiff(laplacian, Scalar(0.0), laplacian)
        Imgproc.Sobel(gray, dx, CvType.CV_32F, 1, 0, 3, .125)
        Imgproc.Sobel(gray, dy, CvType.CV_32F, 0, 1, 3, .125)
        Core.magnitude(dx, dy, gradient)
        Core.compare(gradient, Scalar(3.0), prominent, Core.CMP_GT)
        val ratio = buildList {
            for (row in 0 until 4) for (col in 0 until 5) {
                val y1 = row * gray.rows() / 4
                val y2 = (row + 1) * gray.rows() / 4
                val x1 = col * gray.cols() / 5
                val x2 = (col + 1) * gray.cols() / 5
                val mask = prominent.submat(y1, y2, x1, x2)
                val lap = laplacian.submat(y1, y2, x1, x2)
                val grad = gradient.submat(y1, y2, x1, x2)
                try {
                    if (Core.countNonZero(mask) >= mask.total() * .10) add(Core.mean(lap).`val`[0] / Core.mean(grad).`val`[0])
                } finally {
                    grad.release()
                    lap.release()
                    mask.release()
                }
            }
        }.sorted()
        return ratio.size >= 3 && ratio[ratio.size / 2] < 1.40
    } finally {
        prominent.release()
        gradient.release()
        dy.release()
        dx.release()
        laplacian.release()
    }
}

private fun hasGlare(gray: Mat): Boolean {
    val rows = gray.rows()
    val cols = gray.cols()
    val shortSide = minOf(rows, cols)
    val pixels = ByteArray(rows * cols)
    gray.get(0, 0, pixels)
    val bins = IntArray(256)
    pixels.forEach { bins[it.toInt() and 255]++ }
    var remaining = pixels.size / 2
    val median = bins.indexOfFirst { count ->
        remaining -= count
        remaining <= 0
    }
    val smoothed = Mat()
    val surrounding = Mat()
    val mask = Mat(rows, cols, CvType.CV_8UC1)
    try {
        val inner = (shortSide / 34).coerceAtLeast(7).or(1).toDouble()
        val outer = (shortSide / 5).or(1).toDouble()
        Imgproc.blur(gray, smoothed, Size(inner, inner))
        Imgproc.blur(gray, surrounding, Size(outer, outer))
        val local = ByteArray(pixels.size)
        val context = ByteArray(pixels.size)
        smoothed.get(0, 0, local)
        surrounding.get(0, 0, context)
        for (i in pixels.indices) {
            val bright = local[i].toInt() and 255
            val around = context[i].toInt() and 255
            val hotspot = bright >= maxOf(125, median + 29) && bright - around >= 16
            val clippedSpot = bright >= maxOf(244, median + 22) && bright - around >= 10
            pixels[i] = if ((median < 185 && hotspot) || clippedSpot) -1 else 0
        }
        mask.put(0, 0, pixels)
        return findContours(mask, Imgproc.RETR_EXTERNAL) { contours ->
            contours.any {
                val box = Imgproc.boundingRect(it)
                val minor = minOf(box.width, box.height)
                val major = maxOf(box.width, box.height)
                val contourArea = Imgproc.contourArea(it)
                minor >= maxOf(16.0, shortSide * .048) && major < minor * 4.5 &&
                    contourArea >= pixels.size * .0025 &&
                    contourArea >= box.area() * .5
            }
        }
    } finally {
        mask.release()
        surrounding.release()
        smoothed.release()
    }
}
