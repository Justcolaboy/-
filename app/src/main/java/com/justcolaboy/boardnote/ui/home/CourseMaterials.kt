package com.justcolaboy.boardnote.ui.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.launch

@Composable
internal fun CourseMaterials(repo: NoteRepository, course: Long, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var items by remember(course) { mutableStateOf(emptyList<LessonMaterial>()) }
    var revision by remember(course) { mutableIntStateOf(0) }
    var error by remember(course) { mutableStateOf<String?>(null) }
    var viewing by remember(course) { mutableStateOf<LessonMaterial?>(null) }
    var deleting by remember(course) { mutableStateOf<LessonMaterial?>(null) }
    var moving by remember(course) { mutableStateOf<LessonMaterial?>(null) }
    var chapters by remember(course) { mutableStateOf(emptyList<LibraryChapter>()) }
    var busy by remember(course) { mutableStateOf(false) }
    var loaded by remember(course) { mutableStateOf(false) }
    LaunchedEffect(course, revision) {
        try {
            items = repo.courseMaterialSpace(course).let { repo.materials(it) }
            chapters = repo.chapters(course)
            loaded = true
            error = null
            repo.retryMaterialCleanup()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { error = "资料加载失败，请重试。" }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) scope.launch {
            busy = true
            try {
                val name = repo.materialDisplayName(uri)
                val kind = name.substringAfterLast('.', "").lowercase()
                require(kind in setOf("pdf", "pptx"))
                repo.importMaterial(repo.courseMaterialSpace(course), uri, name, kind)
                error = null
                revision++
                onChanged()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = "导入失败，请检查格式、密码保护或大小（上限 100 MB）。" }
            finally { busy = false }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Text("课程资料", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Button(enabled = !busy, onClick = {
            picker.launch(arrayOf("application/pdf", "application/vnd.openxmlformats-officedocument.presentationml.presentation"))
        }) { Text("导入资料") }
    }
    error?.let {
        Text(it, color = MaterialTheme.colorScheme.error)
        TextButton(onClick = { error = null; revision++ }) { Text("重新加载") }
    }
    if (!loaded && error == null) CircularProgressIndicator()
    if (loaded && items.isEmpty()) {
        Text("尚无课程资料。导入 PDF 或 PPTX 后可在此离线查看。", Modifier.padding(16.dp))
    }
    LazyColumn(Modifier.fillMaxWidth()) {
    items(items, key = { it.id }) { item ->
        Row(Modifier.fillMaxWidth().clickable { viewing = item }.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(item.name)
                Text("${item.kind.uppercase()} · ${item.pages.size} ${if (item.kind == "pptx") "张" else "页"}" + if (item.limited) " · 部分文字已索引" else "",
                    style = MaterialTheme.typography.bodySmall)
            }
            var menu by remember(item.id) { mutableStateOf(false) }
            Box {
                TextButton(onClick = { menu = true }) { Text("更多") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("移动到章节") }, onClick = { menu = false; moving = item })
                    DropdownMenuItem(text = { Text("删除资料") }, onClick = { menu = false; deleting = item })
                }
            }
        }
        HorizontalDivider()
    }
    }
    viewing?.let { MaterialViewer(repo, it) { viewing = null } }
    moving?.let { item ->
        AlertDialog(onDismissRequest = { if (!busy) moving = null }, title = { Text("移动资料") },
            text = { Column {
                CatalogChoice("章节", item.chapterId, listOf(null to "未分章") + chapters.map { it.id to it.name },
                    !busy) { chapter ->
                    busy = true
                    scope.launch {
                        try {
                            repo.moveMaterialToChapter(item.id, course, chapter)
                            moving = null
                            revision++
                            onChanged()
                        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                        catch (_: Exception) { moving = null; error = "移动失败，请重试。" }
                        finally { busy = false }
                    }
                }
            } }, confirmButton = { TextButton(enabled = !busy, onClick = { moving = null }) { Text("取消") } })
    }
    deleting?.let { item ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("删除资料？") },
            text = { Text("永久删除「${item.name}」及其私有原件。") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                scope.launch {
                    busy = true
                    try { repo.deleteMaterial(item.id, item.kind); deleting = null; revision++; onChanged() }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e }
                    catch (_: Exception) { error = "删除失败，请重试。" }
                    finally { busy = false }
                }
            }) { Text("删除资料") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } })
    }
}
