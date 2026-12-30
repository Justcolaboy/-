package com.justcolaboy.boardnote.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun BoardQuadOverlay(
    image: Bitmap,
    quad: List<Offset>,
    coordinateScale: Float,
    onQuadChange: (List<Offset>) -> Unit,
    onDragEnd: (List<Offset>) -> Unit,
    modifier: Modifier = Modifier
) {
    val imageBitmap = remember(image) { image.asImageBitmap() }
    val currentQuad by rememberUpdatedState(quad)
    val currentScale by rememberUpdatedState(coordinateScale)
    val currentOnChange by rememberUpdatedState(onQuadChange)
    val currentOnDragEnd by rememberUpdatedState(onDragEnd)
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var dragIndex by remember { mutableIntStateOf(-1) }

    Canvas(
        modifier = modifier
            .onSizeChanged { canvasSize = it }
            .pointerInput(image) {
                var dragSnapshot = currentQuad
                detectDragGestures(
                    onDragStart = { start ->
                        dragSnapshot = currentQuad
                        val fit = fitTransform(canvasSize, image.width, image.height)
                        val handleRadius = 48.dp.toPx()
                        dragIndex = currentQuad.indices
                            .minByOrNull { distance(currentQuad[it], currentScale, fit, start) }
                            ?.takeIf {
                                distance(currentQuad[it], currentScale, fit, start) <= handleRadius
                            } ?: -1
                    },
                    onDragEnd = { if (dragIndex >= 0) currentOnDragEnd(dragSnapshot); dragIndex = -1 },
                    onDragCancel = { dragIndex = -1 },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val index = dragIndex
                        if (index !in dragSnapshot.indices) return@detectDragGestures

                        val fit = fitTransform(canvasSize, image.width, image.height)
                        val factor = (fit.scale * currentScale).coerceAtLeast(0.0001f)
                        val updated = dragSnapshot.toMutableList()
                        val maxX = image.width / currentScale
                        val maxY = image.height / currentScale
                        updated[index] = Offset(
                            (updated[index].x + dragAmount.x / factor).coerceIn(0f, maxX),
                            (updated[index].y + dragAmount.y / factor).coerceIn(0f, maxY)
                        )
                        dragSnapshot = updated
                        currentOnChange(updated)
                    }
                )
            }
    ) {
        val fit = fitTransform(canvasSize, image.width, image.height)
        drawImage(
            image = imageBitmap,
            dstOffset = IntOffset(fit.offset.x.roundToInt(), fit.offset.y.roundToInt()),
            dstSize = IntSize(
                (image.width * fit.scale).roundToInt(),
                (image.height * fit.scale).roundToInt()
            )
        )

        if (currentQuad.size != 4) return@Canvas

        val screenQuad = currentQuad.map { toScreen(it, currentScale, fit) }
        val inner = Path().apply {
            moveTo(screenQuad[0].x, screenQuad[0].y)
            lineTo(screenQuad[1].x, screenQuad[1].y)
            lineTo(screenQuad[2].x, screenQuad[2].y)
            lineTo(screenQuad[3].x, screenQuad[3].y)
            close()
        }
        val scrim = Path().apply {
            addRect(Rect(Offset.Zero, size))
            addPath(inner)
            fillType = PathFillType.EvenOdd
        }
        drawPath(scrim, Color.Black.copy(alpha = 0.45f))
        val guide = Color(0xFFB5F5FF)
        drawPath(inner, Color(0xFF111D32), style = Stroke(width = 4.dp.toPx()))
        drawPath(inner, guide, style = Stroke(width = 2.dp.toPx()))
        screenQuad.forEachIndexed { index, corner ->
            drawCircle(Color(0xFF20244B), radius = 10.dp.toPx(), center = corner)
            drawCircle(guide, radius = 8.dp.toPx(), center = corner, style = Stroke(2.dp.toPx()))
            if (index == dragIndex) drawCircle(guide, radius = 4.dp.toPx(), center = corner)
        }
    }
}

private data class FitTransform(val scale: Float, val offset: Offset)

private fun fitTransform(canvasSize: IntSize, imageWidth: Int, imageHeight: Int): FitTransform {
    if (canvasSize.width == 0 || canvasSize.height == 0 || imageWidth <= 0 || imageHeight <= 0) {
        return FitTransform(1f, Offset.Zero)
    }
    val scale = min(
        canvasSize.width.toFloat() / imageWidth,
        canvasSize.height.toFloat() / imageHeight
    )
    val width = imageWidth * scale
    val height = imageHeight * scale
    return FitTransform(
        scale = scale,
        offset = Offset(
            (canvasSize.width - width) / 2f,
            (canvasSize.height - height) / 2f
        )
    )
}

private fun toScreen(point: Offset, coordinateScale: Float, fit: FitTransform): Offset {
    return Offset(
        fit.offset.x + point.x * coordinateScale * fit.scale,
        fit.offset.y + point.y * coordinateScale * fit.scale
    )
}

private fun distance(point: Offset, coordinateScale: Float, fit: FitTransform, screen: Offset): Float {
    return (toScreen(point, coordinateScale, fit) - screen).getDistance()
}
