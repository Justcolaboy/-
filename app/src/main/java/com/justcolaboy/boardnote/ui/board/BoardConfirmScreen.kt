package com.justcolaboy.boardnote.ui.board

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.R
import com.justcolaboy.boardnote.data.BoardCaptureAssessment
import com.justcolaboy.boardnote.data.BoardCaptureQuality
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.RecognitionExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.RecognitionRequest
import com.justcolaboy.boardnote.data.storageFailureMessage
import com.justcolaboy.boardnote.data.UnavailableRecognitionExecutor
import com.justcolaboy.boardnote.data.recognitionMessage
import com.justcolaboy.boardnote.data.OcrResultException
import com.justcolaboy.boardnote.data.analyzeBoardCapture
import com.justcolaboy.boardnote.ui.components.BoardQuadOverlay
import com.justcolaboy.boardnote.util.ImageLoader
import com.justcolaboy.boardnote.util.LoadedImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoardConfirmScreen(
    noteId: String,
    repository: NoteRepository,
    onBack: () -> Unit,
    onSave: (Boolean) -> Unit,
    onRecognized: () -> Unit,
    executor: RecognitionExecutor = UnavailableRecognitionExecutor,
    autoSelect: Boolean = false
) {
    val context = LocalContext.current
    var loaded by remember(noteId) { mutableStateOf<LoadedImage?>(null) }
    var loadFailed by remember(noteId) { mutableStateOf(false) }
    var quad by remember(noteId) { mutableStateOf<List<Offset>>(emptyList()) }
    var sample by remember(noteId) { mutableStateOf(false) }
    var assessment by remember(noteId) { mutableStateOf<BoardCaptureAssessment?>(null) }
    var quality by remember(noteId) { mutableStateOf(BoardCaptureQuality()) }
    var autoPending by rememberSaveable(noteId) { mutableStateOf(autoSelect) }
    var autoMessage by rememberSaveable(noteId) { mutableStateOf<Int?>(null) }
    var saveError by remember(noteId) { mutableStateOf<String?>(null) }
    var saving by remember(noteId) { mutableStateOf(false) }
    var recognizing by remember(noteId) { mutableStateOf(false) }
    var stage by remember(noteId) { mutableStateOf("") }
    var detailMode by rememberSaveable(noteId) { mutableStateOf(false) }
    var recognitionJob by remember(noteId) { mutableStateOf<Job?>(null) }
    var recognitionError by remember(noteId) { mutableStateOf<RecognitionOutcome.Failure?>(null) }
    var pendingRecognition by remember(noteId) {
        mutableStateOf<Pair<RecognitionRequest, RecognitionOutcome.Success>?>(null)
    }
    val scope = rememberCoroutineScope()

    fun persist(points: List<Offset>) {
        pendingRecognition = null
        val snapshot = points.flatMap { listOf(it.x, it.y) }
        scope.launch {
            runCatching { repository.saveQuad(noteId, snapshot) }
                .onSuccess { saveError = null }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    saveError = storageFailureMessage(it, "板面位置保存失败。")
                }
        }
    }

    fun submit() {
        autoPending = false
        val snapshot = quad.flatMap { listOf(it.x, it.y) }
        scope.launch {
            saving = true
            runCatching { if (sample) repository.saveQuad(noteId, snapshot) else repository.saveDraft(noteId, snapshot) }
                .onSuccess { saveError = null; onSave(sample) }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    saveError = storageFailureMessage(it, "草稿保存失败。")
                }
            saving = false
        }
    }

    fun recognize() {
        if (recognizing || saving) return
        autoPending = false
        val snapshot = quad.flatMap { listOf(it.x, it.y) }
        val detail = detailMode
        val retrySave = pendingRecognition?.takeIf { (request) -> request.quad == snapshot && request.detailMode == detail }
        pendingRecognition = retrySave
        recognizing = true
        recognitionError = null
        stage = if (retrySave != null) "正在保存识别结果" else "正在读取原图"
        recognitionJob = scope.launch {
            try {
                val (request, result) = retrySave ?: run {
                    val request = repository.recognitionRequest(noteId, snapshot).copy(detailMode = detail)
                    stage = "正在离线识别板书"
                    when (val outcome = withContext(Dispatchers.Default) { executor.execute(request) }) {
                        is RecognitionOutcome.Success -> request to outcome
                        is RecognitionOutcome.Failure -> {
                            recognitionError = outcome
                            return@launch
                        }
                    }
                }
                stage = "正在保存识别结果"
                pendingRecognition = request to result
                repository.saveRecognition(request, result)
                pendingRecognition = null
                onRecognized()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: OcrResultException) {
                pendingRecognition = null
                recognitionError = RecognitionOutcome.Failure(e.code, e.message.orEmpty(), e.retryable)
            } catch (e: Exception) {
                val savingResult = pendingRecognition != null
                if (e is IllegalArgumentException || e is IllegalStateException) pendingRecognition = null
                recognitionError = if (savingResult) RecognitionOutcome.Failure("SAVE_FAILED",
                    storageFailureMessage(e, "识别结果保存失败。") + "草稿已保留。", true)
                else RecognitionOutcome.Failure("INFERENCE_FAILED", e.message ?: "识别失败", true)
            } finally {
                recognizing = false
                recognitionJob = null
            }
        }
    }

    LaunchedEffect(noteId) {
        val note = withContext(Dispatchers.IO) { repository.get(noteId) }
        sample = note?.sample == true
        val uri = note?.let { repository.imageUri(it) }
        if (note != null) quad = note.quad.chunked(2).map { Offset(it[0], it[1]) }
        loaded = uri?.let { withContext(Dispatchers.IO) { ImageLoader.load(context, it) } }
        loadFailed = loaded == null
    }

    LaunchedEffect(loaded) {
        val image = loaded ?: return@LaunchedEffect
        if (quad.isEmpty()) {
            quad = defaultQuad(image.originalWidth.toFloat(), image.originalHeight.toFloat())
        }
        if (!sample) {
            val result = withContext(Dispatchers.Default) { runCatching { analyzeBoardCapture(image) }.getOrNull() }
            assessment = result
            if (autoPending && !saving && !recognizing) {
                val suggested = result?.suggestedQuad
                if (suggested != null) {
                    val next = suggested.chunked(2).map { Offset(it[0], it[1]) }
                    quad = next
                    persist(next)
                    autoMessage = R.string.board_auto_applied
                }
            }
            autoPending = false
        }
    }

    LaunchedEffect(assessment, quad) {
        val result = assessment ?: return@LaunchedEffect
        delay(220)
        val points = quad.flatMap { listOf(it.x, it.y) }
        quality = withContext(Dispatchers.Default) {
            runCatching { result.quality(points) }.getOrDefault(BoardCaptureQuality())
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.board_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        val tools: @Composable (Modifier) -> Unit = { modifier ->
            Surface(modifier, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recognizing) {
                        Text(stage, style = MaterialTheme.typography.titleMedium)
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (stage != "正在保存识别结果") {
                            TextButton(onClick = { recognitionJob?.cancel() }) { Text("取消识别") }
                        }
                    } else {
                        Text("选取文字所在范围", style = MaterialTheme.typography.titleMedium)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                enabled = !saving && loaded != null,
                                onClick = {
                                    val image = loaded ?: return@OutlinedButton
                                    val next = defaultQuad(image.originalWidth.toFloat(), image.originalHeight.toFloat())
                                    autoPending = false
                                    autoMessage = null
                                    quad = next
                                    recognitionError = null
                                    persist(next)
                                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text(stringResource(R.string.board_reset)) }
                            OutlinedButton(
                                enabled = !saving && loaded != null,
                                onClick = {
                                    val image = loaded ?: return@OutlinedButton
                                    val w = image.originalWidth.toFloat()
                                    val h = image.originalHeight.toFloat()
                                    val next = listOf(Offset.Zero, Offset(w, 0f), Offset(w, h), Offset(0f, h))
                                    autoPending = false
                                    autoMessage = null
                                    quad = next
                                    recognitionError = null
                                    persist(next)
                                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) { Text(stringResource(R.string.board_full)) }
                        }
                        if (!sample) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(enabled = !saving && assessment != null, onClick = {
                                    val suggestion = assessment?.suggestedQuad
                                    if (suggestion == null) {
                                        autoMessage = R.string.board_auto_not_found
                                    } else {
                                        val next = suggestion.chunked(2).map { Offset(it[0], it[1]) }
                                        quad = next
                                        recognitionError = null
                                        persist(next)
                                        autoMessage = R.string.board_auto_applied
                                    }
                                }) { Text(stringResource(R.string.board_auto)) }
                                autoMessage?.let {
                                    Text(stringResource(it), style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (quality.isBlurry || quality.hasGlare) {
                                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.tertiaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (quality.isBlurry) Text(stringResource(R.string.board_quality_blur),
                                            style = MaterialTheme.typography.bodySmall)
                                        if (quality.hasGlare) Text(stringResource(R.string.board_quality_glare),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        if (!sample) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("细字识别")
                                Text("适合远拍板书，请先框紧板面", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = detailMode, enabled = !saving, onCheckedChange = {
                                detailMode = it
                                pendingRecognition = null
                                recognitionError = null
                            }, modifier = Modifier.semantics { contentDescription = "细字识别" })
                        }
                        val ready = loaded != null && quad.size == 4 && !saving
                        Button(
                            onClick = { if (sample) submit() else recognize() },
                            enabled = ready && (sample || recognitionError == null || recognitionError?.retryable == true),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Text(when {
                                sample -> "查看示例结果"
                                pendingRecognition != null -> "重试保存识别结果"
                                recognitionError?.retryable == true -> "重试识别"
                                else -> stringResource(R.string.board_recognize)
                            })
                        }
                        if (!sample) TextButton(onClick = ::submit, enabled = ready) { Text("保存草稿") }
                        recognitionError?.let { failure ->
                            Text(recognitionMessage(failure), color = MaterialTheme.colorScheme.error)
                            if (failure.code != "INVALID_IMAGE") {
                                TextButton(onClick = { recognitionError = null; pendingRecognition = null }) { Text("调整板面后继续") }
                            }
                        }
                        saveError?.let { message ->
                            Text(message, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = ::submit, enabled = ready) { Text("重试保存草稿") }
                        }
                    }
                }
            }
        }
        val preview: @Composable (Modifier) -> Unit = { modifier ->

            Box(
                modifier = modifier.clip(MaterialTheme.shapes.large).background(Color(0xFF131A22))
            ) {
                val image = loaded
                when {
                    image != null -> {
                        BoardQuadOverlay(
                            image = image.bitmap,
                            quad = quad,
                            coordinateScale = image.displayScale,
                            onQuadChange = {
                                if (!recognizing && !saving) {
                                    autoPending = false
                                    autoMessage = null
                                    quad = it
                                }
                            },
                            onDragEnd = { if (!recognizing && !saving) { persist(it); recognitionError = null } },
                            modifier = Modifier.fillMaxSize()
                        )
                        Surface(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 14.dp),
                            shape = RoundedCornerShape(50),
                            color = Color.Black.copy(alpha = 0.55f)
                        ) {
                            Text(
                                text = stringResource(R.string.board_hint),
                                color = Color.White,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }

                    loadFailed -> {
                        Column(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(stringResource(R.string.board_load_failed), color = Color.White)
                            Text(
                                stringResource(R.string.board_load_failed_hint),
                                color = Color.White.copy(alpha = 0.7f),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }

                    else -> {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center),
                            color = Color(0xFFB5F5FF)
                        )
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(innerPadding).padding(12.dp)) {
            val controlsHeight = maxHeight * .55f
            if (maxWidth >= 700.dp || maxWidth >= 540.dp && maxHeight < 440.dp) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    preview(Modifier.weight(1f).fillMaxSize())
                    tools(Modifier.widthIn(min = 250.dp, max = 340.dp).fillMaxWidth(.37f).fillMaxSize())
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    preview(Modifier.weight(1f).fillMaxWidth())
                    tools(Modifier.fillMaxWidth().heightIn(max = controlsHeight))
                }
            }
        }
    }
}

private fun defaultQuad(width: Float, height: Float): List<Offset> {
    val insetX = width * 0.06f
    val insetY = height * 0.05f
    return listOf(
        Offset(insetX, insetY),
        Offset(width - insetX, insetY),
        Offset(width - insetX, height - insetY),
        Offset(insetX, height - insetY)
    )
}
