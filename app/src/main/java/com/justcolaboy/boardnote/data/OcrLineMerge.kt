package com.justcolaboy.boardnote.data

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

internal data class LinePoint(val x: Double, val y: Double)

internal data class LineFragment(val points: List<LinePoint>, val members: List<Int> = emptyList()) {
    val x = points.map { it.x }.average()
    val y = points.map { it.y }.average()
    val width = (distance(points[0], points[1]) + distance(points[3], points[2])) / 2
    val height = (distance(points[0], points[3]) + distance(points[1], points[2])) / 2
    val angle = atan2(
        points[1].y - points[0].y + points[2].y - points[3].y,
        points[1].x - points[0].x + points[2].x - points[3].x
    )

    private fun distance(a: LinePoint, b: LinePoint) = hypot(a.x - b.x, a.y - b.y)
}

private class LineAxes(angle: Double) {
    private val c = cos(angle)
    private val s = sin(angle)
    fun along(p: LinePoint) = c * p.x + s * p.y
    fun across(p: LinePoint) = -s * p.x + c * p.y
    fun point(along: Double, across: Double) = LinePoint(c * along - s * across, s * along + c * across)
}

private data class Lane(val start: Double, val end: Double, val top: Double, val bottom: Double) {
    val height get() = bottom - top
    val middle get() = (top + bottom) / 2
}

private fun LineAxes.lane(box: LineFragment) =
    Lane(box.points.minOf(::along), box.points.maxOf(::along), box.points.minOf(::across), box.points.maxOf(::across))

private fun gutterContinues(
    a: LineFragment, b: LineFragment, all: List<LineFragment>,
    axes: LineAxes, cut: Double, baseline: Double, h: Double
): Boolean {
    var leftEdge = false
    var rightEdge = false
    for (other in all) {
        if (other === a || other === b || other.width < other.height) continue
        val lane = axes.lane(other)
        if (abs(lane.middle - baseline) !in 1.2 * h..6 * h) continue
        if (lane.start < cut - .65 * h && lane.end > cut + .65 * h) return false
        leftEdge = leftEdge || (lane.end in cut - .9 * h..cut && lane.start < cut - h)
        rightEdge = rightEdge || (lane.start in cut..cut + .9 * h && lane.end > cut + h)
    }
    return leftEdge && rightEdge
}

private fun stackedBeside(
    fragment: LineFragment, lane: Lane, partner: LineFragment,
    axes: LineAxes, all: List<LineFragment>, h: Double
): Boolean = all.any { other ->
    if (other === fragment || other === partner) return@any false
    val neighbor = axes.lane(other)
    val separation = abs(neighbor.middle - lane.middle)
    if (separation !in .52 * h..1.6 * h) return@any false
    val alignment = .46 * h
    abs(neighbor.start - lane.start) <= alignment && abs(neighbor.end - lane.end) <= alignment
}

private fun join(a: LineFragment, b: LineFragment, boxes: List<LineFragment>): LineFragment? {
    val h = minOf(a.height, b.height)
    if (h < 4 || maxOf(a.height, b.height) > 1.48 * h) return null
    // Compact formula terms and labels have weak evidence of a shared line.
    if (a.width < 2.2 * a.height || b.width < 2.2 * b.height) return null
    if (abs(a.angle) > .30 || abs(b.angle) > .30 || abs(a.angle - b.angle) > .125) return null
    val axes = LineAxes((a.angle * a.width + b.angle * b.width) / (a.width + b.width))
    val left = axes.lane(a)
    val right = axes.lane(b)
    val gap = right.start - left.end
    if (gap !in -minOf(.23 * h, .18 * minOf(a.width, b.width))..(.72 * h)) return null
    val alignment = if (gap >= 0) .27 else .18
    if (abs(left.middle - right.middle) > alignment * h) return null
    if (stackedBeside(a, left, b, axes, boxes, h) || stackedBeside(b, right, a, axes, boxes, h)) return null
    val top = minOf(left.top, right.top)
    val bottom = maxOf(left.bottom, right.bottom)
    if (bottom - top > 1.25 * maxOf(a.height, b.height)) return null
    if (gutterContinues(a, b, boxes, axes, (left.end + right.start) / 2, (left.middle + right.middle) / 2, h)) return null
    return LineFragment(listOf(
        axes.point(left.start, top), axes.point(right.end, top),
        axes.point(right.end, bottom), axes.point(left.start, bottom)
    ), a.members + b.members)
}

internal fun mergeLineFragments(input: List<LineFragment>): List<LineFragment> {
    if (input.size < 2 || input.size > 420) return input
    val boxes = input.sortedBy { it.x }
    val right = Array<LineFragment?>(boxes.size) { null }
    val previous = IntArray(boxes.size) { -1 }
    val following = IntArray(boxes.size) { -1 }
    for (i in boxes.indices) {
        val a = boxes[i]
        for (j in i + 1 until boxes.size) {
            val b = boxes[j]
            if (b.x - a.x > (a.width + b.width) * .6 + a.height) continue
            if (abs(a.y - b.y) > (b.x - a.x) * .33 + maxOf(a.height, b.height)) continue
            val merged = join(a, b, boxes) ?: continue
            if (following[i] != -1 || previous[j] != -1) {
                // A competing fragment makes this boundary ambiguous.
                if (following[i] >= 0) previous[following[i]] = -2
                if (previous[j] >= 0) following[previous[j]] = -2
                following[i] = -2
                previous[j] = -2
            } else {
                following[i] = j
                previous[j] = i
                right[i] = merged
            }
        }
    }
    if (following.none { it >= 0 }) return input
    val used = BooleanArray(boxes.size)
    val output = mutableListOf<LineFragment>()
    for (i in boxes.indices) {
        if (used[i]) continue
        val next = following[i]
        if (next < 0 || previous[next] != i) {
            output.add(boxes[i])
            continue
        }
        var combined = requireNotNull(right[i])
        used[next] = true
        var end = next
        while (following[end] >= 0 && previous[following[end]] == end) {
            val candidate = following[end]
            combined = join(combined, boxes[candidate], emptyList()) ?: break
            used[candidate] = true
            end = candidate
        }
        output.add(combined)
    }
    return output.sortedWith(compareBy({ box -> box.points.minOf { it.y } }, { box -> box.points.minOf { it.x } }))
}
