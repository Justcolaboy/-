package com.justcolaboy.boardnote.data

internal data class Lesson(val id: Long, val name: String)
internal data class Evidence(val noteId: String, val blockId: String, val title: String, val text: String)
internal data class MaterialEvidence(val material: LessonMaterial, val page: MaterialPage)

internal suspend fun NoteRepository.searchMaterialEvidence(noteId: String, query: String): List<MaterialEvidence> {
    val lesson = lessonForNote(noteId) ?: return emptyList()
    return materials(lesson).flatMap { material ->
        material.pages.filter { keywordEvidenceMatch(query, it.text) }.map { MaterialEvidence(material, it) }
    }.take(12)
}

internal fun evidenceTerms(text: String): Set<String> =
    Regex("[\\p{IsHan}]{2,}|[a-zA-Z]+").findAll(text.lowercase())
        .flatMap { match ->
            val word = match.value
            if (word.first().code > 127) word.windowed(2).asSequence() else sequenceOf(word)
        }.toSet()

internal fun evidenceScore(question: String, text: String): Int {
    val terms = evidenceTerms(question)
    val other = evidenceTerms(text)
    // Symbolic expressions cannot be justified by coincident digits or isolated variable names.
    val symbolic = question.any { it in "=+*/^−∑" } || question.count(Char::isDigit) > question.count { it.code > 127 }
    if (symbolic && question.none { it.code > 127 && it.isLetter() }) return 0
    return terms.intersect(other).size
}

internal fun keywordEvidenceMatch(query: String, text: String): Boolean {
    val needle = query.trim()
    return needle.length >= 2 && needle.any(Char::isLetter) && text.contains(needle, ignoreCase = true)
}

internal suspend fun NoteRepository.lessonEvidence(noteId: String, blockId: String): List<Evidence> {
    val note = get(noteId)?.takeIf { it.trashedAt == null && it.status == "complete" } ?: return emptyList()
    val document = result(note) ?: return emptyList()
    val block = textNoteFor(document).body.find { it.source.id == blockId } ?: return emptyList()
    if (block.needsReview || block.text.isBlank() ||
        (!block.locked && block.source.confidence < .65f)) return emptyList()
    val linked = block.source.relations.filter { it.status in setOf("confirmed", "manual") }.map { it.to }.toSet()
    val pages = lessonsForNote(noteId)
    return (listOf(note) + pages.filter { it.id != noteId }).flatMap { page ->
        val doc = result(page) ?: return@flatMap emptyList()
        textNoteFor(doc).body.filter { !it.needsReview && it.text.isNotBlank() &&
            (it.locked || it.source.confidence >= .65f) &&
            !(page.id == noteId && it.source.id == blockId) }
            .map { Evidence(page.id, it.source.id, page.displayTitle(doc), it.text) }
    }.map { it to (evidenceScore(block.text, it.text) +
        if (it.noteId == noteId && it.blockId in linked) 100 else 0) }.filter { it.second >= 2 }
        .sortedByDescending { it.second }.take(6).map { it.first }
}

internal suspend fun NoteRepository.searchLessonEvidence(noteId: String, query: String): List<Evidence> {
    val note = get(noteId)?.takeIf { it.trashedAt == null && it.status == "complete" } ?: return emptyList()
    return (listOf(note) + lessonsForNote(noteId)).distinctBy { it.id }.flatMap { page ->
        val doc = result(page) ?: return@flatMap emptyList()
        textNoteFor(doc).body.filter {
            !it.needsReview && (it.locked || it.source.confidence >= .65f) && keywordEvidenceMatch(query, it.text)
        }.map { Evidence(page.id, it.source.id, page.displayTitle(doc), it.text) }
    }.take(12)
}
