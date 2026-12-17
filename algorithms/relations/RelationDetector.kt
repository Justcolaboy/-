package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.util.LoadedImage
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.imgproc.Imgproc
import kotlin.math.PI

internal fun detectBoardLinks(image: LoadedImage, blocks: List<ContentBlock>): List<BoardLink> {
    val scale = image.displayScale
    val h = lineHeight(blocks) * scale
    if (blocks.size < 2 || h < 5f) return emptyList()
    check(OpenCVLoader.initLocal())
    val rgba = Mat()
    val gray = Mat()
    val lines = Mat()
    try {
        Utils.bitmapToMat(image.bitmap, rgba)
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        rgba.release()
        Imgproc.Canny(gray, gray, 45.0, 125.0)
        Imgproc.HoughLinesP(gray, lines, 1.0, PI / 180, (h * .42f).toInt().coerceIn(9, 36),
            (h * .18).coerceAtLeast(5.0), (h * .10).coerceIn(1.0, 6.0))
        val sy = image.originalHeight.toFloat() / image.bitmap.height
        val strokes = List(lines.rows().coerceAtMost(2200)) { i ->
            val coords = lines.get(i, 0)
            BoardStroke(StrokePoint(coords[0].toFloat()/scale, coords[1].toFloat()*sy),
                StrokePoint(coords[2].toFloat()/scale, coords[3].toFloat()*sy))
        }
        return matchStrokes(blocks, strokes)
    } finally {
        lines.release()
        gray.release()
        rgba.release()
    }
}
