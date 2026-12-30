package com.justcolaboy.boardnote

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.prepareNoteShare
import com.justcolaboy.boardnote.data.readNote
import com.justcolaboy.boardnote.data.shareBody
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

class NoteSharingTest {
    @Test fun attachmentsContainOnlyChosenContent(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "share-test-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, database)
        val files = mutableListOf<File>()
        try {
            val note = repo.createSample()
            files += File(context.filesDir, note.imagePath)
            repo.saveSample(note.id, note.quad)
            val expected = shareBody(readNote(context, repo, note.id).original)
            val img = File.createTempFile("original-", ".img", context.cacheDir)
            files.first().copyTo(img, overwrite = true)
            files += img
            val zipFile = File.createTempFile("share-", ".zip", context.cacheDir)
            files += zipFile
            com.justcolaboy.boardnote.data.writeShareZip(zipFile, expected, img)
            for (withImage in listOf(false, true)) {
                val intent = prepareNoteShare(context, repo, note.id, withImage)
                assertEquals(Intent.ACTION_SEND, intent.action)
                assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(if (withImage) "application/zip" else "text/plain", intent.type)
                @Suppress("DEPRECATION")
                val uri = requireNotNull(intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
                assertEquals(1, intent.clipData?.itemCount)
                assertEquals(uri, intent.clipData?.getItemAt(0)?.uri)
                val input = requireNotNull(context.contentResolver.openInputStream(uri))
                if (!withImage) input.use { assertEquals(expected, it.readBytes().toString(Charsets.UTF_8)) }
                else ZipInputStream(input).use { zip ->
                    val entries = mutableListOf<String>()
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        entries += entry.name
                        val bytes = zip.readBytes()
                        if (entry.name == "note.txt") assertEquals(expected, bytes.toString(Charsets.UTF_8))
                        else assertArrayEquals(files.first().readBytes(), bytes)
                    }
                    assertEquals(listOf("note.txt", "original.${com.justcolaboy.boardnote.data.originalExtension(img)}"), entries)
                }
            }
            val reading = readNote(context, repo, note.id)
            val organized = reading.original.copy(
                summary = com.justcolaboy.boardnote.data.TextNotePoint("本篇摘要", "b", false),
                keyPoints = listOf(com.justcolaboy.boardnote.data.TextNotePoint("本篇知识点", "b", false))
            )
            val withAi = prepareNoteShare(context, repo, note.id, true, reading.original, true, true, organized)
            @Suppress("DEPRECATION")
            val aiUri = requireNotNull(withAi.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM))
            ZipInputStream(requireNotNull(context.contentResolver.openInputStream(aiUri))).use { zip ->
                assertEquals("note.txt", zip.nextEntry?.name)
                val text = zip.readBytes().toString(Charsets.UTF_8)
                assertTrue(text.contains("本篇摘要"))
                assertTrue(text.contains("本篇知识点"))
                assertTrue(zip.nextEntry?.name?.startsWith("original.") == true)
                zip.readBytes()
                assertNull(zip.nextEntry)
            }
        } finally {
            files.forEach { it.delete() }
            context.deleteDatabase(database)
        }
    }
}
