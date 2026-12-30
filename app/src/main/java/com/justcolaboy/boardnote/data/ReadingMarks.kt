package com.justcolaboy.boardnote.data

import kotlinx.serialization.Serializable

@Serializable
internal data class ReadingAnchor(val blockId: String, val quote: String, val before: String, val after: String)

@Serializable
internal data class ReadingMark(val id: String, val anchor: ReadingAnchor, val kind: String, val comment: String = "")

internal fun readingAnchor(block: String, text: String, start: Int, end: Int): ReadingAnchor {
    require(start >= 0 && end in (start + 1)..text.length && end - start <= 1000)
    val quote = text.substring(start, end)
    require(quote.isNotBlank())
    return ReadingAnchor(block, quote, text.substring(maxOf(0, start - 24), start),
        text.substring(end, minOf(end + 24, text.length)))
}

internal data class ReadingFragment(val blockId: String, val text: String, val paragraph: Int)
internal data class ReadingLocation(val fragment: Int, val start: Int, val end: Int)

internal fun resolveReadingMark(anchor: ReadingAnchor, fragments: List<ReadingFragment>): ReadingLocation? {
    if (anchor.quote.isBlank()) return null
    var match: ReadingLocation? = null
    fragments.forEachIndexed { index, fragment ->
        if (fragment.blockId != anchor.blockId) return@forEachIndexed
        val text = fragment.text
        var start = text.indexOf(anchor.quote)
        while (start >= 0) {
            val end = start + anchor.quote.length
            val before = if (anchor.before.isEmpty()) start == 0
                else start >= anchor.before.length && text.regionMatches(start - anchor.before.length, anchor.before, 0, anchor.before.length)
            val after = if (anchor.after.isEmpty()) end == text.length
                else text.regionMatches(end, anchor.after, 0, anchor.after.length)
            if (before && after) {
                if (match != null) return null
                match = ReadingLocation(index, start, end)
            }
            start = text.indexOf(anchor.quote, start + 1)
        }
    }
    return match
}
