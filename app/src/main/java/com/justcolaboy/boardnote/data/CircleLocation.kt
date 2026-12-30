package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ResultDocument

internal fun circlePolygon(point: TextNotePoint, document: ResultDocument, width: Int, height: Int,
    includeImage: Boolean): List<List<Float>>? {
    if (!includeImage || width <= 0 || height <= 0) return null
    val id = if (point.citations.isEmpty()) point.blockId
        else point.citations.firstOrNull { it.noteId == null }?.blockId ?: return null
    val polygon = document.blocks.firstOrNull { it.id == id }?.polygon ?: return null
    if (polygon.size != 4 || polygon.any { it.size != 2 || !it[0].isFinite() || !it[1].isFinite() ||
            it[0] !in 0f..width.toFloat() || it[1] !in 0f..height.toFloat() }) return null
    return polygon.map { listOf(it[0] / width, it[1] / height) }
}
