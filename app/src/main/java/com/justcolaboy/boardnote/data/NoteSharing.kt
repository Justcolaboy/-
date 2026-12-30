package com.justcolaboy.boardnote.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun shareBody(note: TextNote, originalView: Boolean = false): String {
    val bodyOnly = TextNote(body = note.body, manualOrder = note.manualOrder)
    if (!originalView) return bodyOnly.toFileText(markdown = false)
    return buildString {
        appendLine("板书笔记").appendLine().appendLine("正文").appendLine()
        note.body.forEach { block ->
            if (block.needsReview && !block.repaired) append("【待核对】")
            appendLine(block.text).appendLine()
        }
    }
}

internal fun hasShareableAi(organized: TextNote?): Boolean = organized != null &&
    (!organized.summary?.text.isNullOrBlank() || organized.keyPoints.any { it.text.isNotBlank() })

internal fun shareText(note: TextNote, originalView: Boolean, organized: TextNote?, includeAi: Boolean): String =
    buildString {
        append(shareBody(note, originalView))
        if (includeAi && hasShareableAi(organized)) {
            requireNotNull(organized)
            organized.summary?.takeIf { it.text.isNotBlank() }?.let {
                appendLine().appendLine("摘要（AI 整理）")
                if (it.needsReview) append("【待核对】")
                appendLine(it.text)
            }
            val points = organized.keyPoints.filter { it.text.isNotBlank() }
            if (points.isNotEmpty()) {
                appendLine().appendLine("知识点（AI 整理）")
                points.forEach {
                    append("• ")
                    if (it.needsReview) append("【待核对】")
                    appendLine(it.text)
                }
            }
        }
    }

internal fun originalExtension(original: File): String {
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(original.path, options)
    require(options.outWidth > 0 && options.outHeight > 0) { "原图无法读取" }
    return when (options.outMimeType) {
        "image/jpeg" -> "jpg"
        "image/png" -> "png"
        "image/webp" -> "webp"
        "image/gif" -> "gif"
        "image/heic", "image/heif" -> "heic"
        "image/bmp", "image/x-ms-bmp" -> "bmp"
        else -> error("不支持的原图格式")
    }
}

internal fun writeShareZip(destination: File, body: String, original: File) {
    val extension = originalExtension(original)
    ZipOutputStream(destination.outputStream().buffered()).use { zip ->
        zip.putNextEntry(ZipEntry("note.txt"))
        zip.write(body.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
        zip.putNextEntry(ZipEntry("original.$extension"))
        original.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }
}

/** Each share gets its own immutable file, retained for receivers that open it later. */
internal suspend fun prepareNoteShare(
    context: Context, repository: NoteRepository, id: String, includeOriginal: Boolean, snapshot: TextNote? = null,
    originalView: Boolean = false, includeAi: Boolean = false, organizedSnapshot: TextNote? = null
): Intent = withContext(Dispatchers.IO) {
    val record = requireNotNull(repository.get(id)) { "笔记已不存在" }
    require(record.trashedAt == null) { "笔记已移入回收站" }
    val reading = if (snapshot == null || (includeAi && organizedSnapshot == null)) readNote(context, repository, id) else null
    val note = snapshot ?: requireNotNull(reading).let { it.organized ?: it.original }
    require(note.body.isNotEmpty()) { "笔记暂无正文" }
    val body = shareText(note, originalView, organizedSnapshot ?: reading?.organized, includeAi)
    val root = File(context.cacheDir, "note-shares").apply { check(mkdirs() || isDirectory) }
    val cutoff = System.currentTimeMillis() - 48L * 60 * 60 * 1000
    root.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
    val directory = File(root, UUID.randomUUID().toString()).apply { check(mkdir()) }
    val title = (record.title ?: note.body.firstOrNull()?.text?.lineSequence()?.firstOrNull())
        .orEmpty().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
        .trim(' ', '.').take(60).ifBlank { "板书笔记" }
    val file = File(directory, title + if (includeOriginal) ".zip" else ".txt")
    try {
        if (includeOriginal) {
            val original = File(context.filesDir, record.imagePath)
            require(original.isFile && original.canRead()) { "原图不存在或无法读取" }
            writeShareZip(file, body, original)
        } else file.writeText(body, Charsets.UTF_8)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        val mime = if (includeOriginal) "application/zip" else "text/plain"
        Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "笔记", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } catch (e: Exception) {
        directory.deleteRecursively()
        throw e
    }
}
