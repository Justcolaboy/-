package com.justcolaboy.boardnote.data

import android.graphics.pdf.PdfRenderer
import android.graphics.pdf.PdfRendererPreV
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.ext.SdkExtensions
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

internal data class MaterialPage(val number: Int, val text: String)
internal data class LessonMaterial(val id: String, val lesson: Long, val name: String, val kind: String, val pages: List<MaterialPage>, val limited: Boolean = false, val chapterId: Long? = null)

internal fun limitIndex(pages: List<MaterialPage>): Pair<List<MaterialPage>, Boolean> {
    var remaining = 100_000
    var limited = false
    val result = pages.map { page ->
        val text = page.text.take(remaining.coerceAtLeast(0))
        if (text.length != page.text.length) limited = true
        remaining -= text.length
        page.copy(text = text)
    }
    return result to limited
}

internal fun slideOrder(ids: List<String>, targets: Map<String, String>): List<String> =
    ids.map { id ->
        val target = requireNotNull(targets[id])
        require(target.matches(Regex("slides/slide[0-9]+[.]xml")))
        target
    }

internal fun extractMaterial(file: File, kind: String): List<MaterialPage> = when (kind) {
    "pdf" -> pdfPages(file)
    "pptx" -> pptxPages(file)
    else -> error("仅支持 PDF 和 PPTX")
}

internal fun pdfTextAvailable(): Boolean = Build.VERSION.SDK_INT >= 35 ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.S) >= 13)

private fun pdfPages(file: File): List<MaterialPage> {
    if (pdfTextAvailable()) return pdfTextPages(file)
    return PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
        require(pdf.pageCount <= 2000)
        (1..pdf.pageCount).map { MaterialPage(it, "") }
    }
}

@android.annotation.SuppressLint("NewApi")
private fun pdfTextPages(file: File): List<MaterialPage> =
    PdfRendererPreV(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
        require(pdf.pageCount <= 2000)
        var remaining = 100_001
        (0 until pdf.pageCount).map { index ->
            val text = if (remaining <= 0) " " else pdf.openPage(index).use { page ->
                page.textContents.asSequence().map { it.text }.joinToString("\n").take(remaining)
            }
            remaining -= text.length
            MaterialPage(index + 1, text)
        }
    }

private fun pptxPages(file: File): List<MaterialPage> = ZipFile(file).use { zip ->
    require(zip.size() <= 20_000)
    fun xml(path: String): org.w3c.dom.Document {
        val entry = requireNotNull(zip.getEntry(path))
        require(entry.size in 0..8_000_000)
        val bytes = zip.getInputStream(entry).use { it.readBytesLimited(8_000_000) }
        val source = bytes.toString(Charsets.UTF_8)
        require(!source.contains('\u0000') && !source.contains("<!DOCTYPE", ignoreCase = true))
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return factory.newDocumentBuilder().parse(org.xml.sax.InputSource(java.io.StringReader(source)))
    }
    val rels = xml("ppt/_rels/presentation.xml.rels").getElementsByTagNameNS("*", "Relationship")
    val targets = (0 until rels.length).map { rels.item(it) as org.w3c.dom.Element }
        .filter { it.getAttribute("TargetMode") != "External" && it.getAttribute("Type").endsWith("/slide") }
        .associate { it.getAttribute("Id") to it.getAttribute("Target") }
    val slides = xml("ppt/presentation.xml").getElementsByTagNameNS("*", "sldId")
    require(slides.length <= 2000)
    val ids = (0 until slides.length).map { index ->
        val element = slides.item(index) as org.w3c.dom.Element
        val rid = element.attributes.let { attrs ->
            (0 until attrs.length).map { attrs.item(it) }.first {
                it.localName == "id" && it.namespaceURI?.endsWith("/relationships") == true
            }.nodeValue
        }
        rid
    }
    var remaining = 100_001
    slideOrder(ids, targets).mapIndexed { index, target ->
        if (remaining <= 0) return@mapIndexed MaterialPage(index + 1, " ")
        val slide = xml("ppt/$target")
        val paragraphs = slide.getElementsByTagNameNS("*", "p")
        val text = if (paragraphs.length == 0) {
            val texts = slide.getElementsByTagNameNS("*", "t")
            (0 until texts.length).joinToString("") { texts.item(it).textContent }
        } else (0 until paragraphs.length).joinToString("\n") { i ->
            val texts = (paragraphs.item(i) as org.w3c.dom.Element).getElementsByTagNameNS("*", "t")
            (0 until texts.length).joinToString("") { texts.item(it).textContent }
        }
        val clipped = text.take(remaining)
        remaining -= clipped.length
        MaterialPage(index + 1, clipped)
    }
}

private fun java.io.InputStream.readBytesLimited(limit: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(output.size() + count <= limit)
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
