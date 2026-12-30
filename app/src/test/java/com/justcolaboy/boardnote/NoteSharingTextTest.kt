package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.TextNote
import com.justcolaboy.boardnote.data.TextNoteBlock
import com.justcolaboy.boardnote.data.TextNotePoint
import com.justcolaboy.boardnote.data.shareBody
import com.justcolaboy.boardnote.data.shareText
import com.justcolaboy.boardnote.data.hasShareableAi
import com.justcolaboy.boardnote.data.model.ContentBlock
import org.junit.Assert.*
import org.junit.Test

class NoteSharingTextTest {
    @Test fun aiIsOptionalLocalAndDoesNotReplaceOriginalView() {
        val raw = TextNote(listOf(
            TextNoteBlock(ContentBlock("a", "text", 2), "原文甲"),
            TextNoteBlock(ContentBlock("b", "text", 1), "原文乙")
        ))
        val organized = TextNote(raw.body.map { it.copy(text = "整理正文") },
            summary = TextNotePoint("摘要中文", "a", false),
            keyPoints = listOf(TextNotePoint("知识点中文", "b", true)))
        assertFalse(hasShareableAi(null))
        assertFalse(hasShareableAi(raw))
        assertTrue(hasShareableAi(organized))
        val plain = shareText(raw, true, organized, false)
        assertFalse(plain.contains("摘要中文"))
        val shared = shareText(raw, true, organized, true)
        assertTrue(shared.indexOf("原文甲") < shared.indexOf("原文乙"))
        assertFalse(shared.contains("整理正文"))
        assertTrue(shared.contains("摘要中文"))
        assertTrue(shared.contains("【待核对】知识点中文"))
        assertEquals(shared, shared.toByteArray(Charsets.UTF_8).toString(Charsets.UTF_8))
        assertEquals(plain, shareText(raw, true, null, true))
    }
    @Test fun originalViewKeepsDisplayedOrderAndExcludesSummary() {
        val first = TextNoteBlock(ContentBlock("a", "text", 2), "第一行")
        val second = TextNoteBlock(ContentBlock("b", "text", 1), "第二行")
        val note = TextNote(listOf(first, second), summary = TextNotePoint("私有摘要", "a", false))
        val text = shareBody(note, originalView = true)
        assertTrue(text.indexOf("第一行") < text.indexOf("第二行"))
        assertFalse(text.contains("私有摘要"))
        assertFalse(text.contains("http"))
    }

    @Test fun defaultExcludesAiContent() {
        val block = TextNoteBlock(ContentBlock("a", "text", 1), "正文修订")
        val text = shareBody(TextNote(listOf(block), summary = TextNotePoint("摘要", "a", false)))
        assertTrue(text.contains("正文修订"))
        assertFalse(text.contains("摘要"))
    }
}
