package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import org.junit.Assert.*
import org.junit.Test

class ReadingMarksTest {
    @Test fun wholeBlockRequiresBothBoundaries() {
        val anchor = readingAnchor("b", "可导", 0, 2)
        assertNotNull(resolveReadingMark(anchor, listOf(ReadingFragment("b", "可导", 0))))
        for (changed in listOf("不可导", "可导性", "可导。", "连续")) {
            assertNull(resolveReadingMark(anchor, listOf(ReadingFragment("b", changed, 0))))
        }
    }

    @Test fun doesNotAttachToWrongBlockOrDuplicateContext() {
        val text = "在开区间内可导，并在闭区间连续。"
        val anchor = readingAnchor("b", text, 5, 7)
        val fragment = ReadingFragment("b", text, 1)
        assertEquals(ReadingLocation(0, 5, 7), resolveReadingMark(anchor, listOf(fragment)))
        assertNull(resolveReadingMark(anchor, listOf(fragment.copy(blockId = "other"))))
        assertNull(resolveReadingMark(anchor, listOf(fragment, fragment.copy(paragraph = 2))))
        assertNull(resolveReadingMark(anchor, listOf(fragment.copy(text = "在开区间内不" + text.drop(5)))))
    }
}
