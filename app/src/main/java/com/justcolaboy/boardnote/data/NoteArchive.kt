package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ResultDocument
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.floor

internal data class CropRect(val left: Int, val top: Int, val width: Int, val height: Int)

internal fun ContentBlock.cropRect(width: Int, height: Int, sourceWidth: Int, sourceHeight: Int): CropRect? {
    require(width > 0 && height > 0 && sourceWidth > 0 && sourceHeight > 0)
    val points = polygon.ifEmpty { lines.flatMap { it.polygon } }
    if (points.size < 3 || points.any { it.size != 2 || !it.all(Float::isFinite) }) return null
    val sx = width.toDouble() / sourceWidth
    val sy = height.toDouble() / sourceHeight
    val left = floor(points.minOf { it[0] } * sx).toInt().coerceIn(0, width)
    val top = floor(points.minOf { it[1] } * sy).toInt().coerceIn(0, height)
    val right = ceil(points.maxOf { it[0] } * sx).toInt().coerceIn(0, width)
    val bottom = ceil(points.maxOf { it[1] } * sy).toInt().coerceIn(0, height)
    if (left >= right || top >= bottom) return null
    return CropRect(left, top, right - left, bottom - top)
}

private val archiveJson = Json { encodeDefaults = true; prettyPrint = true }

internal fun writeNoteArchive(
    destination: OutputStream,
    document: ResultDocument,
    note: TextNote,
    width: Int,
    height: Int,
    originalExtension: String? = null,
    writeOriginal: ((OutputStream) -> Unit)? = null,
    writeCrop: (CropRect, OutputStream) -> Unit
) {
    require((writeOriginal == null) == (originalExtension == null))
    require(originalExtension == null || originalExtension.matches(Regex("[a-z0-9]{1,8}")))
    val original = originalExtension?.let { "assets/original.$it" }
    val blocks = document.blocks.sortedBy { it.order }
    val rects = blocks.map { it.cropRect(width, height, document.image.width, document.image.height) }
    val exported = document.copy(
        image = document.image.copy(path = original.orEmpty()),
        blocks = blocks.mapIndexed { i, b ->
            b.copy(crop = if (rects[i] == null) null else "assets/block-" + (i + 1).toString().padStart(4, '0') + ".jpg")
        }
    )
    val numbers = blocks.mapIndexed { i, b -> b.id to i + 1 }.toMap()
    val markdown = buildString {
        append(note.toFileText(true))
        appendLine("## 原图核对").appendLine()
        original?.let { appendLine("[查看整张原图]($it)").appendLine() }
        val points = listOfNotNull(note.summary) + note.keyPoints
        points.forEachIndexed { i, p ->
            val here = p.citations.firstOrNull { it.noteId == null }?.blockId ?: p.blockId.takeIf { p.citations.isEmpty() }
            val path = exported.blocks.getOrNull((numbers[here] ?: 0) - 1)?.crop
            if (path != null) {
                val label = if (i == 0 && note.summary != null) "摘要" else "知识点 " + (if (note.summary == null) i + 1 else i)
                appendLine("- [$label · 相关原图]($path)")
            }
        }
        appendLine()
        exported.blocks.forEachIndexed { i, b ->
            val type = when (b.type) {
                "title" -> " · 标题"
                "note" -> " · 旁注"
                "formula" -> " · 公式"
                "diagram" -> " · 图示"
                "table" -> " · 表格"
                else -> ""
            }
            appendLine("### 第 ${i + 1} 块$type").appendLine()
            val text = b.editableText.joinToString("\n")
            if (text.isNotBlank()) appendLine(escapeMarkdown(text)).appendLine()
            val path = b.crop
            if (path != null) appendLine("![板书裁片 " + (i + 1) + "]($path)")
            else appendLine("此块没有可用的原图坐标。")
            appendLine()
        }
    }
    ZipOutputStream(destination.buffered()).use { zip ->
        fun entry(path: String, write: (OutputStream) -> Unit) {
            zip.putNextEntry(ZipEntry(path))
            write(zip)
            zip.closeEntry()
        }
        entry("notes.md") { it.write(markdown.toByteArray()) }
        entry("result.json") { it.write(archiveJson.encodeToString(exported).toByteArray()) }
        zip.setLevel(0)
        if (original != null) entry(original, requireNotNull(writeOriginal))
        exported.blocks.forEachIndexed { i, b ->
            b.crop?.let { path -> entry(path) { writeCrop(requireNotNull(rects[i]), it) } }
        }
    }
}
