package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySectionsTest {
    @Test fun allFavoritesCombinesStarAndFolderMembershipOnlyOnce() {
        val base = NoteRecord("a", "unused", "complete", 1, emptyList(), null, false, 10, 10)
        val notes = listOf(base.copy(favorite = true), base.copy(id = "b", courseId = 9),
            base.copy(id = "c", trashedAt = 10), base.copy(id = "d"), base.copy(favorite = true))
        val memberships = mapOf("a" to setOf(1L, 2L), "b" to setOf(2L), "c" to setOf(2L))
        assertEquals(listOf("a", "b"), favoriteSectionNotes(notes, memberships, null).map { it.id })
        assertEquals(listOf("a"), favoriteSectionNotes(notes, memberships, 1).map { it.id })
        assertEquals(listOf("a", "b"), favoriteSectionNotes(notes, memberships, 2).map { it.id })
    }

    private val courses = listOf(NoteCourse(1, "物理"), NoteCourse(2, "数学"), NoteCourse(3, "化学"))

    @Test fun courseNamesAndUpdatedSections() {
        assertEquals("力学", libraryName("  力学  "))
        assertEquals("全部课程", libraryName("全部课程"))
        for (name in listOf("", "  ", "a\nb")) {
            assertTrue(runCatching { libraryName(name) }.isFailure)
        }
        val renamed = courses.map { if (it.id == 2L) it.copy(name = "代数") else it }
        assertEquals(listOf(-1L, -2L, 2L, 0L, 1L, 3L), orderedLibrarySections(renamed, listOf(2, 0)))
        val deleted = renamed.filterNot { it.id == 2L }
        assertEquals(listOf(-1L, -2L, 0L, 1L, 3L), orderedLibrarySections(deleted, listOf(0)))
    }

    @Test fun fixedSectionsAndRecentCourses() {
        assertEquals(listOf(-1L, -2L, 0L, 1L, 2L, 3L), orderedLibrarySections(courses, emptyList()))
        assertEquals(listOf(-1L, -2L, 2L, 0L, 1L, 3L), orderedLibrarySections(courses, listOf(2, 0, 2, 99)))
    }

    @Test fun favoritesSpanCoursesAndNeverIntersectCourseFilter() {
        val base = NoteRecord("a", "unused", "draft", 10, emptyList(), null, false, 100, 100)
        val notes = listOf(
            base.copy(id = "a", courseId = 1, favorite = true),
            base.copy(id = "b", courseId = 1, favorite = false),
            base.copy(id = "c", courseId = 2, favorite = true),
            base.copy(id = "d", courseId = null, favorite = true),
            base.copy(id = "e", courseId = 1, favorite = true, trashedAt = 20)
        )
        assertEquals(listOf("a", "c", "d"), librarySectionNotes(notes, SECTION_FAVORITES).map { it.id })
        assertEquals(listOf("a", "b"), librarySectionNotes(notes, 1).map { it.id })
        assertEquals(listOf("d"), librarySectionNotes(notes, SECTION_UNCLASSIFIED).map { it.id })
    }
}
