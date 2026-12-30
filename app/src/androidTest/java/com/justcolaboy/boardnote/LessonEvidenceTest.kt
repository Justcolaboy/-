package com.justcolaboy.boardnote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class LessonEvidenceTest {
    @Test fun lessonOrderPersistsAndOtherLessonsStaySeparate(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "lesson-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val notes = mutableListOf<NoteRecord>()
        try {
            repeat(3) {
                val draft = repo.createSample(BoardSample.MOCK).also(notes::add)
                repo.saveSample(draft.id, draft.quad)
            }
            val course = repo.createCourse("物理")
            repo.moveNotes(notes.map { it.id }.toSet(), course)
            val first = repo.createLesson(course, "第一课")
            val second = repo.createLesson(course, "第二课")
            repo.orderLesson(first, listOf(notes[1].id, notes[0].id))
            repo.orderLesson(second, listOf(notes[2].id))
            assertTrue(repo.lessonAvailable(course, first).none { it.id == notes[2].id })
            assertTrue(runCatching { repo.orderLesson(first, listOf(notes[2].id)) }.isFailure)
            val reopened = NoteRepository(context, name)
            assertEquals(listOf(notes[1].id, notes[0].id), reopened.lessonPages(first).map { it.id })
            assertEquals(listOf(notes[2].id), reopened.lessonPages(second).map { it.id })
            assertEquals(setOf(notes[0].id, notes[1].id), reopened.lessonsForNote(notes[0].id).map { it.id }.toSet())
            assertTrue(runCatching { repo.orderLesson(first, listOf("missing")) }.isFailure)
            assertEquals(2, reopened.lessonPages(first).size)
            assertTrue(reopened.lessonEvidence(notes[0].id, "missing").isEmpty())
            repo.setTrashed(setOf(notes[1].id), true)
            assertEquals(listOf(notes[0].id), reopened.lessonPages(first).map { it.id })
        } finally {
            notes.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }
}
