package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ImageInfo
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.data.model.ReviewInfo
import com.justcolaboy.boardnote.data.model.TextLine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

private val resultJson = Json { ignoreUnknownKeys = true }

internal class OcrResultException(
    val code: String,
    message: String,
    val retryable: Boolean
) : IllegalArgumentException("$code: $message")

internal fun decodeResultDocument(raw: String, noteId: String): ResultDocument {
    val payload = resultJson.parseToJsonElement(raw).jsonObject
    val result = if ("note_id" in payload) {
        resultJson.decodeFromJsonElement(ResultDocument.serializer(), payload)
    } else {
        resultJson.decodeFromJsonElement(AResult.serializer(), payload).toDocument(noteId)
    }
    require(result.schemaVersion == "0.1") { "结果版本不受支持" }
    return result
}

private fun AResult.toDocument(noteId: String): ResultDocument {
    require(version == "0.1") { "结果版本不受支持" }
    require(image.id.isNotEmpty() && image.width > 0 && image.height > 0) { "来源图片信息有误" }
    require(image.orientation == "upright") { "识别结果未使用正向原图坐标" }
    if (status == "error") {
        require(blocks.isEmpty()) { "失败结果不应包含识别块" }
        val failure = requireNotNull(ocrError) { "识别失败，结果缺少错误信息" }
        throw OcrResultException(failure.code, failure.message, failure.retryable)
    }
    require(status == "ok" && ocrError == null && blocks.isNotEmpty()) { "识别结果格式有误" }

    val sortedBlocks = blocks.sortedBy { it.order }
    require(sortedBlocks.withIndex().all { (index, block) -> block.order == index }) { "阅读顺序必须从 0 连续编号" }
    require(blocks.distinctBy { it.id }.size == blocks.size) { "识别块 ID 重复" }
    val content = sortedBlocks.map { block ->
        require(block.id.isNotEmpty() && block.type == "text") { "v0.1 仅支持有效的文本块" }
        require(block.confidence in 0f..1f) { "置信度超出范围" }
        require(block.polygon.size == 4 && block.polygon.all { point ->
            point.size == 2 && point[0] in 0f..image.width.toFloat() && point[1] in 0f..image.height.toFloat()
        }) { "识别框不符合正向原图坐标" }
        val status = when (block.reviewState) {
            "accepted" -> "auto"
            "pending" -> "needs_review"
            else -> throw IllegalArgumentException("未知的核对状态")
        }
        ContentBlock(
            id = block.id,
            type = block.type,
            order = block.order + 1,
            polygon = block.polygon,
            status = status,
            confidence = block.confidence,
            text = block.text,
            lines = listOf(
                TextLine(
                    id = block.id,
                    polygon = block.polygon,
                    machineText = block.text,
                    confidence = block.confidence,
                    status = status
                )
            )
        )
    }
    return ResultDocument(
        schemaVersion = version,
        noteId = noteId,
        revisionId = "$noteId-1",
        image = ImageInfo(image.path, image.width, image.height),
        blocks = content,
        readingOrder = content.map { it.id },
        review = ReviewInfo(
            total = content.size,
            needsReview = content.count { it.status == "needs_review" }
        )
    )
}

// A's draft v0.1 is a distinct wire format from the original Android fixture.
@Serializable
private data class AResult(
    @SerialName("schema_version") val version: String,
    val status: String,
    val image: AImage,
    val blocks: List<ABlock>,
    @SerialName("error") val ocrError: AError?
)

@Serializable
private data class AImage(
    val id: String,
    val path: String,
    val width: Int,
    val height: Int,
    val orientation: String
)

@Serializable
private data class ABlock(
    val id: String,
    val type: String,
    val order: Int,
    val polygon: List<List<Float>>,
    val text: String,
    val confidence: Float,
    @SerialName("review_state") val reviewState: String
)

@Serializable
private data class AError(val code: String, val message: String, val retryable: Boolean)
