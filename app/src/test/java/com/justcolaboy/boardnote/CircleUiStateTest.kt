package com.justcolaboy.boardnote.data

import org.junit.Assert.*
import org.junit.Test

class CircleUiStateTest {
    @Test fun navigationClearsPostAndImageAcrossDestinations() {
        val feed = CircleSelection().feed("circle-a")
        val detail = feed.detail("post-a")
        assertEquals(CirclePage.Detail, detail.page)
        assertEquals(feed, detail.back())
        val publish = feed.publish("note-a").copy(image = true)
        val changed = publish.selectNote("note-b")
        assertFalse(changed.image)
        assertEquals("note-b", changed.note)
        assertEquals(feed, changed.back())
        assertEquals(CircleSelection(), feed.back().feed("circle-b").back())
        assertNull(feed.feed("circle-b").post)
    }

    @Test fun previewOmitsShareTemplateHeadings() {
        assertEquals("第一行 第二行", circlePreview("板书笔记\n\n正文\n\n第一行\n第二行"))
        assertEquals("普通正文", circlePreview("普通正文"))
        assertEquals("abc…", circlePreview("abcdef", 3))
        assertEquals("第一行\n\n第二行\n", circleBody("板书笔记\n\n正文\n\n第一行\n\n第二行\n"))
        assertEquals("正文是内容\n下一行", circleBody("正文是内容\n下一行"))
    }
}
