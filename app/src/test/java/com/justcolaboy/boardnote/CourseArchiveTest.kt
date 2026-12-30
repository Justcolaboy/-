package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class CourseArchiveTest {
    private val archive = CourseArchive(title = "物理", chapters = listOf(ArchiveChapter(1, "力学")),
        notes = emptyList(), materials = emptyList(), frameworks = emptyList())

    @Test fun zipRoundTripAndInvalidDirectories() {
        val output = ByteArrayOutputStream()
        writeCourseZip(output, archive, "# 物理") { error("没有附件") }
        assertEquals(archive, readCourseZip(ByteArrayInputStream(output.toByteArray())) { error("没有附件") })
        assertThrows(IllegalArgumentException::class.java) {
            validateArchiveDirectory(listOf("manifest.json", "README.md", "../outside"), archive)
        }
        val truncated = File.createTempFile("truncated-course", ".zip")
        try {
            truncated.writeBytes(output.toByteArray().dropLast(22).toByteArray())
            assertThrows(java.util.zip.ZipException::class.java) { ZipFile(truncated).close() }
        } finally { truncated.delete() }
        val traversal = ByteArrayOutputStream()
        ZipOutputStream(traversal).use { zip -> zip.putNextEntry(ZipEntry("../outside")); zip.write(1) }
        assertThrows(IllegalArgumentException::class.java) {
            readCourseZip(ByteArrayInputStream(traversal.toByteArray())) { error("不得触及文件路径") }
        }
    }

    @Test fun frameworkDropsExcludedSourceAndRemapsAllowedSource() {
        val kept = FrameworkCitation(FrameworkSource("note", "block"), "本篇引文")
        val hidden = FrameworkCitation(FrameworkSource("pdf", "", 1), "未导出的课件原句")
        val value = SavedFramework("old", listOf(kept.source, hidden.source), listOf(
            SavedFrameworkNode(1, 0, "课件知识", hidden.quote, listOf(hidden)),
            SavedFrameworkNode(2, 0, "笔记知识", "内容", listOf(kept), mastered = true)
        ))
        val scoped = scopedFramework(value, setOf("note"))
        assertEquals(listOf(1), scoped.nodes.map { it.id })
        val remapped = remapFramework(scoped, mapOf("note" to "new-note"))
        assertEquals("new-note", remapped.nodes.single().citations.single().source.owner)
        assertTrue(remapped.nodes.single().mastered)
        assertFalse(remapped.toString().contains(hidden.quote))
    }
}
