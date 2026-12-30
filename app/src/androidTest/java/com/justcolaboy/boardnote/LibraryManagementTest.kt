package com.justcolaboy.boardnote

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class LibraryManagementTest {
    @Test fun emptyTrashProtectsRestoredAndNewNotesAndCleansOnlyOwnedFiles(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "empty-trash-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val records = mutableListOf<NoteRecord>()
        val legacy = File(context.noBackupFilesDir, "shared-${UUID.randomUUID()}.note")
        try {
            repeat(4) { records.add(repo.createSample(BoardSample.MOCK)) }
            val (removed, restored, later, active) = records
            val course = repo.createCourse("物理")
            repo.moveNotes(setOf(removed.id, active.id), course)
            repo.toggleFavorite(active.id, true)
            repo.setTrashed(setOf(removed.id, restored.id), true)
            val snapshot = repo.list(true).map { TrashEntry(it.id, requireNotNull(it.trashedAt)) }
            repo.setTrashed(setOf(restored.id), false)
            repo.setTrashed(setOf(later.id), true)
            val owned = ownedNoteCache(context.noBackupFilesDir, removed.id).apply { writeText("owned") }
            legacy.writeText("shared")
            val activeBefore = repo.get(active.id)
            val result = repo.emptyTrash(snapshot)
            assertEquals(1, result.deleted)
            assertEquals(0, result.pendingFiles)
            assertNull(repo.get(removed.id))
            assertFalse(File(context.filesDir, removed.imagePath).exists())
            assertFalse(owned.exists())
            assertTrue(legacy.exists())
            assertNotNull(repo.get(restored.id))
            assertEquals(listOf(later.id), repo.list(true).map { it.id })
            assertEquals(activeBefore, repo.get(active.id))
            assertTrue(File(context.filesDir, active.imagePath).isFile)
            assertEquals(0, repo.emptyTrash(snapshot).deleted)
            repo.setTrashed(setOf(later.id), false)
            assertTrue(repo.list(true).isEmpty())
        } finally {
            records.forEach {
                File(context.filesDir, it.imagePath).delete()
                ownedNoteCache(context.noBackupFilesDir, it.id).delete()
            }
            legacy.delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun cleanupFailureCanBeRetriedAfterDeletionCommitted(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "trash-retry-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val note = repo.createSample(BoardSample.MOCK)
        val blocked = ownedNoteCache(context.noBackupFilesDir, note.id)
        val child = File(blocked, "block")
        try {
            blocked.mkdirs()
            child.writeText("test")
            repo.setTrashed(setOf(note.id), true)
            val snapshot = repo.list(true).map { TrashEntry(it.id, requireNotNull(it.trashedAt)) }
            val result = repo.emptyTrash(snapshot)
            assertEquals(1, result.deleted)
            assertEquals(1, result.pendingFiles)
            assertNull(repo.get(note.id))
            child.delete()
            assertEquals(0, NoteRepository(context, name).retryFileCleanup())
            assertFalse(blocked.exists())
        } finally {
            child.delete()
            blocked.delete()
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun aiOutputCannotRecreateCacheForTrashedOrDeletedNotes(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "trash-ai-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val note = repo.createSample(BoardSample.MOCK)
        val cache = NoteOutputCache(context.noBackupFilesDir, note.id, "test-key")
        val owned = ownedNoteCache(context.noBackupFilesDir, note.id)
        try {
            repo.saveAiOutput(note.id, cache, "before")
            assertTrue(owned.exists())
            repo.setTrashed(setOf(note.id), true)
            assertTrue(runCatching { repo.saveAiOutput(note.id, cache, "late") }.isFailure)
            val snapshot = repo.list(true).map { TrashEntry(it.id, requireNotNull(it.trashedAt)) }
            repo.emptyTrash(snapshot)
            assertTrue(runCatching { repo.saveAiOutput(note.id, cache, "later") }.isFailure)
            assertFalse(owned.exists())
        } finally {
            owned.delete()
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun courseRenameAndDeletePreserveNotesIncludingTrash(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "course-management-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val first = repo.createSample(BoardSample.MOCK)
        val second = repo.createSample(BoardSample.MOCK)
        try {
            val course = repo.createCourse("物理")
            val other = repo.createCourse("数学")
            repo.moveNotes(setOf(first.id, second.id), course)
            repo.toggleFavorite(first.id, true)
            repo.setTrashed(setOf(second.id), true)
            val before = listOf(first.id, second.id).map { requireNotNull(repo.get(it)) }
            repo.renameCourse(course, "  力学  ")
            repo.renameCourse(course, " 力学 ")
            assertTrue(runCatching { repo.renameCourse(course, "数学") }.isFailure)
            assertTrue(runCatching { repo.renameCourse(course, "  ") }.isFailure)
            assertEquals("力学", repo.courses().first { it.id == course }.name)
            val reopened = NoteRepository(context, name)
            assertEquals(course, reopened.get(first.id)?.courseId)
            reopened.deleteCourse(course)
            assertEquals(listOf(other), repo.courses().map { it.id })
            for (old in before) {
                assertEquals(old.copy(courseId = null), requireNotNull(repo.get(old.id)))
                assertTrue(File(context.filesDir, old.imagePath).isFile)
            }
            assertTrue(requireNotNull(repo.get(first.id)).favorite)
            assertNotNull(repo.get(second.id)?.trashedAt)
        } finally {
            File(context.filesDir, first.imagePath).delete()
            File(context.filesDir, second.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun homeShowsLastThreeCompletedRecognitionsInCompletionOrder(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "recent-test-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val image = File.createTempFile("recent-notes", ".png", context.cacheDir)
        val records = mutableListOf<NoteRecord>()
        try {
            val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            repeat(5) { records.add(repo.createImage(Uri.fromFile(image))) }
            val sample = repo.createSample(BoardSample.MOCK).also(records::add)
            repo.saveSample(sample.id, sample.quad)
            for (index in listOf(1, 2, 3, 0)) {
                val note = records[index]
                val request = repo.recognitionRequest(note.id, note.quad)
                val raw = """{"schema_version":"0.1","status":"ok","image":{"id":"${note.id}","path":"${note.imagePath}","width":40,"height":30,"orientation":"upright"},"blocks":[{"id":"b1","type":"text","polygon":[[1,1],[20,1],[20,10],[1,10]],"text":"识别结果","confidence":0.9,"review_state":"accepted","order":0}],"error":null}"""
                repo.saveRecognition(request, RecognitionOutcome.Success(request.source, raw))
            }
            repo.renameNote(records[1].id, "较早的识别")
            repo.togglePinned(records[1].id, true)
            assertEquals(listOf(0, 3, 2).map { records[it].id }, repo.recentRecognitions().map { it.id })
            repo.setTrashed(setOf(records[0].id), true)
            assertEquals(listOf(3, 2, 1).map { records[it].id }, repo.recentRecognitions().map { it.id })
            assertEquals(5, repo.list().size)
        } finally {
            image.delete()
            records.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }

    @Test fun batchMovementSearchTrashAndRestorePreserveOriginals(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "library-test-" + UUID.randomUUID() + ".db"
        val repo = NoteRepository(context, name)
        val first = repo.createSample(BoardSample.MOCK)
        val second = repo.createSample(BoardSample.MOCK)
        val ids = setOf(first.id, second.id)
        try {
            val course = repo.createCourse("  物理  ")
            assertEquals("物理", repo.courses().single().name)
            repo.moveNotes(ids, course)
            repo.renameNote(first.id, "动力学错题")
            repo.togglePinned(first.id, true)
            repo.toggleFavorite(first.id, true)
            repo.saveBlockReview(first.id, "b1", listOf("作用力复习"))
            val reopened = NoteRepository(context, name)
            assertEquals(first.id, reopened.list().first().id)
            assertTrue(reopened.list().all { it.courseId == course })
            assertEquals(first.id, searchLibrary(context, reopened, reopened.list(), "动力学 作用力").single().id)
            val partial = runCatching { repo.setTrashed(linkedSetOf(first.id, "missing"), true) }
            assertTrue(partial.isFailure)
            assertEquals(2, reopened.list().size)
            repo.setTrashed(ids, true)
            assertTrue(reopened.list().isEmpty())
            assertEquals(ids, reopened.list(true).map { it.id }.toSet())
            repo.setTrashed(ids, false)
            val restored = requireNotNull(reopened.get(first.id))
            assertEquals(first.created, restored.created)
            assertEquals(first.resultJson, restored.resultJson)
            assertTrue(restored.favorite && restored.pinned)
            assertEquals("作用力复习", reopened.result(restored)?.blocks?.first()?.editableText?.first())
            assertTrue(File(context.filesDir, first.imagePath).isFile)
        } finally {
            File(context.filesDir, first.imagePath).delete()
            File(context.filesDir, second.imagePath).delete()
            context.deleteDatabase(name)
        }
    }
}
