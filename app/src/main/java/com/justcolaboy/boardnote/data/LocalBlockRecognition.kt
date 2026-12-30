package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import kotlin.math.hypot

/** A short result in a long, single-line region warrants inspection, including Latin text. */
internal fun ContentBlock.suspiciousLength(): Boolean {
    if (type != "text" || status == "confirmed" || polygon.size != 4) return false
    val p = polygon.map { if (it.size < 2) return false else it }
    fun distance(a: Int, b: Int) = hypot((p[a][0] - p[b][0]).toDouble(), (p[a][1] - p[b][1]).toDouble())
    val width = maxOf(distance(0, 1), distance(3, 2))
    val height = maxOf(distance(0, 3), distance(1, 2))
    val count = editableText.joinToString("").count { it.isLetterOrDigit() }
    return height > 0 && width / height >= 5 && count <= 2
}

internal fun ContentBlock.localRecognitionPolygon(): List<List<Float>> {
    require(polygon.size == 4 && polygon.all { it.size >= 2 && it.take(2).all(Float::isFinite) }) {
        "此块缺少有效原图四角"
    }
    return polygon.map { it.take(2) }
}
