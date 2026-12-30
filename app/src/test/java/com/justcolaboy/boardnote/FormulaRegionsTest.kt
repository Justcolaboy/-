package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.FormulaPoint
import com.justcolaboy.boardnote.data.FormulaRegion
import com.justcolaboy.boardnote.data.FormulaRegions
import com.justcolaboy.boardnote.data.NoteBlockLayout
import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ImageInfo
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.data.model.ReviewedFormula
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class FormulaRegionsTest {
    private val line = FormulaRegion(0.0, 4.0, 300.0, 40.0)

    @Test fun narrowsMixedTextAndKeepsFunctionArguments() {
        val formula = FormulaRegions.locate("例如：f(x,y)=x²，这里结束", line).single()
        assertTrue(formula.left > 0)
        assertTrue(formula.right < line.right)
        assertTrue(formula.right - formula.left > line.right * .32)
        assertEquals(line.top, formula.top, 0.0)
        assertEquals(line.bottom, formula.bottom, 0.0)
    }

    @Test fun preservesSkewWhenProjectingAnInnerSpan() {
        val quad = listOf(FormulaPoint(0.0, 20.0), FormulaPoint(100.0, 0.0),
            FormulaPoint(100.0, 10.0), FormulaPoint(0.0, 30.0))
        assertEquals(listOf(FormulaPoint(25.0, 15.0), FormulaPoint(75.0, 5.0),
            FormulaPoint(75.0, 15.0), FormulaPoint(25.0, 25.0)),
            FormulaRegions.project(FormulaRegion(25.0, 0.0, 75.0, 30.0), quad))
    }

    @Test fun formulaLayoutRoundTripPreservesOriginalTextAndGeometry() {
        val block = ContentBlock("line-1", "text", 1, text = "混排 f(x)=a")
        val source = ResultDocument("0.1", "note", "revision", ImageInfo("photo", 100, 100),
            blocks = listOf(block))
        val review = ReviewedFormula("f(x)=a", listOf(listOf(1f, 3f), listOf(8f, 2f),
            listOf(8f, 4f), listOf(1f, 5f)))
        val layout = NoteBlockLayout(formulas = mapOf(block.id to review))
        val restored = Json.decodeFromString<NoteBlockLayout>(Json.encodeToString(layout)).apply(source)
        assertEquals(block.copy(reviewedFormula = review), restored.blocks.single())
        assertEquals(block, source.blocks.single())
    }

    @Test fun detectsPrimeFunctionsAndLimitButSkipsDatesAndProse() {
        assertEquals(line, FormulaRegions.locate("f'(x)", line).single())
        assertEquals(line, FormulaRegions.locate("lim_{x→0}sin(x)/x", line).single())
        assertTrue(FormulaRegions.locate("日期：2026-12-30", line).isEmpty())
        assertTrue(FormulaRegions.locate("第 12 页", line).isEmpty())
        assertTrue(FormulaRegions.locate("chapter notes 42", line).isEmpty())
    }
}


