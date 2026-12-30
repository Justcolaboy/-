package com.justcolaboy.boardnote.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class FrameworkGroup(val id: FrameworkSource, val label: String, val blocks: List<FrameworkMaterial>)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FrameworkScreen(repo: NoteRepository, course: Long?, chapter: Long?, back: () -> Unit,
    chooseCourse: (Long) -> Unit, openNote: (String, String) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var courses by remember { mutableStateOf(emptyList<NoteCourse>()) }
    var groups by remember { mutableStateOf(emptyList<FrameworkGroup>()) }
    var documents by remember { mutableStateOf(emptyList<LessonMaterial>()) }
    var saved by remember { mutableStateOf<SavedFramework?>(null) }
    var selected by remember { mutableStateOf(emptySet<FrameworkSource>()) }
    var closed by rememberSaveable { mutableStateOf(arrayListOf<Int>()) }
    var busy by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editing by remember { mutableStateOf<SavedFrameworkNode?>(null) }
    var viewing by remember { mutableStateOf<Pair<LessonMaterial, Int>?>(null) }
    var invite by remember { mutableStateOf(false) }
    var confirmUpdate by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    suspend fun readSources(): List<FrameworkGroup> {
        val owner = requireNotNull(course)
        val notes = repo.list().filter { it.courseId == owner && it.status == "complete" &&
            (chapter == null || it.chapterId == chapter) }
        val materials = repo.courseMaterials(owner).filter { chapter == null || it.chapterId == chapter }
        documents = materials
        return notes.mapNotNull { note ->
            val document = repo.result(note) ?: return@mapNotNull null
            val label = note.displayTitle(document)
            val blocks = textNoteFor(document).body.map {
                FrameworkMaterial(FrameworkSource(note.id, it.source.id), label, it.text)
            }.filter { it.text.isNotBlank() }
            if (blocks.isEmpty()) null else FrameworkGroup(FrameworkSource(note.id, ""), label, blocks)
        } + materials.flatMap { material ->
            material.pages.filter { it.text.isNotBlank() }.map { page ->
                val source = FrameworkSource(material.id, "", page.number)
                val label = "${material.name} · ${page.number} ${if (material.kind == "pptx") "张" else "页"}"
                FrameworkGroup(source, label, listOf(FrameworkMaterial(source, label, page.text)))
            }
        }
    }
    LaunchedEffect(course, chapter, reload) {
        loading = true
        try {
            courses = repo.courses()
            if (course != null) {
                groups = readSources()
                saved = repo.framework(course, chapter)
                val old = saved?.selected.orEmpty()
                selected = groups.filter { group -> group.id in old || group.blocks.any { it.source in old } }.map { it.id }.toSet()
            }
            failure = null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = "加载失败，请重试。" }
        finally { loading = false }
    }
    val current = remember(groups, selected) { frameworkInput(groups.filter { it.id in selected }.flatMap { it.blocks }) }
    val truncated = current.sumOf { it.text.length } <
        groups.filter { it.id in selected }.sumOf { group -> group.blocks.sumOf { it.text.trim().length } }
    val changed = remember(current, saved) { saved?.let { it.fingerprint != frameworkFingerprint(current) } == true }
    fun persist(updated: SavedFramework) {
        if (busy || course == null) return
        busy = true
        scope.launch {
            try { repo.saveFramework(course, chapter, updated); saved = updated; editing = null; failure = null }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failure = "保存失败，请重试。" }
            finally { busy = false }
        }
    }
    fun generate(inviteCode: String? = null) {
        if (busy || current.isEmpty() || course == null) return
        busy = true
        failure = null
        scope.launch {
            try {
                val latest = readSources()
                val input = frameworkInput(latest.filter { it.id in selected }.flatMap { it.blocks })
                groups = latest
                if (input.isEmpty()) throw AiError("所选材料已变化，请重新选择。")
                val request = CloudRequest("framework", input.mapIndexed { index, block -> CloudBlock(index + 1, block.text) },
                    options = mapOf("scope" to if (chapter == null) "course" else "chapter"))
                val result = requestFramework(context, request, inviteCode)
                val updated = buildFramework(result, input, saved).copy(selected = selected.toList())
                val after = readSources()
                groups = after
                require(frameworkFingerprint(frameworkInput(after.filter { it.id in selected }.flatMap { it.blocks })) == updated.fingerprint)
                repo.saveFramework(course, chapter, updated)
                saved = updated
                closed = arrayListOf()
            } catch (e: CancellationException) { throw e }
            catch (e: AiError) {
                failure = e.hint
                invite = e.recovery == AiRecovery.Invite || e.recovery == AiRecovery.Reauthenticate
            } catch (_: Exception) { failure = "无法核对生成结果或材料已变化，请重试。" }
            finally { busy = false }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(if (chapter == null) "课程知识框架" else "章节知识框架") },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (loading || busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            failure?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
            if (course == null) {
                if (!loading && courses.isEmpty()) item { Text("请先在笔记库创建课程。") }
                items(courses, key = { it.id }) { item -> OutlinedButton(onClick = { chooseCourse(item.id) }) { Text(item.name) } }
            } else {
                item {
                    Text("选择要发送给 AI 的笔记或课件页", style = MaterialTheme.typography.titleMedium)
                    Text("只发送所选材料的文字，超过 300 块或 24,000 字时使用前段。")
                    if (changed) Text("选择或材料已变化，可重新生成。", color = MaterialTheme.colorScheme.tertiary)
                    if (truncated) Text("所选材料超出输入限制，本次只使用前段。", color = MaterialTheme.colorScheme.tertiary)
                    if (!loading && groups.isEmpty()) Text("当前范围暂无可提取文字的材料。")
                    Row {
                        Button(enabled = !busy && !loading && current.isNotEmpty(), onClick = {
                            if (saved?.nodes?.any { it.mastered || it.customTitle != null || it.customText != null } == true) {
                                confirmUpdate = true
                            } else generate()
                        }) {
                            Text(if (saved == null) "生成框架" else "更新框架")
                        }
                        TextButton(enabled = !busy && !loading, onClick = { reload++ }) { Text("重新加载材料") }
                    }
                }
                val tree = saved?.nodes.orEmpty()
                val depth = mutableMapOf(0 to -1)
                val hidden = mutableSetOf<Int>()
                for (node in tree) {
                    depth[node.id] = depth.getValue(node.parent) + 1
                    if (node.parent in hidden || node.parent in closed) {
                        hidden += node.id
                        continue
                    }
                    item("node-${node.id}") {
                        val children = tree.any { it.parent == node.id }
                        OutlinedCard(Modifier.fillMaxWidth().padding(start = (depth.getValue(node.id).coerceAtMost(6) * 10).dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (children) TextButton(onClick = { closed = ArrayList(if (node.id in closed) closed - node.id else closed + node.id) }) {
                                        Text(if (node.id in closed) "展开" else "折叠")
                                    }
                                    Text(node.customTitle ?: node.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                    TextButton(enabled = !busy, onClick = { editing = node }) { Text("编辑") }
                                }
                                Text(node.customText ?: node.text)
                                FilterChip(node.mastered, {
                                    saved?.let { persist(it.copy(nodes = tree.map { item ->
                                        if (item.id == node.id) item.copy(mastered = !item.mastered) else item
                                    })) }
                                }, { Text(if (node.mastered) "已掌握" else "标为掌握") }, enabled = !busy)
                                node.citations.forEach { citation ->
                                    val matching = groups.flatMap { it.blocks }.firstOrNull {
                                        it.source == citation.source && citation.quote in it.text
                                    }
                                    Text(citation.quote, style = MaterialTheme.typography.bodySmall)
                                    TextButton(enabled = matching != null, onClick = {
                                        val source = citation.source
                                        if (source.page == 0) openNote(source.owner, source.block)
                                        else documents.firstOrNull { it.id == source.owner }?.let { viewing = it to source.page }
                                    }) { Text(matching?.label ?: "来源已变化") }
                                }
                            }
                        }
                    }
                }
                items(groups, key = { "${it.id.owner}:${it.id.page}" }) { group ->
                    CatalogCheck(group.label, group.id in selected, !busy) {
                        selected = if (group.id in selected) selected - group.id else selected + group.id
                    }
                }
            }
        }
    }
    viewing?.let { (material, page) -> MaterialViewer(repo, material, page) { viewing = null } }
    if (confirmUpdate) AlertDialog(onDismissRequest = { confirmUpdate = false }, title = { Text("重新生成知识框架？") },
        text = { Text("只有标题和原文证据能唯一匹配的节点会保留你的编辑及掌握状态。其余节点的个人改动会随更新移除。") },
        confirmButton = { Button(onClick = { confirmUpdate = false; generate() }) { Text("继续生成") } },
        dismissButton = { TextButton(onClick = { confirmUpdate = false }) { Text("取消") } })
    editing?.let { node ->
        var title by remember(node) { mutableStateOf(node.customTitle ?: node.title) }
        var text by remember(node) { mutableStateOf(node.customText ?: node.text) }
        AlertDialog(onDismissRequest = { if (!busy) editing = null }, title = { Text("编辑知识点") },
            text = { Column {
                OutlinedTextField(title, { title = it.take(60) }, label = { Text("标题") })
                OutlinedTextField(text, { text = it.take(400) }, label = { Text("说明") })
            } }, confirmButton = {
                Button(enabled = !busy && title.isNotBlank() && text.isNotBlank(), onClick = {
                    saved?.let { tree -> persist(tree.copy(nodes = tree.nodes.map {
                        if (it.id == node.id) it.copy(customTitle = title.trim().takeUnless { value -> value == it.title },
                            customText = text.trim().takeUnless { value -> value == it.text }) else it
                    })) }
                }) { Text("保存") }
            }, dismissButton = { TextButton(enabled = !busy, onClick = { editing = null }) { Text("取消") } })
    }
    if (invite) AlertDialog(onDismissRequest = { invite = false; code = "" }, title = { Text("团队邀请码") },
        text = { OutlinedTextField(code, { code = it.take(160) }, label = { Text("邀请码") }) },
        confirmButton = { Button(enabled = code.isNotBlank(), onClick = {
            val value = code.trim(); code = ""; invite = false; generate(value)
        }) { Text("提交") } }, dismissButton = { TextButton(onClick = { code = ""; invite = false }) { Text("取消") } })
}
