package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.BoardDetectionBounds
import com.justcolaboy.boardnote.data.boardDetectionBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoardDetectionBoundsTest {
    @Test fun boundsRoundOutAndClampAtImageEdges() {
        val points = listOf(-1.2 to 21.1, 160.0 to 12.3, 150.7 to 111.9, 3.0 to 131.1)
        assertEquals(BoardDetectionBounds(0, 12, 140, 120), boardDetectionBounds(140, 120, points))
    }

    @Test fun tinyAndNonFiniteSelectionsFallBack() {
        assertNull(boardDetectionBounds(140, 140, List(4) { 20.0 to 21.0 }))
        assertNull(boardDetectionBounds(140, 140, List(4) { Double.NaN to 21.0 }))
    }
}