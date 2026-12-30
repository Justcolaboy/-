package com.justcolaboy.boardnote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CourseArchiveRepositoryTest {
    @Test fun exportedReadingPdfOpensAndHasMultiplePages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File.createTempFile("course-reading", ".pdf", context.cacheDir)
        try {
            file.outputStream().use { writeReadingPdf(it, "# 课程讲义\n" + "一条用于验证分页的正文。\n".repeat(140)) }
            val fd = android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            android.graphics.pdf.PdfRenderer(fd).use { reader ->
                assertTrue(reader.pageCount > 1)
                reader.openPage(0).use { page -> assertEquals(595, page.width) }
            }
        } finally { file.delete() }
    }

    @Test fun importsIndependentCourseAndEditsMarksUsingRemappedIds(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "archive-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val original = repo.createSample()
        try {
            repo.saveSample(original.id, original.quad)
            val course = repo.createCourse("物理")
            repo.moveNotes(setOf(original.id), course)
            val doc = requireNotNull(repo.result(requireNotNull(repo.get(original.id))))
            val block = textNoteFor(doc).body.first()
            val mark = ReadingMark("original-mark", readingAnchor(block.source.id, block.text, 0, block.text.length), "highlight")
            repo.saveReadingMark(original.id, mark)
            val exported = buildCourseArchive(context, repo, course, null, false, false)
            assertTrue(runCatching {
                repo.importCourse(exported.manifest.copy(notes = exported.manifest.notes.map { it.copy(image = true) }), emptyMap())
            }.isFailure)
            assertEquals(listOf(course), repo.courses().map { it.id })
            val clone = repo.importCourse(exported.manifest, emptyMap())
            val reopened = NoteRepository(context, name)
            val imported = reopened.list().single { it.courseId == clone }
            assertNotEquals(original.id, imported.id)
            assertFalse(File(context.filesDir, imported.imagePath).exists())
            assertEquals(block.text, textNoteFor(requireNotNull(reopened.result(imported))).body.first().text)
            val saved = reopened.readingMarks(imported.id).single()
            assertNotEquals(mark.id, saved.id)
            val edited = saved.copy(kind = "comment", comment = "回顾公式")
            reopened.saveReadingMark(imported.id, edited)
            assertEquals(listOf(edited), reopened.readingMarks(imported.id))
            reopened.deleteReadingMark(imported.id, saved.id)
            assertTrue(reopened.readingMarks(imported.id).isEmpty())
            assertEquals(listOf(mark), reopened.readingMarks(original.id))
        } finally {
            File(context.filesDir, original.imagePath).delete()
            context.deleteDatabase(name)
        }
    }
}
