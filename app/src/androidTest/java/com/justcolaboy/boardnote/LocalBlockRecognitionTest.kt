package com.justcolaboy.boardnote

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.model.ContentBlock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class LocalBlockRecognitionTest {
    @Test fun localCandidateDoesNotChangeSavedNote(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "local-block-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, database)
        val input = File.createTempFile("local-block", ".webp", context.cacheDir)
        var owned: File? = null
        try {
            context.assets.open("a_handoff/input.webp").use { source ->
                input.outputStream().use(source::copyTo)
            }
            val note = repo.createImage(Uri.fromFile(input))
            owned = File(context.filesDir, note.imagePath)
            val w = note.width.toFloat()
            val h = note.height.toFloat()
            val block = ContentBlock("selected", "text", 1, polygon = listOf(
                listOf(.12f * w, .1f * h), listOf(.9f * w, .1f * h),
                listOf(.9f * w, .88f * h), listOf(.12f * w, .88f * h)
            ), text = "P", status = "confirmed")
            val candidate = PpOcrExecutor(context).recognizeBlock(repo.imageUri(note), block)
            assertTrue(candidate.isNotBlank())
            assertEquals(note.resultJson, repo.get(note.id)?.resultJson)
            assertEquals("P", block.text)
        } finally {
            owned?.delete()
            input.delete()
            context.deleteDatabase(database)
        }
    }
}
