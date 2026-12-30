package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.localRecognitionPolygon
import com.justcolaboy.boardnote.data.suspiciousLength
import com.justcolaboy.boardnote.data.widerRecognitionWidth
import com.justcolaboy.boardnote.data.compactLineMargin
import com.justcolaboy.boardnote.data.acceptJoinedRecovery
import com.justcolaboy.boardnote.data.joinUncertainMath
import com.justcolaboy.boardnote.data.hasFormulaStructure
import com.justcolaboy.boardnote.data.keepsMathSymbols
import com.justcolaboy.boardnote.data.GlyphBox
import com.justcolaboy.boardnote.data.terminalDigit
import com.justcolaboy.boardnote.data.digitPlacement
import com.justcolaboy.boardnote.data.findGlyph
import com.justcolaboy.boardnote.data.model.ContentBlock
import org.junit.Assert.*
import org.junit.Test

class LocalBlockRecognitionTest {
    @Test fun terminalDigitRequiresEquationAndUnambiguousOffset() {
        assertEquals(4, terminalDigit("y =x2"))
        for (text in listOf("x2", "y=2x", "y=x12", "y=x2+3")) assertNull(terminalDigit(text))
        val letter = GlyphBox(179, 47, 30, 30, 90)
        val above = GlyphBox(209, 22, 24, 25, 80)
        assertEquals(-1, digitPlacement(letter, above))
        assertEquals(0, digitPlacement(letter, above.copy(y = 47)))
        val lower = GlyphBox(185, 27, 12, 13, 30)
        assertEquals(1, digitPlacement(GlyphBox(169, 7, 15, 29, 50), lower))
        assertEquals(above, findGlyph(listOf(above), 236.0, 80, 0.0))
        assertNull(findGlyph(listOf(above, above.copy(x = 234)), 236.0, 80, 0.0))
    }
    @Test fun paddingCannotReplaceProseOrLoseExistingMathSymbols() {
        assertFalse(hasFormulaStructure("空想→科学"))
        assertTrue(hasFormulaStructure("f(x)=0"))
        assertFalse(keepsMathSymbols("x⇒f(x)=0", "x=f(x)"))
        assertFalse(keepsMathSymbols("f′(x₁)=0", "f(x₁)=0"))
        assertTrue(keepsMathSymbols("f(x)=0", "f′(x)=0"))
    }
    @Test fun mathFragmentsKeepTheirOriginalSymbolsAndRejectWideGaps() {
        val left = "f(x)=x^2+3*x-1"
        val right = "g(x)=x^3+2*x-3"
        assertEquals("$left $right", joinUncertainMath(left, right, .81, .82, .20))
        assertNull(joinUncertainMath(left, right, .81, .82, .23))
        assertNull(joinUncertainMath("Pf of Product:", right, .81, .82, .20))
        assertNull(joinUncertainMath(left, right, .83, .82, .20))
        val condition = "设x,y∈(0,π/2)"
        val conclusion = "证明sin(x)+cos(y)≤2"
        assertEquals("$condition $conclusion", joinUncertainMath(condition, conclusion, .81, .82, .20))
    }
    @Test fun compactRetryAndJoinedRecoveryStayConservative() {
        assertEquals(8, compactLineMargin(.83, 100, 50))
        assertEquals(0, compactLineMargin(.84, 100, 50))
        assertEquals(0, compactLineMargin(.83, 301, 50))
        assertTrue(acceptJoinedRecovery("f(x) = x²", .90, listOf("f(x)", "x²")))
        assertFalse(acceptJoinedRecovery("f(x) = x", .90, listOf("f(x)", "x²")))
        assertFalse(acceptJoinedRecovery("f(x)  x²", .90, listOf("f(x)", "x²")))
    }
    @Test fun widerRetryRequiresLowConfidenceAndWidthAboveTheDefaultCanvas() {
        assertNull(widerRecognitionWidth(.88, 321, 48))
        assertNull(widerRecognitionWidth(Double.NaN, 321, 48))
        assertNull(widerRecognitionWidth(.879, 320, 48))
        assertEquals(352, widerRecognitionWidth(.879, 321, 48))
        assertEquals(768, widerRecognitionWidth(.879, 767, 48))
        assertNull(widerRecognitionWidth(.879, 768, 48))
        assertNull(widerRecognitionWidth(.879, 900, 48))
    }

    private fun block(width: Float, text: String) = ContentBlock(
        id = "b", type = "text", order = 1, text = text,
        polygon = listOf(listOf(0f, 0f), listOf(width, 0f), listOf(width, 20f), listOf(0f, 20f))
    )

    @Test fun longRegionWithSingleLetterNeedsReviewButShortVariablesRemainValid() {
        assertTrue(block(180f, "P").suspiciousLength())
        assertTrue(block(200f, "p").suspiciousLength())
        assertFalse(block(25f, "p").suspiciousLength())
        assertFalse(block(45f, "id").suspiciousLength())
        assertFalse(block(180f, "public static").suspiciousLength())
        assertFalse(block(180f, "P").copy(status = "confirmed").suspiciousLength())
    }

    @Test fun cropUsesOnlyTheSelectedBlockAndRejectsInvalidCorners() {
        val selected = block(180f, "P")
        assertEquals(selected.polygon, selected.localRecognitionPolygon())
        assertThrows(IllegalArgumentException::class.java) {
            selected.copy(polygon = selected.polygon.dropLast(1)).localRecognitionPolygon()
        }
        assertThrows(IllegalArgumentException::class.java) {
            selected.copy(polygon = selected.polygon.toMutableList().apply { set(0, listOf(Float.NaN, 0f)) })
                .localRecognitionPolygon()
        }
    }
}
