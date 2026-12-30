package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.*
import org.junit.Test

class NoteArchiveTest {
    private fun unpack(data: ByteArray) = buildMap {
        ZipInputStream(ByteArrayInputStream(data)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(put(entry.name, zip.readBytes()) == null)
            }
        }
    }

    @Test fun boardCropCoordinatesAndRelativeLinksRoundTrip() {
        val assets = File("src/main/assets")
        val doc = decodeResultDocument(File(assets, "result_v0.1.json").readText(), "sample")
        val destination = ByteArrayOutputStream()
        writeNoteArchive(destination, doc, textNoteFor(doc), doc.image.width, doc.image.height) { rect, out ->
            out.write(rect.toString().toByteArray())
        }
        val files = unpack(destination.toByteArray())
        val text = files.getValue("notes.md").decodeToString()
        val decoded = decodeResultDocument(files.getValue("result.json").decodeToString(), "sample")
        assertEquals("", decoded.image.path)
        assertEquals(doc.blocks.size + 2, files.size)
        assertEquals(doc.blocks.map { it.relations }, decoded.blocks.map { it.relations })
        for (block in decoded.blocks) {
            val path = requireNotNull(block.crop)
            assertTrue(text.contains("]($path)"))
            val rect = requireNotNull(block.cropRect(doc.image.width, doc.image.height, doc.image.width, doc.image.height))
            assertEquals(rect.toString(), files.getValue(path).decodeToString())
        }
    }

    @Test fun keepsReviewsAndAiSeparateAndOnlyIncludesOriginalOnRequest() {
        val block = ContentBlock("../bad", "text", 1, text = "机器文字", crop = "/private/old",
            lines = listOf(TextLine("t", machineText = "机器文字")),
            polygon = listOf(listOf(-1f, -2f), listOf(100f, 0f), listOf(104f, 51f), listOf(0f, 50f)))
        val doc = ResultDocument("0.1", "id", "r", ImageInfo("/private/page", 100, 50),
            blocks = listOf(block, ContentBlock("b", "text", 2, text = "未核对段落", status = "needs_review")))
            .withBlockReviews(mapOf(block.id to listOf("人工校对[甲]")))
        val note = textNoteFor(doc).copy(summary = TextNotePoint("汇总内容。", block.id, false),
            keyPoints = listOf(TextNotePoint("要点。", block.id, false)))
        val buffer = ByteArrayOutputStream()
        writeNoteArchive(buffer, doc, note, 50, 25, "png", { it.write(byteArrayOf(1, 2, 3)) }) { rect, out ->
            assertEquals(CropRect(0, 0, 50, 25), rect)
            out.write(9)
        }
        val files = unpack(buffer.toByteArray())
        assertEquals(setOf("assets/original.png", "assets/block-0001.jpg", "notes.md", "result.json"), files.keys)
        assertArrayEquals(byteArrayOf(1, 2, 3), files.getValue("assets/original.png"))
        val md = files.getValue("notes.md").decodeToString()
        assertTrue(md.contains("人工校对\\[甲\\]") && md.contains("【待核对】未核对段落"))
        assertTrue(md.contains("汇总内容。") && md.contains("要点。") && md.contains("没有可用的原图坐标"))
        val json = files.getValue("result.json").decodeToString()
        assertFalse(json.contains("/private") || json.contains("汇总内容"))
        val exported = decodeResultDocument(json, "id")
        assertEquals("assets/original.png", exported.image.path)
        assertEquals("机器文字", exported.blocks.first().lines.single().machineText)
        assertEquals("人工校对[甲]", exported.blocks.first().editableText.single())
        assertEquals("confirmed", exported.blocks.first().status)
    }

    @Test fun rejectsBadCoordinatesAndScalesAxesSeparately() {
        val b = ContentBlock("b", "text", 0, polygon = listOf(listOf(2f, 10f), listOf(70f, 10f), listOf(70f, 38f)))
        assertEquals(CropRect(1, 2, 34, 8), b.cropRect(50, 25, 100, 100))
        assertNull(b.copy(polygon = List(4) { listOf(1f, Float.NaN) }).cropRect(10, 10, 20, 20))
        assertNull(b.copy(polygon = List(4) { listOf(-2f, -3f) }).cropRect(10, 10, 20, 20))
    }
}