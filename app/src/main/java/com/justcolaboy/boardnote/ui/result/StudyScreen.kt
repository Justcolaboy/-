package com.justcolaboy.boardnote.ui.result

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private val explanationModes = listOf("plain" to "通俗讲解", "example" to "生活举例", "derive" to "公式推导",
    "worked" to "例题", "ask" to "提问")
private val questionTypes = listOf("single" to "单选", "multiple" to "多选", "boolean" to "判断",
    "blank" to "填空", "short" to "简答", "calculation" to "计算")
private val difficulties = listOf("easy" to "简单", "normal" to "适中", "hard" to "较难")

internal class StudySession : ViewModel() {
    var input by mutableStateOf<StudyInput?>(null)
    var explanation by mutableStateOf<StudyExplanation?>(null)
    var quiz by mutableStateOf<StudyQuiz?>(null)
    var generation by mutableIntStateOf(0)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyScreen(repository: NoteRepository, noteId: String?, courseId: Long?, chapterId: Long?,
    initialMode: String, close: () -> Unit, selection: Pair<String, String>? = null, initialTopic: String = "",
    onSource: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val session: StudySession = viewModel()
    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var type by rememberSaveable { mutableStateOf("single") }
    var difficulty by rememberSaveable { mutableStateOf("normal") }
    var count by rememberSaveable { mutableStateOf("3") }
    var question by rememberSaveable { mutableStateOf("") }
    var topic by rememberSaveable { mutableStateOf(initialTopic) }
    LaunchedEffect(initialTopic) { if (topic.isBlank() && initialTopic.isNotBlank()) topic = initialTopic }
    var failure by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var task by remember { mutableStateOf<Job?>(null) }
    var invite by remember { mutableStateOf(false) }
    var inviteCode by remember { mutableStateOf("") }
    var eligible by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    var checked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var loadAttempt by remember { mutableIntStateOf(0) }
    val selectionUsable = selection == null || selection.second.trim().length >= 3

    LaunchedEffect(noteId, courseId, chapterId, loadAttempt) {
        try {
            val records = if (noteId != null) listOfNotNull(repository.get(noteId))
                else repository.list().filter { courseId != null && it.courseId == courseId &&
                    (chapterId == null || it.chapterId == chapterId) }
            eligible = records.filter { it.status == "complete" && it.trashedAt == null }.map { record ->
                record.id to record.displayTitle(repository.result(record))
            }
            val available = eligible.orEmpty().map { it.first }
            checked = ArrayList(if (noteId != null) available else checked.filter { it in available })
            failure = null
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failure = "无法加载笔记，请重试。" }
    }

    fun generate(code: String? = null) {
        if (!selectionUsable || busy || checked.isEmpty() || (mode == "ask" && question.isBlank())) return
        val requested = checked
        val options = if (mode == "quiz") buildMap {
            put("type", type); put("count", count); put("difficulty", difficulty)
            if (topic.isNotBlank()) put("topic", topic.trim())
        } else buildMap {
            put("mode", mode)
            if (mode == "ask") put("question", question.trim())
        }
        val kind = if (mode == "quiz") "quiz" else "explain"
        busy = true
        failure = null
        task = scope.launch {
            try {
                val anchors = if (selection != null && noteId != null) {
                    val record = requireNotNull(repository.get(noteId))
                    require(record.status == "complete" && record.trashedAt == null)
                    listOf(StudyAnchor(noteId, selection.first, selection.second))
                } else eligible.orEmpty().filter { it.first in requested }.flatMap { (id, _) ->
                    val record = requireNotNull(repository.get(id))
                    require(record.status == "complete" && record.trashedAt == null)
                    require(noteId != null || (record.courseId == courseId && (chapterId == null || record.chapterId == chapterId)))
                    textNoteFor(requireNotNull(repository.result(record))).body.map { source ->
                        StudyAnchor(id, source.source.id, source.text)
                    }
                }
                val nextInput = createStudyInput(anchors)
                if (nextInput.blocks.isEmpty()) throw AiError("所选笔记没有可用文字")
                val request = CloudRequest(kind, nextInput.blocks, options = options)
                if (kind == "quiz") {
                    val nextQuiz = requestStudyQuiz(context, request, code)
                    val requestedType = options.getValue("type")
                    if (!nextQuiz.validFor(requestedType, options.getValue("count").toInt(), nextInput)) {
                        throw AiError("练习结构或出处无法核对，请重试")
                    }
                    session.quiz = nextQuiz
                    session.explanation = null
                } else {
                    val next = requestStudyExplanation(context, request, code)
                    if (next.text.isBlank() || next.text.length > 4000 || nextInput.citations(next.evidence).isEmpty()) {
                        throw AiError("没有找到可核对的笔记依据，请调整选择或重试")
                    }
                    session.explanation = next
                    session.quiz = null
                }
                session.input = nextInput
                session.generation++
            } catch (e: CancellationException) { throw e }
            catch (e: AiError) {
                failure = e.hint
                if (e.recovery == AiRecovery.Invite || e.recovery == AiRecovery.Reauthenticate) invite = true
            } catch (_: Exception) { failure = "未能生成结果，请重试。" }
            finally { busy = false; task = null }
        }
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(if (mode == "quiz") "智能练习" else "AI 讲解") },
            navigationIcon = { IconButton(onClick = close) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                if (noteId == null) {
                    Text(if (chapterId == null) "选择本课程的笔记" else "选择本章节的笔记", style = MaterialTheme.typography.titleMedium)
                    eligible.orEmpty().forEach { (id, title) ->
                        Row(Modifier.fillMaxWidth().toggleable(id in checked, enabled = !busy) {
                            checked = ArrayList(if (it) checked + id else checked - id)
                        }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(id in checked, null, enabled = !busy, modifier = Modifier.padding(8.dp))
                            Text(title)
                        }
                    }
                    if (eligible?.isEmpty() == true) Text("当前范围暂无已识别笔记。")
                } else StudyChoice("功能", mode, explanationModes + ("quiz" to "智能练习"), !busy) { mode = it }
            }
            item {
                ExamSearch()
                if (selection != null) Text("本次只使用所选文字：${selection.second}")
                if (!selectionUsable) Text("至少选择 3 个字再使用 AI。", color = MaterialTheme.colorScheme.error)
                if (mode == "quiz") {
                    StudyChoice("题型", type, questionTypes, !busy) { type = it }
                    StudyChoice("题数", count, (1..5).map { it.toString() to "$it 道" }, !busy) { count = it }
                    StudyChoice("难度", difficulty, difficulties, !busy) { difficulty = it }
                    OutlinedTextField(topic, { topic = it.take(80) }, enabled = !busy, label = { Text("主题（选填）") })
                } else if (mode == "ask") {
                    OutlinedTextField(question, { question = it.take(500) }, enabled = !busy, label = { Text("关于选中笔记的问题") })
                }
                Text("只发送所选笔记的文字。总量最多 300 块、24,000 字，超限按顺序截取。", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = selectionUsable && !busy && checked.isNotEmpty() && (mode != "ask" || question.isNotBlank()),
                        onClick = { generate() }) { Text(if (failure != null) "重试" else if (mode == "quiz") "生成练习" else "开始讲解") }
                    if (busy) TextButton(onClick = { task?.cancel() }) { Text("取消") }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (failure != null && eligible == null) TextButton(onClick = { loadAttempt++ }) { Text("重新加载笔记") }
                if (session.input?.omitted == true) Text("本次仅使用所选笔记的前段文字。", color = MaterialTheme.colorScheme.tertiary)
            }
            session.explanation?.let { item {
                Text(it.text, style = MaterialTheme.typography.bodyLarge)
                StudySources(session.input?.citations(it.evidence).orEmpty(), onSource)
            } }
            session.quiz?.let { result ->
                item { Text("AI 原创模拟题", style = MaterialTheme.typography.titleMedium) }
                result.questions.forEachIndexed { index, question ->
                    item(key = "question-${session.generation}-$index") {
                        QuestionCard(index, question, session.input?.citations(question.evidence).orEmpty(), onSource,
                            repository::saveStudyAttempt)
                    }
                }
            }
        }
    }
    if (invite) AlertDialog(onDismissRequest = { invite = false }, title = { Text("团队邀请码") },
        text = { OutlinedTextField(inviteCode, { inviteCode = it.take(160) }, label = { Text("邀请码") }) },
        confirmButton = { Button(enabled = inviteCode.isNotBlank(), onClick = {
            val code = inviteCode.trim()
            inviteCode = ""
            invite = false
            generate(code)
        }) { Text("提交") } }, dismissButton = { TextButton(onClick = { invite = false }) { Text("取消") } })
}

@Composable
private fun StudyChoice(label: String, selected: String, options: List<Pair<String, String>>, enabled: Boolean,
    select: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = enabled) {
            Text("$label · ${options.firstOrNull { it.first == selected }?.second.orEmpty()}")
        }
        DropdownMenu(open, { open = false }) {
            options.forEach { (id, title) -> DropdownMenuItem(text = { Text(title) },
                onClick = { open = false; select(id) }) }
        }
    }
}

@Composable
private fun QuestionCard(index: Int, question: StudyQuestion, citations: List<StudyCitation>, onSource: (String, String) -> Unit,
    save: suspend (StudyAttempt) -> Unit) {
    val scope = rememberCoroutineScope()
    val attemptId = rememberSaveable { java.util.UUID.randomUUID().toString() }
    val recorded = rememberSaveable { System.currentTimeMillis() }
    var selected by rememberSaveable { mutableStateOf("") }
    var written by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var assessment by rememberSaveable { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    fun persist(value: String?) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                val response = if (question.choices.isEmpty()) written else selected
                save(StudyAttempt(attemptId, recorded, question, response, question.correct(response), value,
                    citations.map { it.copy(anchor = it.anchor.copy(text = "")) }))
                assessment = value
                submitted = true
                saveFailed = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { saveFailed = true }
            finally { saving = false }
        }
    }
    val choices = question.choices
    OutlinedCard {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${index + 1}. ${question.stem}", style = MaterialTheme.typography.titleMedium)
            if (choices.isNotEmpty()) choices.forEachIndexed { i, choice ->
                val letter = 'A' + i
                Row(Modifier.fillMaxWidth().toggleable(letter in selected, enabled = !submitted) {
                    selected = if (question.type == "multiple") {
                        if (it) selected + letter else selected.filterNot { ch -> ch == letter }
                    } else letter.toString()
                }, verticalAlignment = Alignment.CenterVertically) {
                    if (question.type == "multiple") Checkbox(letter in selected, null)
                    else RadioButton(letter in selected, null)
                    Text("$letter. $choice", Modifier.padding(8.dp))
                }
            } else OutlinedTextField(written, { written = it.take(2000) }, enabled = !submitted, label = { Text("你的作答") })
            if (!submitted) Button(enabled = !saving && (selected.isNotEmpty() || written.isNotBlank()), onClick = { persist(null) }) {
                Text("提交作答")
            } else {
                val correct = question.correct(selected)
                Text(when (correct) { true -> "回答正确"; false -> "回答有误"; null -> "请对照参考答案自评" })
                val answerLabel = if (choices.isEmpty()) question.answer else question.answer.map { letter ->
                    "$letter. ${choices[letter - 'A']}"
                }.joinToString("、")
                Text("参考答案  $answerLabel")
                Text("解析  ${question.explanation}")
                if (correct == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("已掌握", "需复习").forEach { value ->
                        FilterChip(assessment == value, { persist(value) }, { Text(value) }, enabled = !saving)
                    }
                }
                StudySources(citations, onSource)
            }
            if (saveFailed) Text("作答未保存，请重试。", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun StudySources(citations: List<StudyCitation>, onSource: (String, String) -> Unit) {
    citations.forEach { citation ->
        Text(citation.quote, style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { onSource(citation.anchor.noteId, citation.anchor.blockId) }) { Text("定位原图板书") }
    }
}
