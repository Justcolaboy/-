package com.justcolaboy.boardnote

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class CourseCatalogTest {
    @Test fun versionElevenUpgradePreservesNotesAndMaterialsThenSupportsAtomicArchive(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "catalog-${UUID.randomUUID()}.db"
        val initial = NoteRepository(context, name)
        val note = initial.createSample()
        val pdfId = UUID.randomUUID().toString()
        val pdf = initial.materialFile(pdfId, "pdf")
        try {
            initial.saveSample(note.id, note.quad)
            val course = initial.createCourse("物理")
            val other = initial.createCourse("化学")
            initial.moveNotes(setOf(note.id), course)
            initial.toggleFavorite(note.id, true)
            val space = initial.courseMaterialSpace(course)
            val instance = initial.get(note.id)
            pdf.parentFile?.mkdirs()
            pdf.writeText("catalog fixture")
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("INSERT INTO materials(id,lesson_id,name,kind,pages) VALUES (?,?,'原资料','pdf','[[\"2\",\"原文\"]]')",
                    arrayOf(pdfId, space))
                db.execSQL("ALTER TABLE notes DROP COLUMN chapter_id")
                db.execSQL("ALTER TABLE materials DROP COLUMN chapter_id")
                db.execSQL("DROP TABLE favorite_members")
                db.execSQL("DROP TABLE favorite_folders")
                db.execSQL("DROP TABLE chapters")
                db.version = 11
            }
            val repo = NoteRepository(context, name)
            assertEquals(instance, repo.get(note.id))
            assertNull(repo.get(note.id)?.chapterId)
            assertNull(repo.courseMaterials(course).single().chapterId)
            assertEquals(listOf(MaterialPage(2, "原文")), repo.courseMaterials(course).single().pages)
            repo.saveChapter(course, null, "动力学")
            repo.saveChapter(course, null, "能量")
            repo.saveChapter(other, null, "结构")
            val first = repo.chapters(course).first().id
            val second = repo.chapters(course).last().id
            val foreign = repo.chapters(other).single().id
            repo.shiftChapter(course, first, 1)
            repo.saveChapter(course, first, "运动")
            assertEquals(listOf(second, first), repo.chapters(course).map { it.id })
            repo.saveFavoriteFolder(null, "实验")
            repo.saveFavoriteFolder(null, "复习")
            val folders = repo.favoriteFolders().map { it.id }.toSet()
            repo.archiveNote(note.id, course, first, folders)
            repo.moveMaterialToChapter(pdfId, course, first)
            assertTrue(runCatching { repo.moveMaterialToChapter(pdfId, course, foreign) }.isFailure)
            assertTrue(runCatching { repo.moveNotes(setOf(note.id), course, foreign) }.isFailure)
            assertTrue(runCatching { repo.archiveNote(note.id, other, foreign, setOf(Long.MAX_VALUE)) }.isFailure)
            val reopened = NoteRepository(context, name)
            assertEquals(folders, reopened.folderMemberships().getValue(note.id))
            assertEquals(first, reopened.get(note.id)?.chapterId)
            assertEquals(first, reopened.courseMaterials(course).single().chapterId)
            reopened.deleteChapter(first)
            reopened.deleteFavoriteFolder(folders.first())
            assertEquals(course, reopened.get(note.id)?.courseId)
            assertEquals(instance?.resultJson, reopened.get(note.id)?.resultJson)
            assertNull(reopened.get(note.id)?.chapterId)
            assertNull(reopened.courseMaterials(course).single().chapterId)
            assertEquals("catalog fixture", pdf.readText())
            assertTrue(reopened.get(note.id)?.favorite == true)
            assertEquals(folders - folders.first(), reopened.folderMemberships().getValue(note.id))
        } finally {
            pdf.delete()
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }
}
