package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.NoteRecord
import com.justcolaboy.boardnote.data.OcrResultException
import com.justcolaboy.boardnote.data.decodeResultDocument
import com.justcolaboy.boardnote.data.model.withBlockReviews
import com.justcolaboy.boardnote.data.validateResultBinding
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class ResultParsingTest {

    @Test
    fun parsesSampleResult() {
        val file = File("src/main/assets/result_v0.1.json")
        val document = decodeResultDocument(file.readText(), "local-id")

        assertEquals("0.1", document.schemaVersion)
        assertEquals(6, document.blocks.size)
        assertEquals("b3", document.blocks[2].id)
        assertEquals("needs_review", document.blocks[2].status)
        assertEquals("needs_review", document.blocks[2].lines[1].status)
        assertEquals("b3", document.blocks[1].relations.first().to)
        assertEquals("arrow", document.blocks[1].relations.first().type)
    }

    @Test
    fun appliesHumanTextToOneLineWithoutReplacingMachineEvidence() {
        val raw = File("src/main/assets/result_v0.1.json").readText()
        val original = decodeResultDocument(raw, "local-id")
        val paragraph = original.blocks.single { it.id == "b3" }
        val text = listOf("修订第一行", paragraph.lines[1].displayText)

        val reviewed = original.withBlockReviews(mapOf(paragraph.id to text))
        val after = reviewed.blocks.single { it.id == paragraph.id }

        assertEquals(text, after.lines.map { it.displayText })
        assertEquals(paragraph.lines.map { it.machineText }, after.lines.map { it.machineText })
        assertEquals(paragraph.lines[1].humanText, after.lines[1].humanText)
        assertEquals(paragraph.polygon, after.polygon)
        assertEquals(original.readingOrder, reviewed.readingOrder)
        assertEquals("confirmed", after.status)
        assertEquals(0, reviewed.review.needsReview)
        assertEquals(1, reviewed.review.confirmed)
    }

    @Test
    fun resultBindingRequiresSampleProvenanceEvenWhenDimensionsMatch() {
        val document = decodeResultDocument(File("src/main/assets/result_v0.1.json").readText(), "local-id")
        val ordinaryImage = note(sample = false, width = document.image.width, height = document.image.height).copy(resultJson = null)
        assertRejected { validateResultBinding(ordinaryImage, document, document.image.width, document.image.height) }
    }

    @Test
    fun resultBindingChecksDecodedUprightDimensions() {
        val document = decodeResultDocument(File("src/main/assets/result_v0.1.json").readText(), "local-id")
        assertRejected { validateResultBinding(note(sample = true, document.image.width, document.image.height), document, document.image.width + 1, document.image.height) }
    }

    @Test
    fun parsesObservedPipelineResultFromA() {
        val raw = File("src/debug/assets/a_handoff/result.json").readText()
        val document = decodeResultDocument(raw, "local-id")
        val firstBlock = document.blocks.first()

        assertEquals("local-id", document.noteId)
        assertEquals(4096, document.image.width)
        assertEquals(3072, document.image.height)
        assertEquals(1, document.image.orientation)
        assertEquals(8, document.blocks.size)
        assertEquals(4, document.review.needsReview)
        assertEquals(listOf(359f, 301f), firstBlock.polygon.first())
        assertEquals(1, firstBlock.order)
        assertEquals("line-001", document.readingOrder.first())
        assertEquals("needs_review", firstBlock.status)
        assertEquals("WHITEBOARD RW SANPLE TET", firstBlock.lines.single().machineText)
        assertEquals("auto", document.blocks[2].status)
    }

    @Test
    fun retainsStructuredErrorFromTheSharedNoTextFixture() {
        val raw = File("../schema/samples/empty.json").readText()
        val failure = assertThrows(OcrResultException::class.java) {
            decodeResultDocument(raw, "local-id")
        }
        assertEquals("NO_TEXT", failure.code)
        assertTrue(failure.retryable)
        assertEquals("NO_TEXT: Empty protocol fixture", failure.message)
    }

    @Test
    fun rejectsDuplicateReadingOrder() {
        val file = File("src/debug/assets/a_handoff/result.json")
        val document = Json.parseToJsonElement(file.readText()).jsonObject
        val blocks = document.getValue("blocks").jsonArray
        val firstOrder = blocks.first().jsonObject.getValue("order")
        val repeated = JsonObject(blocks[1].jsonObject + ("order" to firstOrder))
        val invalid = JsonObject(document + ("blocks" to JsonArray(listOf(blocks.first(), repeated) + blocks.drop(2))))

        assertThrows(IllegalArgumentException::class.java) {
            decodeResultDocument(invalid.toString(), "local-id")
        }
    }

    private fun note(sample: Boolean, width: Int, height: Int) = NoteRecord(
        id = "local-id", imagePath = "notes/image.jpg", status = "complete", modified = 1,
        quad = List(8) { 0f }, resultJson = "{}", sample = sample, width = width, height = height
    )

    private fun assertRejected(block: () -> Unit) {
        try { block(); fail("Expected binding validation to reject the record") } catch (_: IllegalArgumentException) { }
    }
}
