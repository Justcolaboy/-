package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.slideOrder
import com.justcolaboy.boardnote.data.limitIndex
import com.justcolaboy.boardnote.data.MaterialPage
import org.junit.Assert.*
import org.junit.Test

class MaterialPageTest {
    @Test fun boundedIndexKeepsPageNumbers() {
        val (pages, limited) = limitIndex(listOf(MaterialPage(1, "a".repeat(99_999)), MaterialPage(2, "abc"), MaterialPage(3, "tail")))
        assertTrue(limited)
        assertEquals(listOf(1, 2, 3), pages.map { it.number })
        assertEquals(listOf(99_999, 1, 0), pages.map { it.text.length })
    }
    @Test fun slidesFollowPresentationRelationshipsIncludingHiddenSlides() {
        assertEquals(listOf("slides/slide8.xml", "slides/slide2.xml"),
            slideOrder(listOf("r8", "r2"), mapOf("r2" to "slides/slide2.xml", "r8" to "slides/slide8.xml")))
        assertTrue(runCatching { slideOrder(listOf("r"), mapOf("r" to "../../secret")) }.isFailure)
        assertTrue(runCatching { slideOrder(listOf("missing"), emptyMap()) }.isFailure)
    }
}
