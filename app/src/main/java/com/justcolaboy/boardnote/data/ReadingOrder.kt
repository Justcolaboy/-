package com.justcolaboy.boardnote.data

import kotlin.math.abs
import kotlin.math.max

internal data class ReadingBounds(val left: Double, val top: Double, val right: Double, val bottom: Double) {
    val width get() = right - left
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2
}

private data class ColumnSplit(
    val left: List<IndexedValue<ReadingBounds>>,
    val right: List<IndexedValue<ReadingBounds>>,
    val fullWidth: List<IndexedValue<ReadingBounds>>,
    val support: Int,
    val gutter: Double
)

/** Keep the detector order unless there is a sustained, clear gap between two columns. */
internal fun readingOrder(lines: List<ReadingBounds>): List<Int> {
    val original = lines.indices.toList()
    if (lines.size < 6 || lines.any { it.width <= 0 || it.height <= 0 }) return original
    val indexed = lines.withIndex().toList()
    val pageLeft = lines.minOf { it.left }
    val pageRight = lines.maxOf { it.right }
    val pageWidth = pageRight - pageLeft
    val lineHeight = lines.map { it.height }.sorted()[lines.size / 2]
    val minGutter = max(pageWidth * .018, lineHeight * .50)
    // Short fragments such as equation terms and diagram labels do not establish a column.
    val minLineWidth = max(pageWidth * .12, lineHeight * 2.25)
    val edges = lines.flatMap { listOf(it.left, it.right) }.distinct().sorted()

    val split = edges.zipWithNext().mapNotNull { (start, end) ->
        if (end - start < minGutter) return@mapNotNull null
        val middle = (start + end) / 2
        val left = indexed.filter { it.value.right <= middle }
        val right = indexed.filter { it.value.left >= middle }
        val fullWidth = indexed.filter { it.value.left < middle && it.value.right > middle }
        if (fullWidth.any { it.value.width < pageWidth * .40 }) return@mapNotNull null
        val leftLines = left.filter { it.value.width >= minLineWidth }
        val rightLines = right.filter { it.value.width >= minLineWidth }
        // Crossing blocks can separate sections, but should be isolated on their rows.
        if (fullWidth.any { heading -> (left + right).any { line ->
                abs(line.value.centerY - heading.value.centerY) < minOf(line.value.height, heading.value.height) / 2
            } }) return@mapNotNull null
        val top = max(leftLines.minOfOrNull { it.value.top } ?: return@mapNotNull null,
            rightLines.minOfOrNull { it.value.top } ?: return@mapNotNull null)
        val bottom = minOf(leftLines.maxOf { it.value.bottom }, rightLines.maxOf { it.value.bottom })
        if (bottom - top < lineHeight * 2.5) return@mapNotNull null
        val support = minOf(rowCount(leftLines, top, bottom, lineHeight), rowCount(rightLines, top, bottom, lineHeight))
        if (support < 3 || fullWidth.size > support) return@mapNotNull null
        ColumnSplit(left, right, fullWidth, support, end - start)
    }.maxWithOrNull(compareBy<ColumnSplit> { it.support }.thenBy { it.gutter }) ?: return original

    val headings = split.fullWidth.sortedBy { it.value.centerY }
    val left = split.left.groupBy { row -> headings.count { it.value.centerY < row.value.centerY } }
    val right = split.right.groupBy { row -> headings.count { it.value.centerY < row.value.centerY } }
    return buildList {
        for (band in 0..headings.size) {
            addAll(left[band].orEmpty().map { it.index })
            addAll(right[band].orEmpty().map { it.index })
            headings.getOrNull(band)?.let { add(it.index) }
        }
    }
}

private fun rowCount(lines: List<IndexedValue<ReadingBounds>>, top: Double, bottom: Double, lineHeight: Double): Int {
    var last = Double.NEGATIVE_INFINITY
    var count = 0
    for (center in lines.map { it.value.centerY }.sorted()) {
        if (center !in top..bottom || center - last < lineHeight * .60) continue
        last = center
        count++
    }
    return count
}
