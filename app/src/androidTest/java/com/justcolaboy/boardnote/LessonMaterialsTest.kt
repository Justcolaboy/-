package com.justcolaboy.boardnote

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LessonMaterialsTest {
    @Test fun mergesRealNotesAndFilesAcrossOldLessons(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "merge-files-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val input = File.createTempFile("pages", ".pdf", context.cacheDir)
        val slides = File.createTempFile("slides", ".pptx", context.cacheDir)
        val owned = mutableListOf<File>()
        try {
            val pdfDocument = android.graphics.pdf.PdfDocument()
            try {
                val pdf = pdfDocument
                repeat(2) {
                    val page = pdf.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(200, 300, it + 1).create())
                    pdf.finishPage(page)
                }
                input.outputStream().use { pdf.writeTo(it) }
            } finally { pdfDocument.close() }
            ZipOutputStream(slides.outputStream()).use { zip ->
                fun entry(path: String, xml: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(xml.toByteArray())
                    zip.closeEntry()
                }
                entry("ppt/presentation.xml", """<p:presentation xmlns:p="p" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldId r:id="r8"/><p:sldId r:id="r2"/></p:presentation>""")
                entry("ppt/_rels/presentation.xml.rels", """<Relationships><Relationship Id="r2" Type="x/slide" Target="slides/slide2.xml"/><Relationship Id="r8" Type="x/slide" Target="slides/slide8.xml"/></Relationships>""")
                entry("ppt/slides/slide8.xml", "<slide><t>定义</t></slide>")
                entry("ppt/slides/slide2.xml", "<slide><t>定理</t></slide>")
            }
            val course = repo.createCourse("线代")
            val other = repo.createCourse("其他")
            val first = repo.createLesson(course, "一")
            val second = repo.createLesson(course, "二")
            val a = repo.createSample()
            val b = repo.createSample()
            val c = repo.createSample()
            listOf(a, b, c).forEach { note ->
                owned.add(File(requireNotNull(repo.imageUri(note).path)))
            }
            listOf(a, b, c).forEach { repo.saveSample(it.id, it.quad) }
            repo.moveNotes(setOf(a.id, b.id), course)
            repo.moveNotes(setOf(c.id), other)
            repo.importMaterial(first, Uri.fromFile(input), "课件.pdf", "pdf")
            repo.importMaterial(second, Uri.fromFile(slides), "课件.pptx", "pptx")
            val pdf = repo.materials(first).single()
            val ppt = repo.materials(second).single()
            owned += repo.materialFile(pdf.id, pdf.kind)
            owned += repo.materialFile(ppt.id, ppt.kind)
            val hashes = owned.map { it.readBytes().toList() }
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("UPDATE notes SET lesson_id=?,lesson_order=0 WHERE id=?", arrayOf(first, a.id))
                db.execSQL("UPDATE notes SET lesson_id=?,lesson_order=0 WHERE id=?", arrayOf(second, b.id))
                db.version = 10
            }
            val reopened = NoteRepository(context, name)
            assertEquals(listOf(first), reopened.lessons(course).map { it.id })
            assertEquals(listOf(a.id, b.id).toSet(), reopened.lessonsForNote(a.id).map { it.id }.toSet())
            assertEquals(listOf(a.id, b.id), reopened.lessonPages(first).map { it.id })
            assertEquals(course, reopened.get(b.id)?.courseId)
            assertEquals(b.resultJson, reopened.get(b.id)?.resultJson)
            assertTrue(reopened.imageUri(b).let { File(requireNotNull(it.path)).isFile })
            val materials = reopened.materials(first).associateBy { it.id }
            assertEquals(2, materials.getValue(pdf.id).pages.size)
            assertEquals(listOf("定义", "定理"), materials.getValue(ppt.id).pages.map { it.text })
            assertEquals(hashes, owned.map { it.readBytes().toList() })
            assertTrue(reopened.lessonForNote(c.id) != first)
        } finally {
            owned.forEach { it.delete() }
            input.delete()
            slides.delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun mergesVersionTenLessonsWithoutChangingMaterialIds(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "merge-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        try {
            val course = repo.createCourse("课程")
            val first = repo.createLesson(course, "一")
            val second = repo.createLesson(course, "二")
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL("INSERT INTO materials(id,lesson_id,name,kind,pages) VALUES ('test-id',?,'课件','pdf','[]')", arrayOf(second))
                db.version = 10
            }
            val reopened = NoteRepository(context, name)
            assertEquals(listOf(first), reopened.lessons(course).map { it.id })
            assertEquals("test-id", reopened.materials(first).single().id)
        } finally { context.deleteDatabase(name) }
    }

    @Test fun importReopenAndCascadeCleanup(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "materials-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val input = File.createTempFile("slides", ".pptx", context.cacheDir)
        var owned: File? = null
        try {
            ZipOutputStream(input.outputStream()).use { zip ->
                fun entry(path: String, xml: String) {
                    zip.putNextEntry(ZipEntry(path))
                    zip.write(xml.toByteArray())
                    zip.closeEntry()
                }
                entry("ppt/presentation.xml", """<p:presentation xmlns:p="p" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><p:sldId r:id="r8"/><p:sldId r:id="r2"/></p:presentation>""")
                entry("ppt/_rels/presentation.xml.rels", """<Relationships><Relationship Id="r2" Type="x/slide" Target="slides/slide2.xml"/><Relationship Id="r8" Type="x/slide" Target="slides/slide8.xml"/></Relationships>""")
                entry("ppt/slides/slide8.xml", """<slide show="0"><t>第一页</t></slide>""")
                entry("ppt/slides/slide2.xml", """<slide><t>第二页</t></slide>""")
            }
            val course = repo.createCourse("物理")
            val lesson = repo.createLesson(course, "第一课")
            repo.importMaterial(lesson, Uri.fromFile(input), "课件.pptx", "pptx")
            val material = NoteRepository(context, name).materials(lesson).single()
            owned = repo.materialFile(material.id, material.kind)
            assertEquals(listOf("第一页", "第二页"), material.pages.map { it.text })
            assertEquals(listOf(1, 2), material.pages.map { it.number })
            assertTrue(owned.isFile)
            repo.deleteCourse(course)
            assertFalse(owned.exists())
        } finally {
            owned?.delete()
            input.delete()
            context.deleteDatabase(name)
        }
    }
}
