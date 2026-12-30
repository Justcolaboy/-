package com.justcolaboy.boardnote.data

import android.content.Context
import com.justcolaboy.boardnote.data.model.ResultDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class NoteCourse(val id: Long, val name: String)

internal fun libraryName(input: String): String = input.trim().also {
    require(it.length in 1..80 && it.none(Char::isISOControl))
}

internal fun NoteRecord.displayTitle(result: ResultDocument?): String =
    title ?: result?.blocks?.firstNotNullOfOrNull { block ->
        block.editableText.firstOrNull { it.isNotBlank() }?.lineSequence()?.first()?.trim()
    } ?: if (sample) "示例板书" else "板书笔记"

internal enum class LibraryOrder(val label: String) {
    MODIFIED("最近修改"), CREATED("最近创建"), OLDEST("最早创建")
}

internal fun sortLibrary(notes: List<NoteRecord>, order: LibraryOrder, trash: Boolean): List<NoteRecord> {
    if (trash) return notes.sortedByDescending { it.trashedAt }
    val time = when (order) {
        LibraryOrder.MODIFIED -> compareByDescending<NoteRecord> { it.modified }
        LibraryOrder.CREATED -> compareByDescending { it.created }
        LibraryOrder.OLDEST -> compareBy { it.created }
    }
    return notes.sortedWith(compareByDescending<NoteRecord> { it.pinned }.then(time).thenBy { it.id })
}

internal suspend fun searchLibrary(
    context: Context, repository: NoteRepository, notes: List<NoteRecord>, input: String
): List<NoteRecord> = withContext(Dispatchers.IO) {
    val terms = input.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    if (terms.isEmpty()) return@withContext notes
    notes.filter { note ->
        fun matches(text: String) = terms.all { text.contains(it, ignoreCase = true) }
        if (matches(note.displayTitle(null))) return@filter true
        try {
            val doc = repository.result(note) ?: return@filter false
            val text = buildString {
                appendLine(note.displayTitle(doc))
                doc.blocks.forEach { appendLine(it.editableText.joinToString("\n")) }
            }
            if (matches(text)) return@filter true
            if (!note.textOrganized) return@filter false
            val organized = localNote(context, repository, note.id)
            val organizedText = buildString {
                appendLine(organized.summary?.text.orEmpty())
                organized.keyPoints.forEach { appendLine(it.text) }
                organized.body.filter { it.repaired }.forEach { appendLine(it.text) }
            }
            matches(text + "\n" + organizedText)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
