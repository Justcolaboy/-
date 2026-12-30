package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class BoardRelationsTest {
    private fun block(id: String, x: Float) = ContentBlock(id, "text", x.toInt(), text = id,
        polygon = listOf(listOf(x, 0f), listOf(x+40, 0f), listOf(x+40, 20f), listOf(x, 20f)))
    private val blocks = listOf(block("条件", 0f), block("结论", 120f))
    private val doc = ResultDocument("0.1", "n", "r", ImageInfo("test", 160, 40), blocks = blocks)
    private fun stroke(x: Int, y: Int, a: Int, b: Int) =
        BoardStroke(StrokePoint(x.toFloat(),y.toFloat()), StrokePoint(a.toFloat(),b.toFloat()))
    private val shaft = stroke(42,10,118,10)
    private val wings = listOf(stroke(118,10,109,4), stroke(109,16,118,10))

    @Test fun arrowsRequireTwoWingsAndPreserveRealDirection() {
        val detected = matchStrokes(blocks, listOf(shaft, shaft.copy(a = shaft.b, b = shaft.a)) + wings).single()
        assertEquals("条件", detected.from)
        assertEquals("结论", detected.edge.to)
        assertEquals("arrow", detected.edge.type)
        assertTrue(detected.pending)
        assertEquals(listOf(118f, 10f), detected.edge.polyline.last())
        val reverse = matchStrokes(blocks, listOf(shaft, stroke(42,10,51,4), stroke(42,10,51,16))).single()
        assertEquals("结论", reverse.from)
        assertEquals("arrow", reverse.edge.type)
        assertEquals("link", matchStrokes(blocks, listOf(shaft, wings.first())).single().edge.type)
        assertEquals("link", matchStrokes(blocks, listOf(shaft)).single().edge.type)
    }

    @Test fun rejectsUnderlinesTableCornersAndCrossingText() {
        val rows = listOf(block("top", 0f), block("bottom", 0f).copy(
            polygon = block("bottom", 0f).polygon.map { listOf(it[0], it[1]+100f) }))
        assertTrue(matchStrokes(rows, listOf(stroke(-3,10,-3,110))).isEmpty())
        assertTrue(matchStrokes(blocks, listOf(stroke(42,21,118,21))).isEmpty())
        assertTrue(matchStrokes(blocks, listOf(shaft, stroke(42,10,42,90))).isEmpty())
        assertTrue(matchStrokes(blocks + block("中间",60f), listOf(shaft) + wings).isEmpty())
        assertTrue(matchStrokes(blocks, listOf(stroke(1,8,35,8))).isEmpty())
    }

    @Test fun editsRoundTripWithoutChangingTextOrExportingUnconfirmedLinks() {
        val pending = doc.withLinks(matchStrokes(blocks, listOf(shaft) + wings))
        assertFalse(textNoteFor(pending).toFileText(false).contains("板书关系"))
        val confirmed = pending.withLinks(pending.editLinks(LinkAction.CONFIRM, pending.links().single()))
        val restored = decodeResultDocument(Json.encodeToString(confirmed), "n")
        assertEquals("confirmed", restored.links().single().edge.status)
        assertTrue(textNoteFor(restored).toFileText(true).contains("条件 → 结论"))
        val reversed = restored.withLinks(restored.editLinks(LinkAction.REVERSE, restored.links().single()))
        assertTrue(textNoteFor(reversed).toFileText(false).contains("结论 → 条件"))
        assertEquals(shaft.a.coords(), reversed.links().single().edge.polyline.last())
        val deleted = reversed.withLinks(reversed.editLinks(LinkAction.DELETE, reversed.links().single()))
        assertEquals(doc, deleted)
        val manual = doc.withLinks(doc.editLinks(LinkAction.ADD, BoardLink("条件", Relation("结论","link"))))
        assertTrue(textNoteFor(manual).toFileText(false).contains("条件 — 结论"))
        assertThrows(IllegalArgumentException::class.java) {
            manual.editLinks(LinkAction.ADD, BoardLink("结论", Relation("条件","link")))
        }
        for (id in listOf("条件","不存在")) assertThrows(IllegalArgumentException::class.java) {
            doc.editLinks(LinkAction.ADD, BoardLink("条件", Relation(id,"arrow")))
        }
    }
    // Canny + probabilistic Hough outputs for light/dark 340x150 boards.
    @Test fun realEdgeSegmentsVoteForOneDirection() {
        fun rect(id: String, x: Int, y: Int, w: Int, h: Int) = ContentBlock(id,"text",x,
            polygon = listOf(listOf(x,y), listOf(x+w,y), listOf(x+w,y+h), listOf(x,y+h)).map { it.map(Int::toFloat) })
        val horizontal = listOf(rect("A", 10, 50, 80, 40), rect("B", 250, 50, 80, 40))
        val vertical = listOf(rect("A", 120, 5, 80, 20), rect("B", 120, 125, 80, 20))
        assertEquals("right", "A:arrow", matchStrokes(horizontal, listOf(stroke(97,67,236,67), stroke(95,72,238,72), stroke(226,51,246,70), stroke(228,89,246,71), stroke(227,89,245,71), stroke(225,87,238,74), stroke(228,51,246,69), stroke(225,53,237,66))).joinToString { it.from + ":" + it.edge.type })
        assertEquals("left", "B:arrow", matchStrokes(horizontal, listOf(stroke(96,67,243,67), stroke(102,72,245,72), stroke(94,71,112,89), stroke(94,69,112,51), stroke(102,73,115,87), stroke(97,73,113,89), stroke(102,66,115,54), stroke(94,70,113,51))).joinToString { it.from + ":" + it.edge.type })
        assertEquals("line", "A:link", matchStrokes(horizontal, listOf(stroke(97,67,243,67), stroke(95,72,245,72))).joinToString { it.from + ":" + it.edge.type })
        assertEquals("underline", "", matchStrokes(horizontal, listOf(stroke(97,92,243,92), stroke(95,97,245,97))).joinToString { it.from + ":" + it.edge.type })
        assertEquals("empty", "", matchStrokes(horizontal, listOf()).joinToString { it.from + ":" + it.edge.type })
        assertEquals("dark", "A:arrow", matchStrokes(horizontal, listOf(stroke(97,67,236,67), stroke(95,72,238,72), stroke(226,51,246,70), stroke(228,89,246,71), stroke(227,89,245,71), stroke(225,87,238,74), stroke(228,51,246,69), stroke(225,53,237,66))).joinToString { it.from + ":" + it.edge.type })
        assertEquals("vertical", "A:arrow", matchStrokes(vertical, listOf(stroke(161,115,161,29), stroke(158,113,158,31), stroke(162,121,174,109), stroke(163,115,172,106), stroke(146,109,158,121), stroke(149,106,157,114), stroke(161,121,174,108), stroke(146,108,159,121), stroke(147,106,157,115), stroke(163,114,171,106))).joinToString { it.from + ":" + it.edge.type })
    }
}
