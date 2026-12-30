package com.justcolaboy.boardnote

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

class NoteArchiveDeviceTest {
    @Test fun inaccessibleDestinationCanBeRetriedWithoutChangingTheNote(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "archive-retry-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, database)
        val record = repository.createSample(BoardSample.MOCK)
        val source = File(context.filesDir, record.imagePath)
        val target = File.createTempFile("archive-retried", ".zip", context.cacheDir)
        try {
            val note = textNoteFor(requireNotNull(repository.result(record)))
            val bad = File(target, "no-directory.zip")
            val failure = runCatching {
                saveCreatedNoteDocument(context, repository, record.id, note, Uri.fromFile(bad), NoteExportFormat.ARCHIVE, true)
            }.exceptionOrNull()
            assertTrue(failure is NoteExportFailure)
            saveCreatedNoteDocument(context, repository, record.id, note, Uri.fromFile(target), NoteExportFormat.ARCHIVE, true)
            ZipFile(target).use { zip ->
                assertNotNull(zip.getEntry("notes.md"))
                assertNotNull(zip.getEntry("assets/original.png"))
            }
            assertTrue(source.isFile)
            assertEquals(record.resultJson, repository.get(record.id)?.resultJson)
        } finally {
            target.delete()
            source.delete()
            context.deleteDatabase(database)
        }
    }

    @Test fun sampleCropsAndOriginalRoundTrip(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "archive-test-" + UUID.randomUUID() + ".db"
        val repository = NoteRepository(context, database)
        val record = repository.createSample(BoardSample.MOCK)
        val source = File(context.filesDir, record.imagePath)
        val target = File.createTempFile("archive", ".zip", context.cacheDir)
        try {
            val doc = requireNotNull(repository.result(record))
            for (include in listOf(true, false)) {
                exportArchive(context, repository, record.id, textNoteFor(doc), Uri.fromFile(target), include)
                ZipFile(target).use { zip ->
                    val json = zip.getInputStream(zip.getEntry("result.json")).bufferedReader().use { it.readText() }
                    val result = decodeResultDocument(json, record.id)
                    assertEquals(doc.blocks.size + if (include) 3 else 2, zip.size())
                    if (include) {
                        val bytes = zip.getInputStream(zip.getEntry(result.image.path)).use { it.readBytes() }
                        assertArrayEquals(source.readBytes(), bytes)
                    } else assertTrue(result.image.path.isEmpty())
                    for (block in result.blocks) {
                        val rect = requireNotNull(block.cropRect(doc.image.width, doc.image.height, doc.image.width, doc.image.height))
                        val crop = zip.getInputStream(zip.getEntry(requireNotNull(block.crop))).use { BitmapFactory.decodeStream(it) }
                        assertEquals(rect.width, crop.width)
                        assertEquals(rect.height, crop.height)
                        crop.recycle()
                    }
                }
            }
        } finally {
            target.delete()
            source.delete()
            context.deleteDatabase(database)
        }
    }
}
