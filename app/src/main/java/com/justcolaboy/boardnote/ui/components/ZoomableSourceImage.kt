package com.justcolaboy.boardnote.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.model.ContentBlock
import kotlin.math.min
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.roundToInt

@Composable
fun ZoomableSourceImage(
    image: Bitmap,
    coordinateScale: Float,
    blocks: List<ContentBlock>,
    selectedId: String?,
    onBlockTap: (String) -> Unit,
    modifier: Modifier = Modifier,
    focusRequest: Int = 0,
    resetRequest: Int = 0,
    onRegionDrawn: ((Rect) -> Unit)? = null
) {
    val imageBitmap = remember(image) { image.asImageBitmap() }
    val selectedColor = Color(0xFFB5F5FF)
    val tapBlock by rememberUpdatedState(onBlockTap)
    val drawRegion by rememberUpdatedState(onRegionDrawn)

    var userScale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val drawing = onRegionDrawn != null
    var dragStart by remember(image, drawing) { mutableStateOf<Offset?>(null) }
    var dragEnd by remember(image, drawing) { mutableStateOf<Offset?>(null) }
    val gestures = if (drawing) {
        Modifier.pointerInput(image, drawing, resetRequest) {
            detectDragGestures(
                onDragStart = { start ->
                    val layout = layoutParams(image, canvasSize, userScale, offset)
                    val bounds = layout.imageBounds(image)
                    dragStart = start.takeIf { it in bounds }
                    dragEnd = dragStart
                },
                onDragCancel = {
                    dragStart = null
                    dragEnd = null
                },
                onDragEnd = {
                    val first = dragStart
                    val last = dragEnd
                    dragStart = null
                    dragEnd = null
                    if (first != null && last != null) {
                        val rect = dragRect(first, last)
                        val minimumSize = 8.dp.toPx()
                        if (rect.width >= minimumSize && rect.height >= minimumSize) {
                            val bounds = layoutParams(image, canvasSize, userScale, offset).imageBounds(image)
                            drawRegion?.invoke(Rect(
                                (rect.left - bounds.left) / bounds.width,
                                (rect.top - bounds.top) / bounds.height,
                                (rect.right - bounds.left) / bounds.width,
                                (rect.bottom - bounds.top) / bounds.height
                            ))
                        }
                    }
                }
            ) { change, _ ->
                change.consume()
                if (dragStart != null) {
                    val bounds = layoutParams(image, canvasSize, userScale, offset).imageBounds(image)
                    dragEnd = Offset(
                        change.position.x.coerceIn(bounds.left, bounds.right),
                        change.position.y.coerceIn(bounds.top, bounds.bottom)
                    )
                }
            }
        }
    } else {
        Modifier.pointerInput(image, drawing) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val oldScale = userScale
                val newScale = (userScale * zoom).coerceIn(1f, 6f)
                val center = Offset(size.width / 2f, size.height / 2f)
                offset = (centroid - center) -
                    (centroid - center - offset) * (newScale / oldScale) +
                    pan
                userScale = newScale
            }
        }.pointerInput(blocks, coordinateScale) {
            detectTapGestures(
                onDoubleTap = {
                    userScale = 1f
                    offset = Offset.Zero
                },
                onTap = { tap ->
                    val layout = layoutParams(image, canvasSize, userScale, offset)
                    val x = (tap.x - layout.left) / (layout.scale * coordinateScale)
                    val y = (tap.y - layout.top) / (layout.scale * coordinateScale)
                    blocks
                        .lastOrNull { pointInPolygon(Offset(x, y), it.polygon) }
                        ?.let { tapBlock(it.id) }
                }
            )
        }
    }

    LaunchedEffect(focusRequest, canvasSize) {
        if (focusRequest == 0 || canvasSize == IntSize.Zero) return@LaunchedEffect
        val polygon = blocks.firstOrNull { it.id == selectedId }?.polygon.orEmpty().filter { it.size >= 2 }
        if (polygon.isEmpty()) return@LaunchedEffect
        val fitting = layoutParams(image, canvasSize, 1f, Offset.Zero)
        val width = (polygon.maxOf { it[0] } - polygon.minOf { it[0] }) * coordinateScale
        val height = (polygon.maxOf { it[1] } - polygon.minOf { it[1] }) * coordinateScale
        userScale = min(canvasSize.width * .76f / (width.coerceAtLeast(1f) * fitting.scale),
            canvasSize.height * .60f / (height.coerceAtLeast(1f) * fitting.scale)).coerceIn(1f, 5f)
        val center = polygonCenter(polygon) * coordinateScale
        offset = (Offset(image.width / 2f, image.height / 2f) - center) * (fitting.scale * userScale)
    }
    LaunchedEffect(resetRequest) {
        if (resetRequest > 0) {
            userScale = 1f
            offset = Offset.Zero
            dragStart = null
            dragEnd = null
        }
    }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .then(gestures)
    ) {
        val layout = layoutParams(image, canvasSize, userScale, offset)

        clipRect(0f, 0f, size.width, size.height) {
            drawImage(
                image = imageBitmap,
                dstOffset = IntOffset(layout.left.roundToInt(), layout.top.roundToInt()),
                dstSize = IntSize(
                    (image.width * layout.scale).roundToInt(),
                    (image.height * layout.scale).roundToInt()
                )
            )

            fun screenCenter(block: ContentBlock): Offset {
                return Offset(layout.left, layout.top) + polygonCenter(block.polygon) * (coordinateScale * layout.scale)
            }
            val targets = blocks.associateBy { it.id }
            blocks.forEach { block ->
                if (block.polygon.any { it.size < 2 } || block.polygon.isEmpty()) return@forEach
                block.relations.forEach relationLoop@ { relation ->
                    val target = targets[relation.to] ?: return@relationLoop
                    if (target.polygon.isEmpty() || target.polygon.any { it.size < 2 }) return@relationLoop
                    val track = relation.polyline.takeIf { it.size == 2 && it.all { p -> p.size == 2 } }
                    fun project(p: List<Float>) = Offset(layout.left, layout.top) + Offset(p[0], p[1]) * (coordinateScale * layout.scale)
                    val from = track?.first()?.let(::project) ?: screenCenter(block)
                    val to = track?.last()?.let(::project) ?: screenCenter(target)
                    val angle = atan2(to.y - from.y, to.x - from.x)
                    val length = 9.dp.toPx()
                    val pending = relation.status !in setOf("confirmed", "manual")
                    val ink = if (pending) Color(0xFFFFCF7A) else selectedColor
                    val dash = if (pending) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) else null
                    drawLine(Color(0xAA101827), from, to, 4.dp.toPx(), pathEffect = dash)
                    drawLine(ink, from, to, 2.dp.toPx(), pathEffect = dash)
                    if (relation.type == "arrow") {
                        for (direction in listOf(-.48f, .48f)) {
                            val p = angle + direction
                            drawLine(ink, to, to - Offset(cos(p), sin(p)) * length, 2.dp.toPx())
                        }
                    }
                }
            }
            blocks.sortedBy { it.id == selectedId }.forEach { block ->
                if (block.polygon.size < 3) return@forEach
                val path = blockPath(block.polygon, layout, coordinateScale)
                val selected = block.id == selectedId
                if (selected) {
                    drawPath(path, selectedColor.copy(alpha = 0.18f))
                    drawPath(path, selectedColor, style = Stroke(width = 3.dp.toPx()))
                } else {
                    drawPath(path, Color(0xFF142433).copy(alpha = .8f), style = Stroke(width = 2.5.dp.toPx()))
                    val color = if (block.status == "needs_review") Color(0xFFFFCF7A) else Color(0xFF9FBDFF)
                    drawPath(path, color, style = Stroke(width = 1.25.dp.toPx()))
                }
            }
            val first = dragStart
            val last = dragEnd
            if (first != null && last != null) {
                val rect = dragRect(first, last)
                drawRect(selectedColor.copy(alpha = 0.28f), rect.topLeft, rect.size)
                drawRect(selectedColor, rect.topLeft, rect.size, style = Stroke(2.dp.toPx()))
            }
        }
    }
}

private fun polygonCenter(points: List<List<Float>>): Offset = Offset(
    (points.minOf { it[0] } + points.maxOf { it[0] }) / 2f,
    (points.minOf { it[1] } + points.maxOf { it[1] }) / 2f
)

private data class ImageLayout(
    val left: Float,
    val top: Float,
    val scale: Float
) {
    fun imageBounds(image: Bitmap) = Rect(left, top, left + image.width * scale, top + image.height * scale)
}

private fun dragRect(first: Offset, last: Offset) = Rect(
    minOf(first.x, last.x), minOf(first.y, last.y), maxOf(first.x, last.x), maxOf(first.y, last.y)
)

private fun layoutParams(
    image: Bitmap,
    canvasSize: IntSize,
    userScale: Float,
    offset: Offset
): ImageLayout {
    if (canvasSize.width == 0 || canvasSize.height == 0) {
        return ImageLayout(0f, 0f, 1f)
    }
    val fitScale = min(
        canvasSize.width.toFloat() / image.width,
        canvasSize.height.toFloat() / image.height
    )
    val scale = fitScale * userScale
    val width = image.width * scale
    val height = image.height * scale
    return ImageLayout(
        left = (canvasSize.width - width) / 2f + offset.x,
        top = (canvasSize.height - height) / 2f + offset.y,
        scale = scale
    )
}

private fun blockPath(
    polygon: List<List<Float>>,
    layout: ImageLayout,
    coordinateScale: Float
): Path {
    return Path().apply {
        polygon.forEachIndexed { index, point ->
            if (point.size < 2) return@forEachIndexed
            val x = layout.left + point[0] * coordinateScale * layout.scale
            val y = layout.top + point[1] * coordinateScale * layout.scale
            if (index == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}

private fun pointInPolygon(point: Offset, polygon: List<List<Float>>): Boolean {
    if (polygon.size < 3) return false
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
        val xi = polygon[i].getOrNull(0) ?: continue
        val yi = polygon[i].getOrNull(1) ?: continue
        val xj = polygon[j].getOrNull(0) ?: continue
        val yj = polygon[j].getOrNull(1) ?: continue
        val intersect = ((yi > point.y) != (yj > point.y)) &&
            (point.x < (xj - xi) * (point.y - yi) / ((yj - yi).takeIf { it != 0f } ?: 1e-6f) + xi)
        if (intersect) inside = !inside
        j = i
    }
    return inside
}
