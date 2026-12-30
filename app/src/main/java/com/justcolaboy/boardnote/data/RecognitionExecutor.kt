package com.justcolaboy.boardnote.data

import android.net.Uri
import com.justcolaboy.boardnote.data.model.ResultDocument
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class RecognitionSource(val noteId: String, val imagePath: String, val sha256: String)

data class RecognitionRequest(
    val source: RecognitionSource,
    val imageUri: Uri,
    val quad: List<Float>,
    val detailMode: Boolean = false
)

sealed interface RecognitionOutcome {
    data class Success(val source: RecognitionSource, val rawJson: String) : RecognitionOutcome
    data class Failure(val code: String, val message: String, val retryable: Boolean) : RecognitionOutcome
}

fun interface RecognitionExecutor {
    suspend fun execute(request: RecognitionRequest): RecognitionOutcome
}

object UnavailableRecognitionExecutor : RecognitionExecutor {
    override suspend fun execute(request: RecognitionRequest) = RecognitionOutcome.Failure(
        "MODEL_LOAD_FAILED", "端侧识别模型尚未接入，请稍后重试。草稿已保留。", true
    )
}

fun recognitionMessage(failure: RecognitionOutcome.Failure): String = when (failure.code) {
    "INVALID_IMAGE" -> "图片无法读取，请重新拍摄或选择图片。"
    "NO_TEXT" -> "未检测到文字，请调整板面或换一张图片。"
    "MODEL_LOAD_FAILED" -> "识别模型暂不可用，请稍后重试。"
    "SAVE_FAILED" -> failure.message
    "INFERENCE_FAILED" -> "识别执行失败，请重试或调整板面。"
    else -> "识别失败，请检查图片后重试。"
}

fun validateRecognitionSource(expected: RecognitionSource, actual: RecognitionSource) {
    require(expected == actual) { "识别结果来源与当前原图不一致" }
}

// Executors must echo the local note ID and relative image path in the A protocol image.
fun validateProducedResult(source: RecognitionSource, document: ResultDocument, raw: String) {
    val image = Json.parseToJsonElement(raw).jsonObject["image"]?.jsonObject
        ?: error("识别结果缺少来源图片")
    require(image["id"]?.jsonPrimitive?.contentOrNull == source.noteId &&
        image["path"]?.jsonPrimitive?.contentOrNull == source.imagePath && document.noteId == source.noteId) {
        "识别结果未绑定当前笔记原图"
    }
}
