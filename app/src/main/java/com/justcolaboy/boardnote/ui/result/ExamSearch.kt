package com.justcolaboy.boardnote.ui.result

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ExamSearch() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var open by remember { mutableStateOf(false) }
    var topic by remember { mutableStateOf("") }
    var year by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var invite by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<WebSupplement>?>(null) }
    val query = runCatching { examQuery(topic, year) }.getOrNull()
    TextButton(onClick = { open = true }) { Text("搜索公开试题出处") }
    if (open) AlertDialog(onDismissRequest = { if (!busy) open = false }, title = { Text("公开试题出处 · 待核验") }, text = {
        Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
            Text("仅发送以下搜索词。请到原网站核对考试、年份和试题。")
            OutlinedTextField(topic, { topic = it.take(80) }, enabled = !busy, singleLine = true,
                label = { Text("知识点或考试名称") })
            OutlinedTextField(year, { year = it.filter(Char::isDigit).take(4) }, enabled = !busy, singleLine = true,
                label = { Text("四位年份（选填）") })
            if (invite) OutlinedTextField(code, { code = it.take(160) }, enabled = !busy, label = { Text("团队邀请码") })
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (results?.isEmpty() == true) Text("没有找到可核对的公开出处。")
            results.orEmpty().forEach { result ->
                Text(result.text)
                result.sources.forEach { source -> TextButton(onClick = {
                    try { uri.openUri(source.url) } catch (_: IllegalArgumentException) { error = "无法打开出处。" }
                }) { Text(source.title) } }
            }
        }
    }, confirmButton = {
        Button(enabled = query != null && !busy && (!invite || code.isNotBlank()), onClick = {
            val confirmed = query ?: return@Button
            val credential = code.trim().takeIf { invite && it.isNotBlank() }
            busy = true
            error = null
            results = null
            scope.launch {
                try { results = requestExamSources(context, confirmed, credential); invite = false; code = "" }
                catch (e: CancellationException) { throw e }
                catch (e: AiError) { error = e.hint; invite = e.recovery in setOf(AiRecovery.Invite, AiRecovery.Reauthenticate) }
                catch (_: Exception) { error = "搜索失败，请重试。" }
                finally { busy = false }
            }
        }) { Text("确认搜索") }
    }, dismissButton = { TextButton(enabled = !busy, onClick = { open = false; code = "" }) { Text("关闭") } })
}
