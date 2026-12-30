package com.justcolaboy.boardnote.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

internal enum class NoteExportFormat(val extension: String) { TEXT("txt"), MARKDOWN("md"), ARCHIVE("zip") }

internal class NoteExportFailure(val incompleteFileMayRemain: Boolean, cause: Exception) : Exception(cause)

// Only the URI returned by CreateDocument is eligible. Other callers may supply existing files.
internal suspend fun saveCreatedNoteDocument(
    context: Context, repository: NoteRepository, noteId: String, note: TextNote,
    destination: Uri, format: NoteExportFormat, includeOriginal: Boolean
) {
    var completed = false
    try {
        withContext(Dispatchers.IO) {
            if (format == NoteExportFormat.ARCHIVE) {
                exportArchive(context, repository, noteId, note, destination, includeOriginal)
            } else {
                requireNotNull(context.contentResolver.openOutputStream(destination, "wt")).bufferedWriter(Charsets.UTF_8).use {
                    it.write(note.toFileText(format == NoteExportFormat.MARKDOWN))
                }
            }
            completed = true
        }
    } catch (error: Exception) {
        if (completed) throw error
        val removed = withContext(NonCancellable + Dispatchers.IO) {
            runCatching {
                DocumentsContract.isDocumentUri(context, destination) &&
                    DocumentsContract.deleteDocument(context.contentResolver, destination)
            }.getOrDefault(false)
        }
        if (error is CancellationException) throw error
        throw NoteExportFailure(!removed, error)
    }
}

internal suspend fun exportArchive(
    context: Context, repository: NoteRepository, noteId: String, note: TextNote,
    destination: Uri, includeOriginal: Boolean
) = withContext(Dispatchers.IO) {
    val record = requireNotNull(repository.get(noteId))
    val result = requireNotNull(repository.result(record))
    val source = File(context.filesDir, record.imagePath)
    val resolver = context.contentResolver
    val task = currentCoroutineContext()
    val extension = if (includeOriginal) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(source.path, options)
        MimeTypeMap.getSingleton().getExtensionFromMimeType(options.outMimeType) ?: "img"
    } else null
    val original: ((OutputStream) -> Unit)? = if (!includeOriginal) null else { out ->
        source.inputStream().use { it.copyTo(out) }
    }
    val loaded = requireNotNull(ImageLoader.load(context, repository.imageUri(record), 2048))
    val image = loaded.bitmap
    try {
        validateResultBinding(record, result, loaded.originalWidth, loaded.originalHeight)
        task.ensureActive()
        requireNotNull(resolver.openOutputStream(destination, "wt")).use { out ->
            writeNoteArchive(out, result, note, image.width, image.height, extension, original) { rect, stream ->
                task.ensureActive()
                val crop = Bitmap.createBitmap(image, rect.left, rect.top, rect.width, rect.height)
                try {
                    check(crop.compress(Bitmap.CompressFormat.JPEG, 93, stream))
                } finally {
                    if (crop !== image) crop.recycle()
                }
            }
        }
    } finally {
        image.recycle()
    }
}
