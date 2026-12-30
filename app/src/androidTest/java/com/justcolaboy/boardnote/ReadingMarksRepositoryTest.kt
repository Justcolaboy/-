package com.justcolaboy.boardnote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ReadingMarksRepositoryTest {
    @Test fun persistsEditsWithoutChangingTheNote(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "marks-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, database)
        val note = repo.createSample()
        try {
            repo.saveSample(note.id, note.quad)
            val before = repo.get(note.id)
            val mark = ReadingMark("first", readingAnchor("b", "可导", 0, 2), "highlight")
            repo.saveReadingMark(note.id, mark)
            val reopened = NoteRepository(context, database)
            assertEquals(listOf(mark), reopened.readingMarks(note.id))
            val edited = mark.copy(kind = "comment", comment = "检查假设")
            reopened.saveReadingMark(note.id, edited)
            assertEquals(listOf(edited), reopened.readingMarks(note.id))
            assertEquals(before, reopened.get(note.id))
            reopened.deleteReadingMark(note.id, mark.id)
            assertTrue(reopened.readingMarks(note.id).isEmpty())
        } finally {
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(database)
        }
    }
}
