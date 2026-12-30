package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ResultDocument

internal data class TextNoteBlock(
    val source: ContentBlock, val text: String, val repaired: Boolean = false, val originalText: String = text
) {
    val needsReview = source.status == "needs_review" || source.lines.any { it.status == "needs_review" }
    val locked = source.status == "confirmed" || source.lines.any { it.humanText != null || it.status == "confirmed" }
}

internal data class NoteCitation(val blockId: String, val quote: String, val needsReview: Boolean,
    val noteId: String? = null, val title: String? = null)

internal data class TextNotePoint(val text: String, val blockId: String, val needsReview: Boolean,
    val citations: List<NoteCitation> = emptyList())

internal data class TextNote(
    val body: List<TextNoteBlock>,
    val summary: TextNotePoint? = null,
    val keyPoints: List<TextNotePoint> = emptyList(),
    val related: Boolean = false,
    val links: List<ReadingLink> = emptyList(),
    val supplements: List<WebSupplement> = emptyList(),
    val searchTopic: String? = null,
    val manualOrder: Boolean = false
)

internal fun textNoteFor(document: ResultDocument): TextNote =
    TextNote(document.blocks.sortedBy { it.order }.mapNotNull { block ->
        val text = block.editableText.joinToString("\n")
        if (text.isBlank()) null else TextNoteBlock(block, text)
    }, links = document.readingLinks(), manualOrder = document.manualOrder)

private val markdownPunctuation = Regex("[\\\\`*_{}\\[\\]<>()#+.!|~-]")

internal fun escapeMarkdown(text: String) = markdownPunctuation.replace(text) { "\\${it.value}" }

internal fun TextNote.toFileText(markdown: Boolean): String = buildString {
    fun heading(text: String, level: Int) {
        if (markdown) append("#".repeat(level)).append(' ')
        appendLine(text).appendLine()
    }
    fun safe(text: String) = if (markdown) escapeMarkdown(text) else text
    fun point(text: String, needsReview: Boolean) {
        if (needsReview) append("【待核对】")
        appendLine(safe(text))
    }

    heading("板书笔记", 1)
    summary?.let {
        heading("摘要（AI 归纳）", 2)
        point(it.text, it.needsReview)
        appendLine()
    }
    if (keyPoints.isNotEmpty()) {
        heading("知识点（AI 归纳）", 2)
        keyPoints.forEach {
            append(if (markdown) "- " else "• ")
            point(it.text.replace('\n', ' '), it.needsReview)
            it.citations.filter { citation -> citation.noteId != null }.forEach { citation ->
                appendLine("  同课程笔记《${safe(citation.title.orEmpty())}》 · ${safe(citation.quote)}")
            }
        }
        appendLine()
    }
    if (related) appendLine("归纳时参考了相邻的相关笔记。")
    if (supplements.isNotEmpty()) {
        heading("网页补充", 2)
        supplements.forEach { entry ->
            point(entry.text, false)
            entry.sources.forEach { source ->
                val url = source.url
                if (markdown) appendLine("- [${safe(source.title)}](<$url>)")
                else appendLine("  ${source.title} $url")
            }
            appendLine()
        }
    }
    if (links.isNotEmpty()) {
        heading("板书关系", 2)
        links.forEach { link ->
            append(if (markdown) "- " else "• ")
            append(safe(link.from)).append(if (link.arrow) " → " else " — ").appendLine(safe(link.to))
        }
        appendLine()
    }
    heading("正文", 2)
    paragraphs().forEach { paragraph ->
        if (markdown && paragraph.blocks.first().source.type == "title") append("### ")
        if (paragraph.repaired) append("【AI 修订，待核对】")
        point(paragraph.fragments.joinToString(""), paragraph.needsReview && !paragraph.repaired)
        appendLine()
    }
}
