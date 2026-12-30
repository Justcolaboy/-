package com.justcolaboy.boardnote

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.decodeResultDocument
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailOcrTest {
    @Test fun detailModeReturnsCoordinatesInTheUprightOriginal(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "detail-ocr-" + UUID.randomUUID() + ".db"
        val repository = NoteRepository(context, database)
        val input = File.createTempFile("detail-ocr", ".webp", context.cacheDir)
        var image: File? = null
        try {
            context.assets.open("a_handoff/input.webp").use { source -> input.outputStream().use(source::copyTo) }
            val sample = repository.createImage(Uri.fromFile(input))
            image = File(context.filesDir, sample.imagePath)
            val left = sample.width * .12f
            val top = sample.height * .10f
            val right = sample.width * .90f
            val bottom = sample.height * .88f
            val request = repository.recognitionRequest(sample.id,
                listOf(left, top, right, top, right, bottom, left, bottom)).copy(detailMode = true)
            val result = PpOcrExecutor(context).execute(request)
            check(result is RecognitionOutcome.Success) { "Expected text on the selected board: " + result }
            val decoded = decodeResultDocument(result.rawJson, sample.id)
            assertTrue(decoded.blocks.isNotEmpty())
            for (block in decoded.blocks) {
                assertTrue(block.editableText.any { it.isNotBlank() })
                assertTrue(block.polygon.all { (x, y) -> x in left - 8..right + 8 && y in top - 8..bottom + 8 })
            }
        } finally {
            image?.delete()
            input.delete()
            context.deleteDatabase(database)
        }
    }
}