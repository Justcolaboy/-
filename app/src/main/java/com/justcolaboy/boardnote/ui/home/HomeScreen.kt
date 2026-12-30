package com.justcolaboy.boardnote.ui.home

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.justcolaboy.boardnote.BuildConfig
import com.justcolaboy.boardnote.R
import com.justcolaboy.boardnote.data.BoardSample
import com.justcolaboy.boardnote.data.NoteRecord
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import java.io.File

@Composable
fun HomeScreen(
    onSampleReady: (BoardSample) -> Unit, onOpen: (NoteRecord) -> Unit,
    repository: NoteRepository, refreshKey: String?,
    onLibrary: () -> Unit, capture: () -> Unit, importPhoto: () -> Unit,
    onAiNote: (NoteRecord) -> Unit = onOpen, onProfile: () -> Unit = {},
    onPractice: (NoteRecord) -> Unit = onOpen, onFramework: () -> Unit = onLibrary
) {
    val result by recentNoteList(repository, refreshKey)
    val notes = result?.getOrNull()
    val background = MaterialTheme.colorScheme.background
    val homeBackground = background
    val greeting = when (java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        else -> "晚上好"
    }
    var shortcut by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().background(homeBackground)) {
        Surface(color = Color(0xFF3485ED), contentColor = Color.White) {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.AutoStories, null, Modifier.size(31.dp))
                Text("课堂学习助手", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onProfile) {
                    Image(painterResource(R.drawable.study_meadow), "我的", Modifier.size(40.dp).clip(CircleShape),
                        contentScale = ContentScale.Crop)
                }
            }
        }
    BoxWithConstraints(
        Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter
    ) {
        val wide = maxWidth >= 760.dp
        LazyColumn(
            Modifier.widthIn(max = 1100.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = if (wide) 36.dp else 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text("$greeting，今天学点什么？", style = MaterialTheme.typography.headlineMedium)
            }
            item { CaptureCard(capture, importPhoto, wide) }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val labels = listOf("AI 整理", "知识框架", "智能练习")
                    val icons = listOf(Icons.Outlined.AutoAwesome, Icons.Outlined.AccountTree, Icons.Outlined.Edit)
                    labels.forEachIndexed { index, label ->
                        val backgrounds = listOf(Color(0xFFE2F1FF), Color(0xFFE4F6EC), Color(0xFFFFEEDC))
                        val accents = listOf(Color(0xFF075CCA), Color(0xFF237347), Color(0xFF9E5018))
                        Column(Modifier.weight(1f).clip(MaterialTheme.shapes.medium).clickable {
                            if (index == 1) onFramework() else shortcut = label
                        }
                            .padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Surface(Modifier.size(54.dp), shape = MaterialTheme.shapes.large,
                                color = backgrounds[index], contentColor = accents[index]) {
                                Box(contentAlignment = Alignment.Center) { Icon(icons[index], null, Modifier.size(28.dp)) }
                            }
                            Text(label, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("最近笔记", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground)
                    TextButton(onClick = onLibrary) { Text("查看全部") }
                }
            }
            if (notes?.isEmpty() == true) item { EmptyNotes("识别完成后，笔记就会出现在这里。") }
            if (result?.isFailure == true) item {
                Text("最近笔记加载失败", color = MaterialTheme.colorScheme.error)
            }
            items(notes.orEmpty().take(3), key = { it.id }) { note ->
                NoteTile(note, repository, flat = true) { onOpen(note) }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { onSampleReady(BoardSample.MOCK) }) { Text(stringResource(R.string.home_sample)) }
                    if (BuildConfig.DEBUG) {
                        TextButton(onClick = { onSampleReady(BoardSample.HANDOFF) }) { Text(stringResource(R.string.home_handoff_sample)) }
                    }
                }
            }
        }
    }
    }
    shortcut?.let { label ->
        val latest = notes.orEmpty().firstOrNull { it.status == "complete" }
        AlertDialog(onDismissRequest = { shortcut = null }, title = { Text(label) },
            text = { Text(when {
                label == "智能练习" && latest != null -> "可用最近识别的笔记练习，或从课程目录选择其他范围。"
                latest == null -> "完成识别后，可从笔记打开 AI 整理。"
                else -> "可打开最近识别的笔记开始整理，或从笔记库选择其他笔记。"
            }) },
            confirmButton = { Button(onClick = {
                shortcut = null
                if (label == "AI 整理" && latest != null) onAiNote(latest)
                if (label == "智能练习" && latest != null) onPractice(latest)
            }) { Text(if (latest != null) "打开最近笔记" else "知道了") } },
            dismissButton = { TextButton(onClick = { shortcut = null; onLibrary() }) { Text("打开笔记库") } })
    }
}

@Composable
private fun CaptureCard(onCapture: () -> Unit, onImport: () -> Unit, wide: Boolean) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.fillMaxWidth().heightIn(min = if (wide) 235.dp else 182.dp)) {
            Image(painterResource(R.drawable.study_meadow), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Column(Modifier.align(Alignment.CenterStart).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptureActions(onCapture, onImport, Modifier, Modifier)
            }
        }
    }
}

@Composable
private fun CaptureActions(onCapture: () -> Unit, onImport: () -> Unit, captureModifier: Modifier, importModifier: Modifier) {
    Button(onClick = onCapture, modifier = captureModifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF075CCA), contentColor = Color.White)) {
        Icon(Icons.Outlined.PhotoCamera, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(stringResource(R.string.home_capture))
    }
    OutlinedButton(onClick = onImport, modifier = importModifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
        border = BorderStroke(1.dp, Color(0xFFB5C6E1)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Color.White, contentColor = Color(0xFF075CCA))) {
        Icon(Icons.Outlined.PhotoLibrary, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("相册导入")
    }
}

internal fun createCaptureUri(context: Context): Uri {
    val dir = File(context.cacheDir, "captures").apply { mkdirs() }
    val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

@Preview(name = "工作台主卡 · 浅色", showBackground = true, widthDp = 390)
@Composable
private fun LightCapturePreview() {
    BoardNoteTheme(darkTheme = false) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(20.dp)) { CaptureCard({}, {}, wide = false) }
        }
    }
}

@Preview(name = "工作台主卡 · 深色宽屏", showBackground = true, widthDp = 820)
@Composable
private fun DarkCapturePreview() {
    BoardNoteTheme(darkTheme = true) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Box(Modifier.padding(32.dp)) { CaptureCard({}, {}, wide = true) }
        }
    }
}
