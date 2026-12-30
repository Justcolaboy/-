package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.data.model.TextLine
import kotlinx.serialization.Serializable
import java.util.UUID

internal val noteBlockTypes = setOf("text", "title", "note", "formula", "diagram", "table")

// Keep the OCR result and existing text reviews independent from manual layout edits.
@Serializable
internal data class NoteBlockLayout(
    val order: List<String> = emptyList(),
    val types: Map<String, String> = emptyMap(),
    val added: List<ContentBlock> = emptyList(),
    val formulas: Map<String, com.justcolaboy.boardnote.data.model.ReviewedFormula> = emptyMap()
) {
    fun apply(document: ResultDocument): ResultDocument {
        if (order.isEmpty() && types.isEmpty() && added.isEmpty() && formulas.isEmpty()) return document
        val byId = (document.blocks.sortedBy { it.order } + added).associateBy { it.id }
        val blocks = (order + byId.keys).distinct().mapNotNull(byId::get).mapIndexed { index, block ->
            block.copy(order = index + 1, type = types[block.id] ?: block.type,
                reviewedFormula = formulas[block.id] ?: block.reviewedFormula)
        }
        return document.copy(
            blocks = blocks,
            manualOrder = order.isNotEmpty(),
            readingOrder = blocks.map { it.id },
            review = document.review.copy(
                total = blocks.size,
                needsReview = blocks.count { it.status == "needs_review" },
                confirmed = blocks.count { it.status == "confirmed" }
            )
        )
    }
}

internal fun ResultDocument.manualBlock(type: String, polygon: List<List<Float>>, text: String?): ContentBlock {
    require(type in noteBlockTypes) { "内容类型无效" }
    require(polygon.size == 4 && polygon.all { point ->
        point.size == 2 && point[0] in 0f..image.width.toFloat() && point[1] in 0f..image.height.toFloat()
    }) { "选区超出原图" }
    val left = polygon.minOf { it[0] }
    val top = polygon.minOf { it[1] }
    val right = polygon.maxOf { it[0] }
    val bottom = polygon.maxOf { it[1] }
    require(right - left >= 1f && bottom - top >= 1f) { "选区太小" }
    val area = listOf(listOf(left, top), listOf(right, top), listOf(right, bottom), listOf(left, bottom))
    val label = text?.trim().orEmpty()
    require(type !in setOf("text", "title", "note") || label.isNotBlank()) { "请输入内容" }
    val id = "manual-${UUID.randomUUID()}"
    return ContentBlock(
        id = id,
        type = type,
        order = blocks.size + 1,
        polygon = area,
        status = "confirmed",
        text = label.ifEmpty { null },
        lines = listOf(TextLine(id, area, humanText = label, status = "confirmed"))
    )
}

