package com.justcolaboy.boardnote.data

import com.justcolaboy.boardnote.data.model.ResultDocument
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class CourseArchive(val version: Int = 1, val title: String,
    val chapters: List<ArchiveChapter>, val notes: List<ArchiveNote>, val materials: List<ArchiveMaterial>,
    val frameworks: List<ArchiveFramework>)

@Serializable internal data class ArchiveChapter(val id: Long, val title: String)
@Serializable internal data class ArchiveNote(val id: String, val title: String, val chapter: Long?, val starred: Boolean,
    val document: ResultDocument, val manualOrder: Boolean, val ai: CloudNoteResult?, val marks: List<ReadingMark>, val image: Boolean)
@Serializable internal data class ArchiveMaterial(val id: String, val title: String, val chapter: Long?, val kind: String,
    val pages: List<ArchiveMaterialPage>, val limited: Boolean)
@Serializable internal data class ArchiveMaterialPage(val number: Int, val text: String)
@Serializable internal data class ArchiveFramework(val chapter: Long?, val value: SavedFramework)

internal const val ARCHIVE_FILE_LIMIT = 100L * 1024 * 1024
internal const val ARCHIVE_TOTAL_LIMIT = 350L * 1024 * 1024
private const val MANIFEST_LIMIT = 20 * 1024 * 1024
private val key = Regex("[A-Za-z0-9_-]{1,80}")

internal fun CourseArchive.validate() {
    require(version == 1 && title.length in 1..80)
    require(chapters.size <= 100 && notes.size <= 500 && materials.size <= 100 && frameworks.size <= 101)
    val chapterIds = chapters.map { it.id }.toSet()
    require(chapterIds.size == chapters.size && chapters.all { it.id > 0 && it.title.length in 1..80 })
    require(chapters.map { it.title.lowercase() }.distinct().size == chapters.size)
    require(notes.map { it.id }.distinct().size == notes.size && materials.map { it.id }.distinct().size == materials.size)
    require(frameworks.map { it.chapter }.distinct().size == frameworks.size)
    notes.forEach { n ->
        require(key.matches(n.id) && n.title.length in 1..80 && (n.chapter == null || n.chapter in chapterIds))
        require(n.document.schemaVersion == "0.1" && n.document.image.width in 1..50000 && n.document.image.height in 1..50000)
        require(n.document.blocks.size <= 2000 && n.document.blocks.map { it.id }.distinct().size == n.document.blocks.size)
        require(n.marks.size <= 1000 && n.marks.map { it.id }.distinct().size == n.marks.size)
    }
    materials.forEach { m ->
        require(key.matches(m.id) && m.title.length in 1..80 && m.kind in setOf("pdf", "pptx"))
        require(m.chapter == null || m.chapter in chapterIds)
        require(m.pages.size <= 2000 && m.pages.all { it.number in 1..2000 } &&
            m.pages.map { it.number }.distinct().size == m.pages.size)
    }
    frameworks.forEach { f ->
        require(f.chapter == null || f.chapter in chapterIds)
        require(f.value.nodes.size <= 20 && f.value.nodes.withIndex().all {
            it.value.id == it.index + 1 && it.value.parent in 0 until it.value.id
        })
    }
}

internal fun CourseArchive.attachments(): Set<String> =
    notes.filter { it.image }.map { "images/${it.id}" }.toSet() + materials.map { "materials/${it.id}.${it.kind}" }

internal fun readCourseZip(input: InputStream, openAttachment: (String) -> OutputStream): CourseArchive {
    var total = 0L
    val seen = mutableSetOf<String>()
    var manifest: CourseArchive? = null
    ZipInputStream(input.buffered()).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            val name = entry.name
            require(!entry.isDirectory && seen.add(name) && seen.size <= 1105)
            fun transfer(output: OutputStream, limit: Long) {
                val buffer = ByteArray(8192)
                var size = 0L
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    size += count
                    total += count
                    require(size <= limit && total <= ARCHIVE_TOTAL_LIMIT)
                    output.write(buffer, 0, count)
                }
            }
            when {
                name == "manifest.json" && seen.size == 1 -> {
                    val buffer = ByteArrayOutputStream()
                    transfer(buffer, MANIFEST_LIMIT.toLong())
                    manifest = Json.decodeFromString<CourseArchive>(buffer.toString("UTF-8")).also(CourseArchive::validate)
                }
                name == "README.md" && manifest != null -> transfer(object : OutputStream() {
                    override fun write(b: Int) = Unit
                    override fun write(b: ByteArray, off: Int, len: Int) = Unit
                }, MANIFEST_LIMIT.toLong())
                name in requireNotNull(manifest).attachments() ->
                    openAttachment(name).use { transfer(it, ARCHIVE_FILE_LIMIT) }
                else -> error("归档包含未知路径")
            }
            zip.closeEntry()
        }
    }
    val result = requireNotNull(manifest)
    require(seen.containsAll(result.attachments()))
    return result
}

internal fun writeCourseZip(output: OutputStream, archive: CourseArchive, markdown: String, attachment: (String) -> InputStream) {
    archive.validate()
    val manifest = Json.encodeToString(CourseArchive.serializer(), archive).encodeToByteArray()
    require(manifest.size <= MANIFEST_LIMIT)
    val readme = markdown.encodeToByteArray()
    require(readme.size <= MANIFEST_LIMIT)
    var total = manifest.size.toLong() + readme.size
    ZipOutputStream(output.buffered()).use { zip ->
        fun entry(name: String, body: () -> Unit) {
            zip.putNextEntry(ZipEntry(name)); body(); zip.closeEntry()
        }
        entry("manifest.json") { zip.write(manifest) }
        entry("README.md") { zip.write(readme) }
        for (name in archive.attachments()) entry(name) {
            attachment(name).use { input ->
                var size = 0L
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    size += n; total += n
                    require(size <= ARCHIVE_FILE_LIMIT && total <= ARCHIVE_TOTAL_LIMIT)
                    zip.write(buffer, 0, n)
                }
            }
        }
    }
}

internal fun remapFramework(value: SavedFramework, ids: Map<String, String>): SavedFramework {
    fun remap(source: FrameworkSource) = ids[source.owner]?.let { source.copy(owner = it) }
    return value.copy(fingerprint = "", selected = value.selected.mapNotNull(::remap), nodes = value.nodes.map { node ->
        node.copy(citations = node.citations.mapNotNull { citation -> remap(citation.source)?.let { citation.copy(source = it) } })
    })
}

internal fun validateArchiveDirectory(names: List<String>, archive: CourseArchive) {
    require(names.distinct().size == names.size && names.toSet() == archive.attachments() + "manifest.json" + "README.md")
}

internal fun scopedFramework(value: SavedFramework, owners: Set<String>): SavedFramework {
    val newIds = mutableMapOf(0 to 0)
    val kept = mutableListOf<SavedFrameworkNode>()
    for (node in value.nodes) {
        val parent = newIds[node.parent] ?: continue
        if (node.citations.isEmpty() || node.citations.any { it.source.owner !in owners }) continue
        val id = kept.size + 1
        newIds[node.id] = id
        kept += node.copy(id = id, parent = parent)
    }
    return value.copy(fingerprint = "", selected = value.selected.filter { it.owner in owners }, nodes = kept)
}
