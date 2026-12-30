package com.justcolaboy.boardnote.ui.home

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.justcolaboy.boardnote.data.*
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CourseArchiveDialog(repo: NoteRepository, course: Long?, folder: Long?, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var images by remember { mutableStateOf(false) }
    var materials by remember { mutableStateOf(false) }
    var pdf by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var success by remember { mutableStateOf(false) }
    fun export(uri: android.net.Uri?, asPdf: Boolean) {
        if (uri == null || busy) return
        busy = true
        error = false
        scope.launch {
            try {
                val built = buildCourseArchive(context, repo, course, folder, !asPdf && images, !asPdf && materials)
                withContext(Dispatchers.IO) {
                    val stage = File.createTempFile("course-export", ".tmp", context.cacheDir)
                    try {
                        stage.outputStream().use { output ->
                            if (asPdf) writeReadingPdf(output, built.markdown)
                            else writeCourseZip(output, built.manifest, built.markdown) { name -> built.files.getValue(name).inputStream() }
                        }
                        try {
                            requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { output ->
                                stage.inputStream().use { it.copyTo(output) }
                            }
                        } catch (e: Exception) {
                            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
                            throw e
                        }
                    } finally { stage.delete() }
                }
                success = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    val zipSave = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { export(it, false) }
    val pdfSave = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { export(it, true) }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("整库导出") }, text = {
        Column {
            Text("导出已完成笔记及个人正文标注。分享前请检查批注内容。")
            CatalogCheck("导出阅读 PDF", pdf, !busy) { pdf = !pdf; success = false }
            if (!pdf) {
                CatalogCheck("附上原图", images, !busy) { images = !images }
                if (folder == null) CatalogCheck("附上课程课件", materials, !busy) { materials = !materials }
            } else Text("PDF 可阅读，重新导入请使用 ZIP。")
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error) Text("导出失败，请检查文件大小、附件和保存位置。", color = MaterialTheme.colorScheme.error)
            if (success) Text("文件已保存。")
        }
    }, confirmButton = {
        Button(enabled = !busy, onClick = { if (pdf) pdfSave.launch("课程阅读.pdf") else zipSave.launch("课程归档.zip") }) { Text("保存文件") }
    }, dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("关闭") } })
}
