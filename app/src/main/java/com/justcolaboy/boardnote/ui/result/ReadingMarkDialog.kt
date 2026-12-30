package com.justcolaboy.boardnote.ui.result

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import java.util.UUID

internal val readingMarkKinds = listOf("highlight" to "重点", "underline" to "下划线", "comment" to "批注")

@Composable
internal fun ReadingMarkDialog(fragment: ReadingFragment, previous: ReadingMark?, close: () -> Unit,
    save: (ReadingMark) -> Unit, study: ((String, ReadingAnchor) -> Unit)?, favorite: () -> Unit) {
    var selection by remember(fragment) { mutableStateOf(TextFieldValue(fragment.text, TextRange.Zero)) }
    var kind by remember(previous) { mutableStateOf(previous?.kind ?: "highlight") }
    var comment by remember(previous) { mutableStateOf(previous?.comment.orEmpty()) }
    val anchor = previous?.anchor ?: runCatching {
        readingAnchor(fragment.blockId, fragment.text, selection.selection.min, selection.selection.max)
    }.getOrNull()
    AlertDialog(onDismissRequest = close, title = { Text(if (previous == null) "选择正文范围" else "编辑标注") }, text = {
        Column(Modifier.heightIn(max = 410.dp).verticalScroll(rememberScrollState())) {
            if (previous == null) {
                Text("长按正文并拖动选区手柄。")
                OutlinedTextField(selection, { selection = it.copy(text = fragment.text) }, readOnly = true,
                    modifier = Modifier.fillMaxWidth(), label = { Text("正文选区") })
            } else Text(previous.anchor.quote)
            readingMarkKinds.forEach { (id, label) ->
                FilterChip(kind == id, { kind = id }, { Text(label) })
            }
            if (kind == "comment") OutlinedTextField(comment, { comment = it.take(1000) }, label = { Text("个人批注") })
            if (previous == null && anchor != null) {
                if (study != null && anchor.quote.trim().length >= 3) {
                    TextButton(onClick = { study("plain", anchor) }) { Text("讲解选区") }
                    TextButton(onClick = { study("ask", anchor) }) { Text("针对选区提问") }
                    TextButton(onClick = { study("quiz", anchor) }) { Text("用选区出题") }
                } else if (study != null) {
                    Text("至少选择 3 个字再使用 AI 讲解、提问或出题。", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = favorite) { Text("将这篇笔记加入收藏夹") }
            }
        }
    }, confirmButton = {
        Button(enabled = anchor != null && (kind != "comment" || comment.isNotBlank()), onClick = {
            save(ReadingMark(previous?.id ?: UUID.randomUUID().toString(), requireNotNull(anchor),
                kind, if (kind == "comment") comment.trim() else ""))
        }) { Text("保存标注") }
    }, dismissButton = { TextButton(onClick = close) { Text("取消") } })
}
