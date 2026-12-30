package com.justcolaboy.boardnote.data

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class BuiltArchive(val manifest: CourseArchive, val markdown: String, val files: Map<String, File>)

internal suspend fun buildCourseArchive(context: Context, repo: NoteRepository, course: Long?, folder: Long?,
    images: Boolean, attachments: Boolean): BuiltArchive = withContext(Dispatchers.IO) {
    val title = if (folder != null) repo.favoriteFolders().single { it.id == folder }.name
        else repo.courses().single { it.id == course }.name
    val sourceNotes = repo.list().filter { it.status == "complete" }
    val memberships = if (folder != null) repo.folderMemberships() else emptyMap()
    val selected = if (folder != null) sourceNotes.filter { folder in memberships[it.id].orEmpty() }
        else sourceNotes.filter { it.courseId == course }
    val noteIds = selected.map { it.id }.toSet()
    val chapters = if (folder == null) repo.chapters(course) else emptyList()
    val files = linkedMapOf<String, File>()
    val markdown = StringBuilder("# $title\n\n")
    val notes = mutableListOf<ArchiveNote>()
    val sections = chapters.map { it.id as Long? to it.name } + (null to if (folder == null) "未分章" else "收藏笔记")
    for ((chapter, label) in sections) {
        markdown.appendLine("## $label")
        for (record in selected.filter { folder != null || it.chapterId == chapter }) {
            val doc = requireNotNull(repo.result(record))
            val raw = textNoteFor(doc)
            val exported = archivedAi(context, repo, record, raw)
            // Neighbor text is an input snapshot and never belongs in an export.
            val ai = exported?.let { result ->
                val outline = result.outline
                fun local(claim: CloudClaim) = claim.evidence.all { evidence ->
                    val source = raw.body.getOrNull(evidence.ref - 1)?.text
                    evidence.quote?.let { quote -> quote.isNotBlank() && source?.contains(quote) == true } == true
                }
                result.copy(course = emptyList(), supplements = emptyList(), outline = outline.copy(
                    points = outline.points.filter(::local), searchTopic = null
                )).takeIf { local(outline.summary) && it.outline.points.isNotEmpty() }
            }
            val reading = ai?.let { runCatching { applyCloudResult(raw, it) }.getOrNull() } ?: raw
            val name = record.displayTitle(doc).filterNot(Char::isISOControl).take(80).ifBlank { "板书笔记" }
            val image = File(requireNotNull(repo.imageUri(record).path))
            val withImage = images && image.isFile
            if (withImage) files["images/${record.id}"] = image
            val marks = repo.readingMarks(record.id)
            notes += ArchiveNote(record.id, name, chapter, record.favorite,
                doc.copy(image = doc.image.copy(path = ""), blocks = doc.blocks.map { it.copy(crop = null) }),
                doc.manualOrder, ai?.takeIf { reading.summary != null }, marks, withImage)
            markdown.appendLine("### $name").appendLine(reading.toFileText(markdown = true))
            for (mark in marks) markdown.appendLine("- 正文标注 · ${mark.anchor.quote} ${mark.comment}")
            markdown.appendLine()
        }
    }
    val materials = if (course == null || !attachments) emptyList() else repo.courseMaterials(course).map { item ->
        files["materials/${item.id}.${item.kind}"] = repo.materialFile(item.id, item.kind)
        ArchiveMaterial(item.id, item.name, item.chapterId, item.kind,
            item.pages.map { ArchiveMaterialPage(it.number, it.text) }, item.limited)
    }
    val allowed = noteIds + materials.map { it.id }
    val frameworks = if (course == null) emptyList() else (listOf(null) + chapters.map { it.id }).mapNotNull { chapter ->
        repo.framework(course, chapter)?.let {
            ArchiveFramework(chapter, scopedFramework(it, allowed)).takeIf { entry -> entry.value.nodes.isNotEmpty() }
        }
    }
    for (framework in frameworks) {
        markdown.appendLine("## 知识框架")
        val depth = mutableMapOf(0 to -1)
        for (node in framework.value.nodes) {
            val level = (depth[node.parent] ?: -1) + 1
            depth[node.id] = level
            markdown.appendLine("  ".repeat(level) + "- " + (node.customTitle ?: node.title) + "　" + (node.customText ?: node.text))
        }
    }
    if (materials.isNotEmpty()) {
        markdown.appendLine("## 附件")
        materials.forEach { markdown.appendLine("- ${it.title}") }
    }
    BuiltArchive(CourseArchive(title = title, chapters = chapters.map { ArchiveChapter(it.id, it.name) },
        notes = notes, materials = materials, frameworks = frameworks), markdown.toString(), files)
}

internal suspend fun importCourseZip(context: Context, repo: NoteRepository, uri: Uri): Long = withContext(Dispatchers.IO) {
    val scratch = File(context.cacheDir, "course-import-${UUID.randomUUID()}")
    check(scratch.mkdir())
    val files = linkedMapOf<String, File>()
    try {
        val container = File(scratch, "container")
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            container.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var size = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= ARCHIVE_TOTAL_LIMIT + 5 * 1024 * 1024)
                    output.write(buffer, 0, count)
                }
            }
        }
        val directoryEntries = java.util.zip.ZipFile(container).use { zip ->
            require(zip.size() in 1..1105)
            zip.entries().toList().map { it.name }
        }
        val archive = container.inputStream().use { input ->
            readCourseZip(input) { name ->
                File(scratch, files.size.toString()).also { files[name] = it }.outputStream()
            }
        }
        validateArchiveDirectory(directoryEntries, archive)
        for (note in archive.notes.filter { it.image }) {
            val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val file = files.getValue("images/${note.id}")
            android.graphics.BitmapFactory.decodeFile(file.path, options)
            require(options.outWidth > 0 && options.outHeight > 0 &&
                options.outWidth.toLong() * options.outHeight <= 80_000_000)
            val orientation = androidx.exifinterface.media.ExifInterface(file.path)
                .getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION, 1)
            val rotated = orientation in 5..8
            require((if (rotated) options.outHeight else options.outWidth) == note.document.image.width &&
                (if (rotated) options.outWidth else options.outHeight) == note.document.image.height)
        }
        for (material in archive.materials) {
            val file = files.getValue("materials/${material.id}.${material.kind}")
            if (material.kind == "pdf") {
                android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                    android.graphics.pdf.PdfRenderer(fd).use { renderer ->
                        require(renderer.pageCount in 1..2000 && material.pages.all { it.number <= renderer.pageCount })
                    }
                }
            } else {
                java.util.zip.ZipFile(file).use { zip -> require(zip.getEntry("ppt/presentation.xml") != null && zip.size() <= 10000) }
                extractMaterial(file, "pptx")
            }
        }
        repo.importCourse(archive, files)
    } finally {
        files.values.forEach { it.delete() }
        File(scratch, "container").delete()
        scratch.delete()
    }
}

internal fun writeReadingPdf(output: OutputStream, content: String) {
    val pdf = PdfDocument()
    var active: PdfDocument.Page? = null
    try {
        layoutReadingPages(content) { number ->
            active?.let(pdf::finishPage)
            active = null
            pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, number).create()).also { active = it }.canvas
        }
        pdf.finishPage(requireNotNull(active))
        active = null
        pdf.writeTo(output)
    } finally {
        try { active?.let(pdf::finishPage) } finally { pdf.close() }
    }
}

internal fun layoutReadingPages(content: String, nextPage: (Int) -> Canvas): Int {
    require(content.length <= 1_000_000)
    val paint = TextPaint().apply { color = Color.BLACK; textSize = 12f; isAntiAlias = true }
    var number = 1
    var canvas = nextPage(number)
    var y = 40f
    for (line in content.lineSequence()) {
        for (part in line.chunked(500).ifEmpty { listOf(" ") }) {
            val layout = StaticLayout.Builder.obtain(part, 0, part.length, paint, 515)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
            if (y + layout.height > 802) {
                require(++number <= 1000)
                canvas = nextPage(number)
                y = 40f
            }
            canvas.save()
            try { canvas.translate(40f, y); layout.draw(canvas) } finally { canvas.restore() }
            y += layout.height + 3
        }
    }
    return number
}
