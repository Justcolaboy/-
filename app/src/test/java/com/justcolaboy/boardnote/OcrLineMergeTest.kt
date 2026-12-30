package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.LineFragment
import com.justcolaboy.boardnote.data.LinePoint
import com.justcolaboy.boardnote.data.mergeLineFragments
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrLineMergeTest {
    private fun box(x: Int, y: Int, w: Int, h: Int, rise: Int = 0) = LineFragment(
        listOf(LinePoint(x.toDouble(), y.toDouble()), LinePoint((x + w).toDouble(), (y + rise).toDouble()),
            LinePoint((x + w).toDouble(), (y + h + rise).toDouble()), LinePoint(x.toDouble(), (y + h).toDouble()))
    )

    @Test fun joinsNearbyFragmentsWithAlignedSlantedBaseline() {
        val parts = listOf(box(0, 0, 100, 26, 8), box(113, 9, 74, 27, 6), box(195, 16, 63, 25, 5))
        val merged = mergeLineFragments(parts)
        assertEquals(1, merged.size)
        assertEquals(258.0, merged.single().points.maxOf { it.x }, 3.0)
    }

    @Test fun preservesStaggeredRowsAndLargeGutters() {
        assertEquals(2, mergeLineFragments(listOf(box(0, 0, 100, 27), box(108, 18, 84, 26))).size)
        assertEquals(2, mergeLineFragments(listOf(box(0, 0, 100, 27), box(134, 0, 84, 26))).size)
    }

    @Test fun preservesNarrowGutterRepeatedInNearbyRows() {
        val boxes = listOf(box(0, 0, 100, 24), box(104, 0, 70, 25),
            box(10, 40, 90, 24), box(104, 40, 88, 25), box(15, 80, 83, 24), box(105, 80, 83, 25))
        assertEquals(boxes, mergeLineFragments(boxes))
    }

    @Test fun skipsCompetingCandidatesAndTallAnnotation() {
        val left = box(0, 0, 100, 25)
        assertEquals(3, mergeLineFragments(listOf(left, box(111, 0, 56, 24), box(113, 3, 63, 25))).size)
        assertEquals(2, mergeLineFragments(listOf(left, box(107, -12, 28, 48))).size)
    }

    @Test fun preservesShortLabelsAndAlignedFormulaStacks() {
        val line = box(0, 0, 100, 23)
        val label = box(107, 0, 32, 23)
        assertEquals(listOf(line, label), mergeLineFragments(listOf(line, label)))
        val cell = box(107, 0, 65, 23)
        val nextCell = box(111, 29, 64, 23)
        val stack = listOf(line, cell, nextCell)
        assertEquals(stack, mergeLineFragments(stack))
    }
}
