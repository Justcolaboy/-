package com.justcolaboy.boardnote.data

internal const val SECTION_ALL = -1L
internal const val SECTION_FAVORITES = -2L

internal fun favoriteSectionNotes(notes: List<NoteRecord>, memberships: Map<String, Set<Long>>, folder: Long?): List<NoteRecord> =
    notes.filter { note ->
        val folders = memberships[note.id].orEmpty()
        note.trashedAt == null && if (folder == null) note.favorite || folders.isNotEmpty() else folder in folders
    }.distinctBy { it.id }
internal const val SECTION_UNCLASSIFIED = 0L

internal fun orderedLibrarySections(courses: List<NoteCourse>, recent: List<Long>): List<Long> {
    val available = listOf(SECTION_UNCLASSIFIED) + courses.map { it.id }
    val ranked = recent.filter { it in available }.distinct()
    return listOf(SECTION_ALL, SECTION_FAVORITES) + ranked + available.filterNot { it in ranked }
}

internal fun librarySectionNotes(notes: List<NoteRecord>, section: Long): List<NoteRecord> =
    notes.filter {
        it.trashedAt == null && when (section) {
            SECTION_ALL -> true
            SECTION_FAVORITES -> it.favorite
            SECTION_UNCLASSIFIED -> it.courseId == null
            else -> it.courseId == section
        }
    }
