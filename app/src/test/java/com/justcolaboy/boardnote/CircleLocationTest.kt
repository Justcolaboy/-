package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.*
import org.junit.Assert.*
import org.junit.Test

class CircleLocationTest {
    private val polygon = listOf(listOf(10f, 20f), listOf(90f, 20f), listOf(90f, 80f), listOf(10f, 80f))
    private val doc = ResultDocument("0.1", "note", "rev", ImageInfo("image", 100, 100),
        blocks = listOf(ContentBlock("same", "text", 1, polygon = polygon)))

    @Test fun usesOnlyLocalCitationAndRequiresSharedImage() {
        val foreign = NoteCitation("same", "quote", false, "other")
        val local = NoteCitation("same", "quote", false)
        val point = TextNotePoint("知识点", "same", false, listOf(foreign, local))
        assertNull(circlePolygon(point.copy(citations = listOf(foreign)), doc, 100, 100, true))
        assertNull(circlePolygon(point, doc, 100, 100, false))
        assertEquals(listOf(listOf(.1f, .2f), listOf(.9f, .2f), listOf(.9f, .8f), listOf(.1f, .8f)),
            circlePolygon(point, doc, 100, 100, true))
        assertNull(circlePolygon(point.copy(citations = listOf(local.copy(blockId = "missing"))), doc, 100, 100, true))
        assertNull(circlePolygon(point, doc, 0, 100, true))
    }
}
