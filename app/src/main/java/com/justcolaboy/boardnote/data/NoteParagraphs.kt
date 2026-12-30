package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock

internal data class NoteParagraph(val blocks: List<TextNoteBlock>) {
    val repaired = blocks.any { it.repaired }
    val needsReview = blocks.any { it.needsReview }
    val fragments = blocks.mapIndexed { index, block ->
        val text = if (block.source.type == "text" && !block.locked) block.text.readingLines() else block.text
        if (blocks.size == 1) return@mapIndexed text
        val previous = blocks.getOrNull(index - 1)?.text?.trimEnd()?.lastOrNull()
        val next = text.trim().firstOrNull()
        val space = previous != null && next != null && previous.isAsciiWord() && next.isAsciiWord()
        (if (space) " " else "") + text.trim()
    }
}

internal fun TextNote.paragraphs(): List<NoteParagraph> {
    if (body.isEmpty()) return emptyList()
    val parts = body.flatMap { block ->
        if (block.source.type != "text" || block.locked) return@flatMap listOf(block)
        val split = inlineHeading.split(block.text)
        val originals = inlineHeading.split(block.originalText)
        if (split.size == 1 || split.size != originals.size) return@flatMap listOf(block)
        split.mapIndexed { i, part -> block.copy(text = part, originalText = originals[i]) }
    }
    // OCR occasionally orders two adjacent boxes on one physical line right-to-left.
    // Reorder only the reading view when their geometry clearly identifies the row.
    val readingParts = parts.toMutableList()
    val reordered = mutableSetOf<String>()
    for (i in 0 until readingParts.lastIndex) {
        val right = readingParts[i]
        val left = readingParts[i + 1]
        if (!manualOrder && isReversedRow(right, left)) {
            readingParts[i] = left
            readingParts[i + 1] = right
            reordered += left.source.id
            reordered += right.source.id
        }
    }
    return buildList {
        var start = 0
        for (index in 1 until readingParts.size) {
            val previous = readingParts[index - 1]
            val next = readingParts[index]
            val adjacent = next.source.order == previous.source.order + 1 ||
                ((previous.source.id in reordered || next.source.id in reordered) &&
                    kotlin.math.abs(next.source.order - previous.source.order) <= 2)
            if (!adjacent || !continuesReadingParagraph(previous, next)) {
                add(NoteParagraph(readingParts.subList(start, index)))
                start = index
            }
        }
        add(NoteParagraph(readingParts.subList(start, readingParts.size)))
    }
}

// Reading layout may join adjacent OCR boxes after a sentence. Keep the stricter
// continuesParagraph rule below for proofreading overlap protection.
private fun continuesReadingParagraph(previous: TextNoteBlock, next: TextNoteBlock): Boolean {
    if (previous.source.type != "text" || next.source.type != "text" ||
        headingStart.containsMatchIn(next.originalText.trimStart())) return false
    val above = previous.source.lineBounds() ?: return continuesParagraph(previous, next)
    val below = next.source.lineBounds() ?: return continuesParagraph(previous, next)
    val height = maxOf(above.height, below.height)
    if (minOf(above.height, below.height) < height * .55f) return false
    if (listOf(previous, next).any { it.source.confidence > 0f && it.source.confidence < .45f }) return false
    val left = previous.originalText.trim()
    val right = next.originalText.trim()
    if (left.isEmpty() || right.isEmpty()) return false
    val sameRow = kotlin.math.abs(below.centerY - above.centerY) <= height * .3f
    if (sameRow) {
        if (repeatedShortTail(left, right)) return false
        val gap = below.left - above.right
        val shortLabels = left.length < 8 && right.length < 8 &&
            !left.last().isSentenceMark() && right.first() !in "，。！？、：；"
        return !shortLabels && gap in -height * .2f..height * .85f
    }
    val verticalGap = below.top - above.bottom
    val overlap = minOf(above.right, below.right) - maxOf(above.left, below.left)
    if (below.centerY <= above.centerY + height * .5f ||
        verticalGap !in -height * .2f..height * 1.15f ||
        kotlin.math.abs(below.left - above.left) > height * .9f ||
        overlap < minOf(above.width, below.width) * .35f) return false
    // Short labels and numbered headings should remain independent.
    if (headingStart.containsMatchIn(left) && left.length < 14) return false
    if (right.length < 6 && right.first() !in "，。！？、：；" &&
        !right.endsParagraphSentence()) return false
    if (left.endsParagraphSentence()) {
        return left.length >= 12 && (right.length >= 6 || right.endsParagraphSentence())
    }
    return true
}

// A short box that repeats a neighboring line ending may belong to another row.
private fun repeatedShortTail(first: String, second: String): Boolean {
    val short = if (first.length <= second.length) first else second
    val long = if (first.length <= second.length) second else first
    return short.length in 2..6 && long.length > short.length && long.endsWith(short)
}

private fun isReversedRow(right: TextNoteBlock, left: TextNoteBlock): Boolean {
    if (right.source.type != "text" || left.source.type != "text" || right.locked || left.locked ||
        listOf(right, left).any { it.source.confidence > 0f && it.source.confidence < .45f } ||
        left.source.order != right.source.order + 1 ||
        headingStart.containsMatchIn(left.originalText.trimStart())) return false
    if (repeatedShortTail(left.originalText.trim(), right.originalText.trim())) return false
    if (maxOf(left.originalText.trim().length, right.originalText.trim().length) < 12) return false
    val a = left.source.lineBounds() ?: return false
    val b = right.source.lineBounds() ?: return false
    val height = maxOf(a.height, b.height)
    return minOf(a.height, b.height) >= height * .55f &&
        kotlin.math.abs(a.centerY - b.centerY) <= height * .3f &&
        b.left - a.right in -height * .2f..height * .85f
}

private fun String.readingLines(): String {
    val lines = lines()
    if (lines.size == 1) return this
    return buildString {
        lines.forEachIndexed { index, line ->
            val part = line.trim()
            if (index > 0) {
                val previous = lines[index - 1].trim()
                when {
                    previous.isEmpty() || part.isEmpty() || headingStart.containsMatchIn(part) -> append('\n')
                    previous.lastOrNull()?.isAsciiWord() == true && part.firstOrNull()?.isAsciiWord() == true -> append(' ')
                }
            }
            append(part)
        }
    }
}

private fun Char.isSentenceMark() = this in "。！？!?；;."

private val headingStart = Regex("^(?:[一二三四五六七八九十]+[、，.]|[（(][一二三四五六七八九十0-9]+[）)]|[0-9]+[、.)](?![0-9])|第[一二三四五六七八九十0-9]+[章节条]|[•●▪]|[-*]\\s)")
private val inlineHeading = Regex("(?<=[。！？])(?=\\s*[一二三四五六七八九十]+[、，][\u3400-\u9fff])")
private val numberedHeading = Regex("^\\s*[一二三四五六七八九十]+[、，]")
private const val closingMarks = "”’」』》）)]\""

internal fun String.endsParagraphSentence(): Boolean =
    trimEnd().trimEnd(*closingMarks.toCharArray()).lastOrNull()?.let { it in "。！？!?；;." } ?: false

private fun Char.isAsciiWord() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9'

internal fun continuesParagraph(previous: TextNoteBlock, next: TextNoteBlock): Boolean {
    if (previous.source.type != "text" || next.source.type != "text" ||
        next.source.order != previous.source.order + 1) return false
    if (previous.originalText.endsParagraphSentence() || headingStart.containsMatchIn(next.originalText.trimStart())) return false
    if (previous.originalText.length >= 12 && numberedHeading.containsMatchIn(previous.originalText)) return false
    val above = previous.source.lineBounds()
    val below = next.source.lineBounds()
    if (above == null || below == null) return above == null && below == null && !previous.locked && !next.locked
    val lineHeight = maxOf(above.height, below.height)
    val overlap = minOf(above.right, below.right) - maxOf(above.left, below.left)
    return below.centerY > above.centerY + lineHeight * .35f &&
        below.top - above.bottom < lineHeight * 1.25f &&
        below.left - above.left < lineHeight * 1.4f &&
        overlap >= minOf(above.width, below.width) * .25f
}

private data class LineBounds(val left: Float, val right: Float, val top: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val centerY get() = (top + bottom) / 2
}

private fun ContentBlock.lineBounds(): LineBounds? {
    val points = polygon.ifEmpty { lines.flatMap { it.polygon } }
    if (points.size < 3 || points.any { it.size != 2 || !it.all(Float::isFinite) }) return null
    return LineBounds(points.minOf { it[0] }, points.maxOf { it[0] }, points.minOf { it[1] }, points.maxOf { it[1] })
        .takeIf { it.height > 0 && it.width > 0 }
}

// A correction to one OCR line must not repeat text already present in its continuation.
internal fun overlapsContinuation(left: String, right: String, revisedLeft: String, revisedRight: String): Boolean {
    fun overlap(before: String, after: String): Int {
        val end = before.trimEnd().trimEnd(*closingMarks.toCharArray())
        val start = after.trimStart()
        return (minOf(12, end.length, start.length) downTo 1).firstOrNull { length ->
            val suffix = end.takeLast(length)
            suffix.first().isLetterOrDigit() && start.startsWith(suffix)
        } ?: 0
    }
    return overlap(revisedLeft, revisedRight) > overlap(left, right)
}
