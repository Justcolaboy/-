package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.evidenceScore
import com.justcolaboy.boardnote.data.keywordEvidenceMatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LessonEvidenceScoreTest {
    @Test fun requiresSharedOriginalTerms() {
        assertTrue(evidenceScore("速度变化率", "速度变化率是加速度") >= 2)
        assertEquals(0, evidenceScore("速度变化率", "电路串联"))
        assertEquals(0, evidenceScore("", "原文"))
        assertEquals(0, evidenceScore("a11A11+a12A12+a13A13", "13212"))
        assertEquals(0, evidenceScore("a11A11+a12A12", "a11A11 的其他式子"))
        assertTrue(keywordEvidenceMatch("行列式展开定理", "使用行列式展开定理计算"))
        assertEquals(false, keywordEvidenceMatch("13212", "13212"))
    }
}
