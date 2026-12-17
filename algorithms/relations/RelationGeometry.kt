package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.Relation
import kotlin.math.*

internal data class StrokePoint(val x: Float, val y: Float) {
    operator fun minus(b: StrokePoint) = StrokePoint(x - b.x, y - b.y)
    val norm get() = hypot(x, y)
    fun coords() = listOf(x, y)
}

internal data class BoardStroke(val a: StrokePoint, val b: StrokePoint) {
    val length = (b - a).norm
}

private class BlockBox(val block: ContentBlock) {
    val left = block.polygon.minOf { it[0] }
    val right = block.polygon.maxOf { it[0] }
    val top = block.polygon.minOf { it[1] }
    val bottom = block.polygon.maxOf { it[1] }
    val height = bottom - top
    fun distance(p: StrokePoint) = hypot(p.x - p.x.coerceIn(left, right), p.y - p.y.coerceIn(top, bottom))
    // A rail running alongside several rows is not a connector. Project the
    // shaft back into the block and require it to enter the text region.
    fun faces(p: StrokePoint, other: StrokePoint, h: Float): Boolean {
        val v = p - other
        val inset = minOf(.07f*h, (right-left)*.15f, height*.15f)
        return (1..9).any { i ->
            val t = .1f*h*i/v.norm
            inside(StrokePoint(p.x + v.x*t, p.y + v.y*t), inset)
        }
    }
    fun inside(p: StrokePoint, inset: Float) = p.x > left + inset && p.x < right - inset &&
        p.y > top + inset && p.y < bottom - inset
}

internal fun lineHeight(blocks: List<ContentBlock>): Float {
    val heights = blocks.filter { it.polygon.size >= 3 && it.polygon.all { p -> p.size >= 2 } }
        .map { b -> b.polygon.maxOf { it[1] } - b.polygon.minOf { it[1] } }.filter { it > 0 }.sorted()
    return heights.getOrNull((heights.size - 1) / 2) ?: 0f
}

// Work in upright source coordinates. Both wings must point back along the shaft.
private fun hasTip(tip: StrokePoint, tail: StrokePoint, strokes: List<BoardStroke>, h: Float): Boolean {
    val axis = tail - tip
    var positive = false
    var negative = false
    for (s in strokes) {
        if (s.length !in .16f*h..1.1f*h || s.length > axis.norm * .46f) continue
        val nearA = (s.a - tip).norm
        val nearB = (s.b - tip).norm
        if (min(nearA, nearB) > .23f*h) continue
        val v = if (nearA < nearB) s.b - s.a else s.a - s.b
        val cosine = (axis.x*v.x + axis.y*v.y) / (axis.norm * v.norm)
        if (cosine !in .42f.. .959f) continue
        if (axis.x*v.y - axis.y*v.x > 0) positive = true else negative = true
        if (positive && negative) return true
    }
    return false
}

internal fun matchStrokes(blocks: List<ContentBlock>, strokes: List<BoardStroke>): List<BoardLink> {
    val h = lineHeight(blocks)
    if (h <= 0f) return emptyList()
    val boxes = blocks.filter { it.polygon.size >= 3 && it.polygon.all { p -> p.size == 2 && p.all(Float::isFinite) } }
        .map(::BlockBox)
    fun closest(p: StrokePoint): BlockBox? {
        val near = boxes.filter { it.distance(p) <= .55f*h }.sortedBy { it.distance(p) }
        if (near.size > 1 && near[1].distance(p) - near[0].distance(p) < .12f*h) return null
        return near.firstOrNull()?.takeUnless { it.inside(p, .18f*h) }
    }
    val candidates = mutableMapOf<Set<String>, BoardLink>()
    for (s in strokes) {
        if (s.length !in 1.6f*h..20f*h) continue
        val a = closest(s.a) ?: continue
        val b = closest(s.b) ?: continue
        if (a == b || !a.faces(s.a, s.b, h) || !b.faces(s.b, s.a, h)) continue
        val v = s.b - s.a
        if ((1..9).any { i ->
            val p = StrokePoint(s.a.x + v.x*i/10, s.a.y + v.y*i/10)
            boxes.any { it.inside(p, .08f*h) }
        }) continue
        val start = hasTip(s.a, s.b, strokes, h)
        val end = hasTip(s.b, s.a, strokes, h)
        val arrow = start != end
        // Discard baseline continuations and table dividers without a visible arrowhead.
        if (!arrow && abs(v.y) < .25f*h &&
            (s.a.y !in a.top+.1f*a.height..a.bottom-.1f*a.height ||
                s.b.y !in b.top+.1f*b.height..b.bottom-.1f*b.height)) continue
        if (!arrow && strokes.any { cross ->
            cross.length > 1.5f*h && abs((cross.b.x-cross.a.x)*v.x + (cross.b.y-cross.a.y)*v.y) < .15f*cross.length*s.length &&
                listOf(cross.a, cross.b).any { min((it-s.a).norm, (it-s.b).norm) < .2f*h }
        }) continue
        val reverse = arrow && start
        val from = if (reverse) b.block.id else a.block.id
        val to = if (reverse) a.block.id else b.block.id
        val points = listOf(s.a.coords(), s.b.coords())
        val edge = Relation(to, if (arrow) "arrow" else "link",
            if (arrow) .85f else .55f, "pending", if (reverse) points.reversed() else points)
        val key = setOf(from, to)
        val previous = candidates[key]
        if (previous == null || previous.edge.confidence < edge.confidence) candidates[key] = BoardLink(from, edge)
    }
    return candidates.values.toList()
}
