package com.justcolaboy.boardnote.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.TextNote
import com.justcolaboy.boardnote.data.prepareNoteShare
import com.justcolaboy.boardnote.data.hasShareableAi
import com.justcolaboy.boardnote.data.readNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun NoteShareDialog(repository: NoteRepository, noteId: String, snapshot: TextNote? = null,
    originalView: Boolean = false, organizedSnapshot: TextNote? = null, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var original by remember(noteId) { mutableStateOf(false) }
    var includeAi by remember(noteId) { mutableStateOf(false) }
    var organized by remember(noteId) { mutableStateOf(organizedSnapshot) }
    LaunchedEffect(noteId, organizedSnapshot) {
        organized = organizedSnapshot ?: try {
            readNote(context, repository, noteId).organized
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
    var busy by remember(noteId) { mutableStateOf(false) }
    var error by remember(noteId) { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text("分享笔记") }, text = {
        Column {
            Text(if (original) "将分享 ZIP 文件，包含文本和原图。" else "将分享 UTF-8 文本文件。")
            Row(Modifier.toggleable(value = original, enabled = !busy, role = Role.Checkbox) { original = it; error = null },
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(original, onCheckedChange = null, enabled = !busy)
                Text("同时分享原图")
            }
            if (hasShareableAi(organized)) {
                Row(Modifier.toggleable(value = includeAi, enabled = !busy, role = Role.Checkbox) { includeAi = it },
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeAi, onCheckedChange = null, enabled = !busy)
                    Text("同时分享 AI 整理")
                }
            }
            if (busy) LinearProgressIndicator()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        Button(enabled = !busy, onClick = {
            busy = true
            error = null
            scope.launch {
                try {
                    val intent = prepareNoteShare(context, repository, noteId, original, snapshot, originalView,
                        includeAi, organized)
                    context.startActivity(Intent.createChooser(intent, "分享笔记"))
                    close()
                } catch (e: CancellationException) { throw e }
                catch (_: ActivityNotFoundException) { error = "没有可接收文件的应用。" }
                catch (_: Exception) { error = if (original) "无法生成分享文件，请检查原图后重试。" else "无法生成文本，请重试。" }
                finally { busy = false }
            }
        }) { Text(if (busy) "准备中" else "分享文件") }
    }, dismissButton = { TextButton(enabled = !busy, onClick = close) { Text("取消") } })
}
