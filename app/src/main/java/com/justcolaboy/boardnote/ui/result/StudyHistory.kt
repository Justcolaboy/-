package com.justcolaboy.boardnote.ui.result

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyHistory(repo: NoteRepository, back: () -> Unit, open: (String, String) -> Unit,
    retryTopic: (String, String) -> Unit) {
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    var attempts by remember { mutableStateOf<List<StudyAttempt>?>(null) }
    var onlyWrong by remember { mutableStateOf(true) }
    var details by remember { mutableStateOf<StudyAttempt?>(null) }
    var deleting by remember { mutableStateOf<StudyAttempt?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(revision) {
        try { attempts = repo.studyAttempts(); error = null }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "无法读取作答历史。" }
    }
    suspend fun surviving(citation: StudyCitation): Boolean {
        val note = repo.get(citation.anchor.noteId) ?: return false
        if (note.status != "complete" || note.trashedAt != null) return false
        val document = repo.result(note) ?: return false
        return textNoteFor(document).body.any { it.source.id == citation.anchor.blockId && citation.quote in it.text }
    }
    fun verify(citations: List<StudyCitation>, action: (StudyCitation) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val valid = citations.firstOrNull { surviving(it) }
                if (valid != null) action(valid) else error = "原笔记已删除或原文已变化，旧作答仍可查看。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "无法核对原笔记，请重试。" }
            finally { busy = false }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("错题本与作答历史") }, navigationIcon = {
            IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                ExamSearch()
                Text("作答记录含引用片段，删除原笔记后仍独立保留。可在记录详情中单独删除。", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(onlyWrong, { onlyWrong = true }, { Text("错题与待复习") })
                    FilterChip(!onlyWrong, { onlyWrong = false }, { Text("全部作答") })
                }
                if (attempts == null && error == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error); TextButton(onClick = { revision++ }) { Text("刷新") } }
            }
            val history = attempts.orEmpty()
            val topics = weakStudyTopics(history)
            if (topics.isNotEmpty()) item { Text("薄弱点", style = MaterialTheme.typography.titleMedium) }
            items(topics, key = { it.first }) { (topic, count) ->
                Row {
                    Text("$topic · $count 次", Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = {
                        verify(history.filter { it.question.topic == topic && it.needsReview() }.flatMap { it.sources }) {
                            retryTopic(it.anchor.noteId, topic)
                        }
                    }) { Text("针对性再练") }
                }
            }
            val shown = if (onlyWrong) history.filter { it.needsReview() } else history
            if (attempts != null && shown.isEmpty()) item { Text(if (onlyWrong) "暂无错题或待复习记录。" else "暂无作答记录。") }
            items(shown, key = { it.id }) { attempt ->
                OutlinedCard(onClick = { details = attempt }) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(attempt.question.stem)
                        Text(listOf(attempt.question.topic, attempt.assessment ?: when (attempt.correct) {
                            true -> "正确"; false -> "错误"; null -> "待自评"
                        }).joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
    details?.let { attempt ->
        AlertDialog(onDismissRequest = { details = null }, title = { Text("AI 原创模拟题") }, text = {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                item {
                    Text(attempt.question.stem)
                    Text("我的作答  ${attempt.response}")
                    Text("参考答案  ${attempt.question.answer}")
                    Text(attempt.question.explanation)
                    if (attempt.correct == null) Row {
                        for (value in listOf("已掌握", "需复习")) {
                            FilterChip(attempt.assessment == value, {
                                if (!busy) {
                                    busy = true
                                    scope.launch {
                                        try {
                                            val updated = attempt.copy(assessment = value)
                                            repo.saveStudyAttempt(updated)
                                            details = updated
                                            revision++
                                        } catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { error = "自评保存失败。" }
                                        finally { busy = false }
                                    }
                                }
                            }, { Text(value) }, enabled = !busy)
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
                items(attempt.sources) { source ->
                    Text(source.quote)
                    TextButton(enabled = !busy, onClick = { verify(listOf(source)) { open(it.anchor.noteId, it.anchor.blockId) } }) {
                        Text("核对原图板书")
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { details = null }) { Text("关闭") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { details = null; deleting = attempt }) { Text("删除记录") } })
    }
    deleting?.let { attempt ->
        AlertDialog(onDismissRequest = { if (!busy) deleting = null }, title = { Text("删除作答记录？") },
            text = { Text("题目、答案、自评及此记录保存的引文将永久删除。") },
            confirmButton = { Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try { repo.deleteStudyAttempt(attempt.id); deleting = null; revision++ }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { deleting = null; error = "删除失败，请重试。" }
                    finally { busy = false }
                }
            }) { Text("确认删除") } }, dismissButton = { TextButton(enabled = !busy, onClick = { deleting = null }) { Text("取消") } })
    }
}
