package com.justcolaboy.boardnote.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import com.justcolaboy.boardnote.data.*

@Composable
internal fun MaterialViewer(repo: NoteRepository, material: LessonMaterial, initialPage: Int = 1, close: () -> Unit) {
    val context = LocalContext.current
    var index by remember(material.id, initialPage) { mutableIntStateOf((initialPage - 1).coerceIn(0, (material.pages.size - 1).coerceAtLeast(0))) }
    var bitmap by remember(material.id, index) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(material.id, index) { mutableStateOf(false) }
    var externalError by remember(material.id) { mutableStateOf(false) }
    var pageInput by remember(material.id, index) { mutableStateOf((index + 1).toString()) }
    LaunchedEffect(material.id, index) {
        if (material.kind == "pdf") {
            try {
                bitmap = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    android.graphics.pdf.PdfRenderer(android.os.ParcelFileDescriptor.open(repo.materialFile(material.id, material.kind),
                        android.os.ParcelFileDescriptor.MODE_READ_ONLY)).use { pdf ->
                        pdf.openPage(index).use { page ->
                            android.graphics.Bitmap.createBitmap(900, (900.0 * page.height / page.width).toInt().coerceIn(1, 2400),
                                android.graphics.Bitmap.Config.ARGB_8888).also {
                                it.eraseColor(android.graphics.Color.WHITE)
                                page.render(it, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("${material.name} · ${index + 1}/${material.pages.size}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (material.kind == "pdf") {
                bitmap?.let { Image(it.asImageBitmap(), "PDF 第 ${index + 1} 页", Modifier.fillMaxWidth()) }
                if (failed) Text("页面预览失败")
            }
            val text = material.pages.getOrNull(index)?.text.orEmpty()
            if (text.isNotBlank()) Text(text)
            else Text(if (material.limited) "仅索引了前段文字，此页仍可预览。"
                else if (material.kind == "pdf" && !pdfTextAvailable()) "当前系统不支持 PDF 文字提取，仍可翻页。"
                else "此页无可提取文字，可能为扫描页。")
            if (material.limited) Text("仅索引前段文字，剩余页面仍可预览。")
            Row {
                OutlinedButton(enabled = index > 0, onClick = { index-- }) { Text(if (material.kind == "pptx") "上一张" else "上一页") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(enabled = index + 1 < material.pages.size, onClick = { index++ }) { Text(if (material.kind == "pptx") "下一张" else "下一页") }
            }
            OutlinedTextField(pageInput, { pageInput = it.filter(Char::isDigit).take(4) },
                singleLine = true, label = { Text("页码 / 张号") })
            Button(enabled = (pageInput.toIntOrNull() ?: 0) in 1..material.pages.size, onClick = {
                index = (pageInput.toIntOrNull() ?: 1) - 1
            }) { Text("跳转") }
            material.pages.forEachIndexed { i, page ->
                if (material.pages.size <= 100) TextButton(onClick = { index = i }) { Text("第 ${page.number} ${if (material.kind == "pptx") "张" else "页"}") }
            }
            if (material.kind == "pptx") TextButton(onClick = {
                val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider",
                    repo.materialFile(material.id, material.kind))
                externalError = runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,
                    "application/vnd.openxmlformats-officedocument.presentationml.presentation")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.isFailure
            }) { Text("用外部应用打开原件") }
            if (externalError) Text("无法打开原件，请安装支持 PPTX 的查看器。")
        }
    }, confirmButton = { OutlinedButton(onClick = close) { Text("关闭预览") } })
}
