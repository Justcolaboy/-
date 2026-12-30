package com.justcolaboy.boardnote.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ArchiveDialog(repo: NoteRepository, noteId: String, done: () -> Unit) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var courses by remember { mutableStateOf(emptyList<NoteCourse>()) }
    var chapters by remember { mutableStateOf(emptyList<LibraryChapter>()) }
    var folders by remember { mutableStateOf(emptyList<FavoriteFolder>()) }
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var course by remember { mutableStateOf<Long?>(null) }
    var chapter by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(noteId, attempt) {
        loading = true
        error = false
        try {
            val note = requireNotNull(repo.get(noteId))
            courses = repo.courses()
            chapters = repo.chapters()
            folders = repo.favoriteFolders()
            selected = repo.folderMemberships()[noteId].orEmpty()
            course = note.courseId
            chapter = note.chapterId
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
        finally { loading = false }
    }
    AlertDialog(
        onDismissRequest = { if (!busy) done() },
        title = { Text("归档笔记") },
        text = {
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                Text("识别结果已保存。可选择归属，也可以稍后在笔记库整理。")
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!loading) {
                    CatalogChoice("课程", course, listOf(null to "未分类") + courses.map { it.id to it.name }, !busy) {
                        course = it
                        chapter = null
                    }
                    if (course != null) CatalogChoice("章节", chapter,
                        listOf(null to "未分章") + chapters.filter { it.courseId == course }.map { it.id to it.name }, !busy) {
                        chapter = it
                    }
                    if (folders.isNotEmpty()) Text("收藏夹（可多选）", style = MaterialTheme.typography.titleSmall)
                    folders.forEach { folder ->
                        CatalogCheck(folder.name, folder.id in selected, !busy) {
                            selected = if (folder.id in selected) selected - folder.id else selected + folder.id
                        }
                    }
                }
                if (error) {
                    Text("归档未完成，请重试。", color = MaterialTheme.colorScheme.error)
                    TextButton(enabled = !busy, onClick = { attempt++ }) { Text("重新加载") }
                }
            }
        },
        confirmButton = {
            Button(enabled = !loading && !error && !busy, onClick = {
                if (!busy) {
                    busy = true
                    scope.launch {
                        try { repo.archiveNote(noteId, course, chapter, selected); done() }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { error = true }
                        finally { busy = false }
                    }
                }
            }) { Text("保存归档") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = done) { Text("跳过") } }
    )
}

@Composable
internal fun CatalogChoice(label: String, selected: Long?, options: List<Pair<Long?, String>>, enabled: Boolean,
    onChoice: (Long?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Box {
            OutlinedButton(enabled = enabled, onClick = { open = true }) {
                Text(options.firstOrNull { it.first == selected }?.second ?: "请选择")
            }
            DropdownMenu(open, { open = false }, modifier = Modifier.heightIn(max = 290.dp)) {
                options.forEach { (id, name) ->
                    DropdownMenuItem(text = { Text(name) }, onClick = { open = false; onChoice(id) })
                }
            }
        }
    }
}

@Composable
internal fun CatalogCheck(label: String, checked: Boolean, enabled: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = toggle).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, enabled = enabled, modifier = Modifier.padding(end = 12.dp))
        Text(label)
    }
}
