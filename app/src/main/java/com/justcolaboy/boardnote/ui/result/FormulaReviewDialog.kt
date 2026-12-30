package com.justcolaboy.boardnote.ui.result

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.justcolaboy.boardnote.data.FormulaPoint
import com.justcolaboy.boardnote.data.FormulaRegion
import com.justcolaboy.boardnote.data.FormulaRegions
import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.util.LoadedImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.floor

private fun List<List<Float>>.bounds() = FormulaRegion(
    minOf { it[0] }.toDouble(), minOf { it[1] }.toDouble(),
    maxOf { it[0] }.toDouble(), maxOf { it[1] }.toDouble()
)

private fun FormulaRegion.polygon(width: Int, height: Int): List<List<Float>> {
    val l = floor(left).coerceIn(0.0, width.toDouble()).toFloat()
    val t = floor(top).coerceIn(0.0, height.toDouble()).toFloat()
    val r = ceil(right).coerceIn(0.0, width.toDouble()).toFloat()
    val b = ceil(bottom).coerceIn(0.0, height.toDouble()).toFloat()
    return listOf(listOf(l, t), listOf(r, t), listOf(r, b), listOf(l, b))
}

@Composable
internal fun FormulaReviewDialog(
    block: ContentBlock,
    image: LoadedImage,
    onClose: () -> Unit,
    onRecognize: suspend (ContentBlock) -> String,
    onSave: suspend (String, List<List<Float>>) -> Unit
) {
    val scope = rememberCoroutineScope()
    val line = remember(block) { block.polygon.bounds() }
    val automatic = remember(block) {
        FormulaRegions.locate(block.editableText.joinToString(" "), line)
            .sortedWith(compareByDescending<FormulaRegion> { (it.right - it.left) * (it.bottom - it.top) }.thenBy { it.left })
            .firstOrNull()
    }
    val defaultPolygon = remember(block, automatic, image) {
        if (automatic == null) block.polygon else FormulaRegions.project(
            automatic, block.polygon.map { FormulaPoint(it[0].toDouble(), it[1].toDouble()) }
        ).map { point -> listOf(
            point.x.coerceIn(0.0, image.originalWidth.toDouble()).toFloat(),
            point.y.coerceIn(0.0, image.originalHeight.toDouble()).toFloat()
        ) }
    }
    var polygon by remember(block, defaultPolygon) {
        mutableStateOf(block.reviewedFormula?.polygon ?: defaultPolygon)
    }
    var latex by remember(block) { mutableStateOf(block.reviewedFormula?.latex.orEmpty()) }
    var candidate by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<String?>(null) }
    var previewEpoch by remember { mutableIntStateOf(0) }
    var rendered by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun invalidatePreview() {
        previewEpoch++
        preview = null
        rendered = false
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text("公式校对") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("识别原文", style = MaterialTheme.typography.titleSmall)
                Text(block.editableText.joinToString("\n").ifBlank { "（空）" })
                Text(if (automatic != null) "已估算公式位置。可在原图上拖出新选区。"
                    else "请在原图上拖出公式选区。")
                FormulaSelection(image, polygon, !busy) {
                    polygon = it.polygon(image.originalWidth, image.originalHeight)
                    candidate = null
                    invalidatePreview()
                }
                TextButton(enabled = !busy, onClick = { polygon = defaultPolygon; candidate = null; invalidatePreview() }) { Text("重置选区") }
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    error = null
                    candidate = null
                    scope.launch {
                        try {
                            candidate = onRecognize(block.copy(polygon = polygon)).trim().ifEmpty { null }
                            if (candidate == null) error = "选区没有识别出文字。可调整选区或手动输入。"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            error = "选区 OCR 失败。可重试或手动输入。"
                        } finally {
                            busy = false
                        }
                    }
                }) { Text("本地文字 OCR") }
                candidate?.let { text ->
                    Text(text)
                    TextButton(enabled = !busy, onClick = {
                        if (text.length > 800) {
                            error = "候选超过 800 字，请手动输入公式。"
                            return@TextButton
                        }
                        latex = text
                        invalidatePreview()
                    }) { Text("用候选填入 LaTeX") }
                }
                OutlinedTextField(value = latex, onValueChange = {
                    if (it.length <= 800) {
                        latex = it
                        invalidatePreview()
                    } else error = "LaTeX 最多 800 字。"
                }, enabled = !busy, label = { Text("LaTeX") }, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !busy && latex.isNotBlank(), onClick = {
                    invalidatePreview()
                    error = null
                    preview = latex.trim()
                }) { Text("排版预览") }
                preview?.let { source ->
                    val epoch = previewEpoch
                    key(epoch) {
                        FormulaTypeset(source) { ok ->
                            if (epoch != previewEpoch) return@FormulaTypeset
                            rendered = ok
                            if (!ok) error = "无法排版。请检查 LaTeX 语法。"
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = !busy && rendered, onClick = {
                val source = preview ?: return@Button
                busy = true
                scope.launch {
                    try {
                        onSave(source, polygon)
                        onClose()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        error = "公式保存失败，请重试。"
                    } finally {
                        busy = false
                    }
                }
            }) { Text("确认保存公式") }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text("取消") } }
    )
}

@Composable
private fun FormulaSelection(image: LoadedImage, polygon: List<List<Float>>, enabled: Boolean, onRegion: (FormulaRegion) -> Unit) {
    val color = MaterialTheme.colorScheme.primary
    val update by rememberUpdatedState(onRegion)
    val ratio = (image.bitmap.width.toFloat() / image.bitmap.height)
    Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
        Image(remember(image) { image.bitmap.asImageBitmap() }, "公式选区原图",
            Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.matchParentSize().semantics { contentDescription = "拖动框选公式" }
            .pointerInput(image, enabled) {
                if (!enabled) return@pointerInput
                var start = Offset.Zero

                detectDragGestures(onDragStart = { start = it }) { change, _ ->
                    change.consume()
                    val end = change.position
                    if (kotlin.math.abs(end.x - start.x) >= 4 && kotlin.math.abs(end.y - start.y) >= 4) {
                        fun x(value: Float) = value.coerceIn(0f, size.width.toFloat()).toDouble() * image.originalWidth / size.width
                        fun y(value: Float) = value.coerceIn(0f, size.height.toFloat()).toDouble() * image.originalHeight / size.height
                        update(FormulaRegion(x(minOf(start.x, end.x)), y(minOf(start.y, end.y)),
                            x(maxOf(start.x, end.x)), y(maxOf(start.y, end.y))))
                    }
                }
            }) {
            val sx = size.width / image.originalWidth
            val sy = size.height / image.originalHeight
            val path = Path().apply {
                moveTo(polygon[0][0] * sx, polygon[0][1] * sy)
                polygon.drop(1).forEach { lineTo(it[0] * sx, it[1] * sy) }
                close()
            }
            drawPath(path, color.copy(alpha = .16f))
            drawPath(path, color, style = Stroke(2.dp.toPx()))
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun FormulaTypeset(latex: String, onRendered: (Boolean) -> Unit = {}) {
    val callback by rememberUpdatedState(onRendered)
    key(latex) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(100.dp).semantics { contentDescription = "公式排版预览" },
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true

                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

                        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                            val url = request.url
                            val path = url.path.orEmpty().removePrefix("/")
                            val mime = when {
                                path == "index.html" -> "text/html"
                                path == "katex.min.js" -> "application/javascript"
                                path == "katex.min.css" -> "text/css"
                                FONT_PATH.matches(path) -> "font/woff2"
                                else -> null
                            }
                            if (url.scheme == "https" && url.authority == FORMULA_HOST && mime != null) {
                                try {
                                    return WebResourceResponse(mime, if (mime.startsWith("font/")) null else "UTF-8",
                                        context.assets.open("formula/$path"))
                                } catch (_: java.io.IOException) {
                                    // All requests are satisfied locally or denied below.
                                }
                            }
                            return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked",
                                emptyMap(), ByteArrayInputStream(byteArrayOf()))
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            if (url != FORMULA_ASSET) return
                            val input = JSONObject.quote(latex)
                            view.evaluateJavascript(
                                """(function() {
                                    try {
                                        katex.render($input, document.getElementById('formula'),
                                            {displayMode:true, throwOnError:true, trust:false, maxExpand:100, maxSize:12});
                                        return true;
                                    } catch (e) { return false; }
                                })()"""
                            ) { callback(it == "true") }
                        }
                    }
                    loadUrl(FORMULA_ASSET)
                }
            },
            onRelease = { it.destroy() }
        )
    }
}

private const val FORMULA_HOST = "formula.boardnote.invalid"
private const val FORMULA_ASSET = "https://$FORMULA_HOST/index.html"
private val FONT_PATH = Regex("fonts/KaTeX_[A-Za-z0-9-]+[.]woff2")






