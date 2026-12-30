package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.RecognitionSource
import com.justcolaboy.boardnote.data.UnavailableRecognitionExecutor
import com.justcolaboy.boardnote.data.recognitionMessage
import com.justcolaboy.boardnote.data.validateRecognitionSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RecognitionBindingTest {
    @Test
    fun rejectsOtherImageEvenIfDimensionsCouldMatch() {
        val source = RecognitionSource("note-a", "notes/a.img", "hash-a")
        validateRecognitionSource(source, source)
        assertThrows(IllegalArgumentException::class.java) {
            validateRecognitionSource(source, RecognitionSource("note-b", "notes/b.img", "hash-b"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateRecognitionSource(source, source.copy(sha256 = "changed"))
        }
    }

    @Test
    fun mapsRecoverableErrorsToReadableMessages() {
        val messages = listOf("INVALID_IMAGE", "NO_TEXT", "MODEL_LOAD_FAILED", "INFERENCE_FAILED")
            .map { recognitionMessage(RecognitionOutcome.Failure(it, "detail", true)) }
        assertEquals(4, messages.distinct().size)
        assertTrue(messages.all { it.isNotBlank() })
    }
}
