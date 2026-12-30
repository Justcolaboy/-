package com.justcolaboy.boardnote.data

private fun keywords(text: String): Set<String> = text.filter(Char::isLetterOrDigit).lowercase().windowed(2).toSet()

internal suspend fun NoteRepository.courseSources(record: NoteRecord, current: TextNote): List<CourseSource> {
    val terms = keywords(current.body.joinToString(" ") { it.text })
    var nextRef = 301
    return adjacentCourseNotes(record).flatMapIndexed { group, other ->
        val document = result(other) ?: return@flatMapIndexed emptyList()
        val title = other.displayTitle(document)
        textNoteFor(document).body
            .map { block -> block to keywords(block.text.take(320)).intersect(terms).size }
            .filter { (block, shared) -> block.text.length >= 5 && shared >= 2 }
            .sortedByDescending { it.second }
            .take(4)
            .sortedBy { it.first.source.order }
            .map { (block, _) ->
                CourseSource(CloudCourseBlock(nextRef++, group + 1, block.text.take(320)),
                    other.id, block.source.id, title, block.needsReview)
            }
    }
}

internal suspend fun NoteRepository.currentCourseSources(record: NoteRecord, saved: List<CourseSource>): List<CourseSource> {
    val course = record.courseId ?: return emptyList()
    return saved.groupBy { it.noteId }.flatMap { (id, citations) ->
        val other = get(id)?.takeIf { it.id != record.id && it.courseId == course && it.trashedAt == null && it.status == "complete" }
            ?: return@flatMap emptyList()
        val document = result(other) ?: return@flatMap emptyList()
        val byId = textNoteFor(document).body.associateBy { it.source.id }
        citations.mapNotNull { citation ->
            val block = byId[citation.blockId] ?: return@mapNotNull null
            if (block.text.take(320) == citation.input.text) citation.copy(title = other.displayTitle(document),
                needsReview = block.needsReview) else null
        }
    }
}
