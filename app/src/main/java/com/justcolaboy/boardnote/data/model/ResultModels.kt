package com.justcolaboy.boardnote.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

@Serializable
data class ResultDocument(
    @SerialName("schema_version") val schemaVersion: String,
    @SerialName("note_id") val noteId: String,
    @SerialName("revision_id") val revisionId: String,
    val image: ImageInfo,
    @SerialName("board_quad") val boardQuad: List<List<Float>> = emptyList(),
    val quality: QualityInfo = QualityInfo(),
    val blocks: List<ContentBlock> = emptyList(),
    @SerialName("reading_order") val readingOrder: List<String> = emptyList(),
    val review: ReviewInfo = ReviewInfo(),
    @Transient val manualOrder: Boolean = false
)

@Serializable
data class ImageInfo(
    val path: String,
    val width: Int,
    val height: Int,
    val orientation: Int = 1
)

@Serializable
data class QualityInfo(
    val blur: Float = 0f,
    val glare: Float = 0f,
    val occlusion: Float = 0f
)

@Serializable
data class ContentBlock(
    val id: String,
    val type: String,
    val order: Int,
    val polygon: List<List<Float>> = emptyList(),
    val bbox: List<Int> = emptyList(),
    val status: String = "auto",
    val confidence: Float = 0f,
    val text: String? = null,
    val crop: String? = null,
    val lines: List<TextLine> = emptyList(),
    val relations: List<Relation> = emptyList(),
    val reviewedFormula: ReviewedFormula? = null
) {
    val editableText: List<String>
        get() = if (lines.isNotEmpty()) lines.map { it.displayText } else listOfNotNull(text)
}

@Serializable
data class ReviewedFormula(val latex: String, val polygon: List<List<Float>>)

@Serializable
data class TextLine(
    val id: String,
    val polygon: List<List<Float>> = emptyList(),
    @SerialName("machine_text") val machineText: String = "",
    @SerialName("human_text") val humanText: String? = null,
    val confidence: Float = 0f,
    val alternatives: List<Alternative> = emptyList(),
    val status: String = "auto",
    val edits: List<EditRecord> = emptyList()
) {
    val displayText: String
        get() = humanText ?: machineText
}

@Serializable
data class Alternative(
    val text: String,
    val score: Float
)

@Serializable
data class EditRecord(
    val field: String,
    val before: String? = null,
    val after: String? = null,
    val timestamp: Long = 0
)

@Serializable
data class Relation(
    val to: String,
    val type: String,
    val confidence: Float = 0f,
    val status: String = "pending",
    val polyline: List<List<Float>> = emptyList()
)

@Serializable
data class ReviewInfo(
    val total: Int = 0,
    @SerialName("needs_review") val needsReview: Int = 0,
    val confirmed: Int = 0
)

internal fun ResultDocument.withBlockReviews(reviews: Map<String, List<String>?>): ResultDocument {
    if (reviews.isEmpty()) return this
    val reviewed = blocks.map { block ->
        if (block.id !in reviews) return@map block
        val edits = reviews[block.id]
        block.copy(
            status = "confirmed",
            text = edits?.joinToString("\n") ?: block.text,
            lines = block.lines.mapIndexed { index, line ->
                val edited = edits?.getOrNull(index)
                val humanText = if (edited == null) line.humanText else edited.takeUnless { it == line.machineText }
                line.copy(humanText = humanText, status = "confirmed")
            }
        )
    }
    return copy(blocks = reviewed, review = review.copy(
        needsReview = reviewed.count { it.status == "needs_review" },
        confirmed = reviewed.count { it.status == "confirmed" }
    ))
}

