package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.*
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryOrderingTest {
    private fun note(id: String, created: Long, modified: Long, pinned: Boolean = false) =
        NoteRecord(id, "unused", "draft", modified, emptyList(), null, false, 100, 100, pinned = pinned, created = created)

    @Test fun changingSortKeepsPinnedNotesFirst() {
        val first = note("first", 1, 8)
        val second = note("second", 2, 3)
        val pinned = note("pin", 0, 0, pinned = true)
        val notes = listOf(first, second, pinned)
        assertEquals(listOf(pinned, first, second), sortLibrary(notes, LibraryOrder.MODIFIED, false))
        assertEquals(listOf(pinned, second, first), sortLibrary(notes, LibraryOrder.CREATED, false))
        assertEquals(listOf(pinned, first, second), sortLibrary(notes, LibraryOrder.OLDEST, false))
    }

    @Test fun trashSortsByDeletionDateAndIgnoresPinnedState() {
        val older = note("older", 1, 1, pinned = true).copy(trashedAt = 10)
        val newer = note("newer", 2, 2).copy(trashedAt = 20)
        assertEquals(listOf(newer, older), sortLibrary(listOf(older, newer), LibraryOrder.OLDEST, true))
    }
}