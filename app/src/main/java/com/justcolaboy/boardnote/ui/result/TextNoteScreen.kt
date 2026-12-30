package com.justcolaboy.boardnote.ui.result

import com.justcolaboy.boardnote.ui.NoteShareDialog

import android.net.Uri
import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.justcolaboy.boardnote.R
import com.justcolaboy.boardnote.data.AiError
import com.justcolaboy.boardnote.data.AiRecovery
import com.justcolaboy.boardnote.data.NoteReading
import com.justcolaboy.boardnote.data.NoteParagraph
import com.justcolaboy.boardnote.data.ReadingFragment
import com.justcolaboy.boardnote.data.ReadingMark
import com.justcolaboy.boardnote.data.resolveReadingMark
import com.justcolaboy.boardnote.data.NoteExportFailure
import com.justcolaboy.boardnote.data.NoteExportFormat
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.TextNote
import com.justcolaboy.boardnote.data.readNote
import com.justcolaboy.boardnote.data.cloudAiConfigured
import com.justcolaboy.boardnote.data.cloudAiCanSearch
import com.justcolaboy.boardnote.data.organizeNote
import com.justcolaboy.boardnote.data.proofreadNote
import com.justcolaboy.boardnote.data.proofreadBlocks
import com.justcolaboy.boardnote.data.paragraphs
import com.justcolaboy.boardnote.data.saveCreatedNoteDocument
import com.justcolaboy.boardnote.data.storageFailureMessage
import com.justcolaboy.boardnote.data.searchNoteSupplement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class NoteTab { Body, Overview }
private enum class OrganizationPhase { Outline, Proofreading }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextNoteScreen(
    noteId: String, repository: NoteRepository, onBack: () -> Unit, onSource: (String) -> Unit,
    onSettings: (() -> Unit)? = null,
    onCustomSettings: (() -> Unit)? = null,
    startWithAi: Boolean = false,
    onStudy: ((String) -> Unit)? = null,
    onSelectionStudy: ((String, String, String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val overviewScroll = rememberLazyListState()
    val snackbar = remember { SnackbarHostState() }
    val exportSuccess = stringResource(R.string.text_note_export_success)
    val exportError = stringResource(R.string.text_note_export_error)
    val organizeError = stringResource(R.string.text_note_organize_error)
    val fileName = stringResource(R.string.text_note_file_name)
    var reading by remember(noteId) { mutableStateOf<NoteReading?>(null) }
    var loadFailed by remember(noteId) { mutableStateOf(false) }
    var tab by rememberSaveable(noteId) { mutableStateOf<NoteTab?>(null) }
    var showOriginal by rememberSaveable(noteId) { mutableStateOf(false) }
    var phase by remember(noteId) { mutableStateOf<OrganizationPhase?>(null) }
    var summaryPreview by remember(noteId) { mutableStateOf<String?>(null) }
    var previewRequest by remember(noteId) { mutableStateOf<Any?>(null) }
    var organizationJob by remember(noteId) { mutableStateOf<Job?>(null) }
    var organizationError by remember(noteId) { mutableStateOf<String?>(null) }
    var recovery by remember(noteId) { mutableStateOf<AiRecovery?>(null) }
    var failedPhase by remember(noteId) { mutableStateOf(OrganizationPhase.Outline) }
    var proofreadMessage by remember(noteId) { mutableStateOf<String?>(null) }
    var showTeamInvite by remember(noteId) { mutableStateOf(false) }
    var invitePhase by remember(noteId) { mutableStateOf(OrganizationPhase.Outline) }
    var inviteForSearch by remember(noteId) { mutableStateOf(false) }
    var teamInviteError by remember(noteId) { mutableStateOf<String?>(null) }
    var exporting by remember(noteId) { mutableStateOf(false) }
    var sharing by remember(noteId) { mutableStateOf(false) }
    var includeOriginal by rememberSaveable(noteId) { mutableStateOf(false) }
    var pendingExport by rememberSaveable(noteId) { mutableStateOf<Uri?>(null) }
    var exportKind by rememberSaveable(noteId) { mutableStateOf(NoteExportFormat.TEXT) }
    var exportWithOriginal by rememberSaveable(noteId) { mutableStateOf(false) }
    var exportFailure by rememberSaveable(noteId) { mutableStateOf<String?>(null) }
    var chooseFormat by rememberSaveable(noteId) { mutableStateOf(false) }
    var showWebSearch by rememberSaveable(noteId) { mutableStateOf(false) }
    var webTopic by rememberSaveable(noteId) { mutableStateOf("") }
    var searching by remember(noteId) { mutableStateOf(false) }
    var searchError by remember(noteId) { mutableStateOf<String?>(null) }
    val uriHandler = LocalUriHandler.current

    LaunchedEffect(noteId) {
        try {
            val loaded = readNote(context, repository, noteId)
            reading = loaded
            if (tab == null) tab = if (startWithAi || loaded.organized != null) NoteTab.Overview else NoteTab.Body
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    fun runOrganization(action: OrganizationPhase, inviteCode: String? = null) {
        if (phase != null || searching || reading == null) return
        tab = NoteTab.Overview
        organizationError = null
        recovery = null
        proofreadMessage = null
        summaryPreview = null
        val request = Any()
        previewRequest = request
        phase = action
        if (action == OrganizationPhase.Outline) scope.launch { overviewScroll.scrollToItem(0) }
        organizationJob = scope.launch {
            try {
                val updated = when (action) {
                    OrganizationPhase.Outline -> organizeNote(context, repository, noteId, inviteCode) { preview ->
                        scope.launch {
                            if (previewRequest === request) summaryPreview = preview
                        }
                    }
                    OrganizationPhase.Proofreading -> proofreadNote(context, repository, noteId, inviteCode)
                }
                if (action == OrganizationPhase.Proofreading) {
                    proofreadMessage = if (reading?.organized?.body == updated.body) "校对完成，正文无需修改"
                    else "校对完成，可在正文查看修订"
                }
                reading = reading?.copy(organized = updated)
            } catch (e: CancellationException) {
                throw e
            } catch (error: AiError) {
                failedPhase = action
                recovery = error.recovery
                if (error.recovery == AiRecovery.Invite || error.recovery == AiRecovery.Reauthenticate) {
                    inviteForSearch = false
                    invitePhase = action
                    teamInviteError = error.hint
                    showTeamInvite = true
                } else if (action == OrganizationPhase.Proofreading && error.recovery == null) {
                    proofreadMessage = error.hint
                } else {
                    organizationError = error.hint
                }
            } catch (_: Exception) {
                if (action == OrganizationPhase.Proofreading) proofreadMessage = "校对失败，可稍后重试"
                else organizationError = organizeError
            } finally {
                previewRequest = null
                summaryPreview = null
                phase = null
                organizationJob = null
            }
        }
    }

    fun search(inviteCode: String? = null) {
        if (phase != null || searching || webTopic.isBlank()) return
        searchError = null
        recovery = null
        searching = true
        scope.launch {
            try {
                val result = searchNoteSupplement(context, repository, noteId, webTopic, inviteCode)
                reading = reading?.copy(organized = result)
            } catch (error: CancellationException) { throw error }
            catch (error: AiError) {
                if (error.recovery == AiRecovery.Invite || error.recovery == AiRecovery.Reauthenticate) {
                    teamInviteError = error.hint
                    inviteForSearch = true
                    showTeamInvite = true
                } else {
                    searchError = error.hint
                    recovery = error.recovery
                }
            }
            catch (_: Exception) { searchError = "搜索失败，可稍后重试" }
            finally { searching = false }
        }
    }

    if (showWebSearch) AlertDialog(
        onDismissRequest = { showWebSearch = false },
        title = { Text("搜索资料补充") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("只将下方检索主题发送给搜索服务。")
                OutlinedTextField(webTopic, { webTopic = it.take(80) }, singleLine = true,
                    label = { Text("检索主题") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(enabled = webTopic.isNotBlank(), onClick = {
                showWebSearch = false
                search()
            }) { Text("开始搜索") }
        },
        dismissButton = { TextButton(onClick = { showWebSearch = false }) { Text("取消") } }
    )

    if (showTeamInvite) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTeamInvite = false },
            title = { Text("加入团队闭测") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it.take(40)
                        teamInviteError = null
                    },
                    label = { Text("团队邀请码") },
                    singleLine = true,
                    isError = teamInviteError != null,
                    supportingText = { teamInviteError?.let { Text(it) } },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showTeamInvite = false
                    if (inviteForSearch) search(input.trim()) else runOrganization(invitePhase, input.trim())
                }, enabled = input.isNotBlank()) {
                    Text(when {
                        inviteForSearch -> "加入并搜索"
                        invitePhase == OrganizationPhase.Proofreading -> "加入并校对"
                        else -> "加入并整理"
                    })
                }
            },
            dismissButton = { TextButton(onClick = { showTeamInvite = false }) { Text("取消") } }
        )
    }

    val markdown = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { pendingExport = it }
    val plainText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { pendingExport = it }
    val archive = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { pendingExport = it }
    val bodyScroll = rememberLazyListState()
    var configured by remember(noteId) { mutableStateOf(cloudAiConfigured(context)) }
    var canSearch by remember(noteId) { mutableStateOf(cloudAiCanSearch(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        configured = cloudAiConfigured(context)
        canSearch = cloudAiCanSearch(context)
    }
    val original = reading?.original
    val organized = reading?.organized
    val selectedTab = tab ?: NoteTab.Body
    val showingOriginal = selectedTab == NoteTab.Body && showOriginal
    val note = if (showingOriginal) original else organized ?: original

    fun chooseDestination(format: NoteExportFormat, originalImage: Boolean = false) {
        exportKind = format
        exportWithOriginal = format == NoteExportFormat.ARCHIVE && originalImage
        exportFailure = null
        chooseFormat = false
        val name = "$fileName.${format.extension}"
        try {
            when (format) {
                NoteExportFormat.TEXT -> plainText.launch(name)
                NoteExportFormat.MARKDOWN -> markdown.launch(name)
                NoteExportFormat.ARCHIVE -> archive.launch(name)
            }
        } catch (_: ActivityNotFoundException) {
            exportFailure = "找不到系统文件选择器。"
        }
    }

    LaunchedEffect(pendingExport, original != null) {
        val uri = pendingExport ?: return@LaunchedEffect
        val snapshot = note ?: return@LaunchedEffect
        exporting = true
        try {
            saveCreatedNoteDocument(context, repository, noteId, snapshot, uri, exportKind, exportWithOriginal)
            scope.launch { snackbar.showSnackbar(exportSuccess) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoteExportFailure) {
            exportFailure = storageFailureMessage(e, exportError) +
                if (e.incompleteFileMayRemain) "所选位置可能留有未完成的文件。" else ""
        } finally {
            pendingExport = null
            exporting = false
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.text_note_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                actions = {
                    TextButton(onClick = { sharing = true }, enabled = !note?.body.isNullOrEmpty()) {
                        Text("分享")
                    }
                    TextButton(onClick = { includeOriginal = false; chooseFormat = true }, enabled = !exporting && !note?.body.isNullOrEmpty()) {
                        Text(stringResource(R.string.result_export))
                    }
                }
            )
        }
    ) { padding ->
        if (sharing) NoteShareDialog(repository, noteId, note, showingOriginal, organized) { sharing = false }
        if (note == null || note.body.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                when {
                    loadFailed -> Text(stringResource(R.string.result_load_failed))
                    note != null -> Text(stringResource(R.string.text_note_empty))
                    else -> CircularProgressIndicator()
                }
            }
        } else {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 760.dp).fillMaxSize()) {
                    PrimaryTabRow(selectedTabIndex = selectedTab.ordinal) {
                        Tab(selectedTab == NoteTab.Body, onClick = { tab = NoteTab.Body }, text = { Text("正文") })
                        Tab(selectedTab == NoteTab.Overview, onClick = { tab = NoteTab.Overview }, text = { Text(stringResource(R.string.text_note_local)) })
                    }
                    if (exporting) LinearProgressIndicator(Modifier.fillMaxWidth())
                    exportFailure?.let { message ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                            Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { chooseDestination(exportKind, exportWithOriginal) }, modifier = Modifier.align(Alignment.End)) {
                                Text("重新选择保存位置")
                            }
                        }
                    }
                    if (selectedTab == NoteTab.Overview) {
                        NoteOverview(overviewScroll, organized, phase, organizationError, {
                            runOrganization(OrganizationPhase.Outline)
                        }, {
                            organizationJob?.cancel()
                        }, onSource, configured, onSettings,
                            recovery = recovery,
                            onCustomSettings = onCustomSettings,
                            onRecover = {
                                invitePhase = failedPhase
                                inviteForSearch = false
                                teamInviteError = null
                                showTeamInvite = true
                            },
                            onRetry = { runOrganization(failedPhase) },
                            onStudy = onStudy,
                            summaryPreview = summaryPreview, onSearch = {
                                if (webTopic.isBlank()) webTopic = organized?.searchTopic.orEmpty()
                                showWebSearch = true
                            }, searching = searching, searchError = searchError, canSearch = canSearch,
                            onSearchRecover = {
                                inviteForSearch = true
                                teamInviteError = null
                                showTeamInvite = true
                            },
                            canProofread = original?.proofreadBlocks()?.isNotEmpty() == true,
                            onProofread = { runOrganization(OrganizationPhase.Proofreading) }, proofreadMessage = proofreadMessage,
                            onWeb = { url ->
                                try { uriHandler.openUri(url) }
                                catch (_: IllegalArgumentException) { scope.launch { snackbar.showSnackbar("无法打开这个网页") } }
                            })
                    } else {
                        NoteBody(bodyScroll, note, organized, showOriginal, { showOriginal = !showOriginal }, onSource,
                            repository, noteId, onSelectionStudy)
                    }
                }
            }
        }
    }

    if (chooseFormat) {
        ModalBottomSheet(onDismissRequest = { chooseFormat = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.text_note_export_title), style = MaterialTheme.typography.titleLarge)
                ExportOption(stringResource(R.string.text_note_markdown)) { chooseDestination(NoteExportFormat.MARKDOWN) }
                ExportOption(stringResource(R.string.text_note_plain_text)) { chooseDestination(NoteExportFormat.TEXT) }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("完整笔记包（.zip）", style = MaterialTheme.typography.titleMedium)
                        Text("包含当前笔记、识别与改字记录、板书裁片。解压后打开 notes.md 即可阅读。", style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("附上整张原图", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = includeOriginal, onCheckedChange = { includeOriginal = it })
                        }
                        if (includeOriginal) Text("原图可能包含拍摄位置和板书以外的画面。", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { chooseDestination(NoteExportFormat.ARCHIVE, includeOriginal) },
                            modifier = Modifier.fillMaxWidth()) { Text("导出笔记包") }
                    }
                }
            }
        }
    }
}


@Composable
private fun NoteOverview(
    scroll: LazyListState, organized: TextNote?, phase: OrganizationPhase?, error: String?,
    onOrganize: () -> Unit, onCancel: () -> Unit, onSource: (String) -> Unit,
    configured: Boolean, onSettings: (() -> Unit)?, summaryPreview: String?,
    recovery: AiRecovery?, onRecover: () -> Unit, onRetry: () -> Unit, onStudy: ((String) -> Unit)?,
    onCustomSettings: (() -> Unit)?,
    onSearch: () -> Unit, searching: Boolean, searchError: String?, canSearch: Boolean,
    onSearchRecover: () -> Unit,
    canProofread: Boolean, onProofread: () -> Unit, proofreadMessage: String?, onWeb: (String) -> Unit
) {
    LazyColumn(state = scroll, modifier = Modifier.testTag("ai-overview"), contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (phase != null || error != null || organized == null) {
            item {
                Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            when {
                                phase == OrganizationPhase.Outline -> "正在整理摘要和知识点"
                                phase == OrganizationPhase.Proofreading -> "正在检查正文"
                                error != null -> "整理未完成"
                                else -> "整理这份笔记"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            when {
                                phase == OrganizationPhase.Outline -> "可以切到正文继续阅读。整理完成并通过校验后会保存。"
                                phase == OrganizationPhase.Proofreading -> "摘要和知识点已保存。可以现在查看。"
                                error != null -> error
                                else -> "结合本页和同课程相邻笔记的相关片段，生成摘要和知识点。"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (phase != null) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            if (phase == OrganizationPhase.Outline && summaryPreview != null) {
                                Text("摘要预览 · 正在校验", style = MaterialTheme.typography.labelLarge)
                                Text(summaryPreview)
                            }
                            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) {
                                Text(if (phase == OrganizationPhase.Proofreading) "停止校对" else "取消整理")
                            }
                        } else {
                            val needsInvite = recovery == AiRecovery.Invite || recovery == AiRecovery.Reauthenticate
                            val canRetry = recovery !in setOf(AiRecovery.TeamQuota, AiRecovery.Closed)
                            if (needsInvite) {
                                Button(onClick = onRecover) { Text("重新输入邀请码") }
                            } else if (canRetry) Button(onClick = if (!configured && onSettings != null) onSettings else if (error != null) onRetry else onOrganize) {
                                Icon(Icons.Outlined.AutoAwesome, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                                Text(when {
                                    !configured && onSettings != null -> "配置联网服务"
                                    error != null -> "重试整理"
                                    else -> stringResource(R.string.text_note_organize)
                                })
                            }
                            if (error != null && onCustomSettings != null) {
                                TextButton(onClick = onCustomSettings) { Text("选择自定义模型") }
                            }
                        }
                    }
                }
            }
        }
        organized?.summary?.let { summary ->
            item {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(
                        MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.primaryContainer
                    ))).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("✦ " + stringResource(R.string.text_note_summary), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        SourceText(summary.text, false, onClick = { onSource(summary.blockId) })
                    }
                }
            }
        }
        if (!organized?.keyPoints.isNullOrEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.text_note_key_points), style = MaterialTheme.typography.titleMedium)
                    Surface(shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            for ((index, point) in requireNotNull(organized).keyPoints.withIndex()) {
                                if (index > 0) HorizontalDivider()
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small) {
                                        Text((index + 1).toString().padStart(2, '0'), Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    Text(point.text, Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (onStudy != null) item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { onStudy("plain") }, modifier = Modifier.weight(1f)) { Text("通俗讲解") }
                    OutlinedButton(onClick = { onStudy("quiz") }, modifier = Modifier.weight(1f)) { Text("生成练习") }
                }
                OutlinedButton(onClick = { onStudy("ask") }, modifier = Modifier.fillMaxWidth()) { Text("问问这篇笔记") }
            }
        }
        if (organized != null) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (entry in organized.supplements) {
                    Surface(shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(14.dp)) {
                            Text("网页补充", style = MaterialTheme.typography.labelLarge)
                            Text(entry.text, style = MaterialTheme.typography.bodyLarge)
                            for (source in entry.sources) {
                                TextButton(onClick = { onWeb(source.url) }) { Text("出处 · ${source.title}") }
                            }
                        }
                    }
                }
                if (searching) {
                    Text("正在检索公开资料")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (searchError != null && recovery in setOf(AiRecovery.Invite, AiRecovery.Reauthenticate)) {
                    TextButton(onClick = onSearchRecover) { Text("重新输入邀请码") }
                }
                if (searchError != null && onCustomSettings != null) {
                    TextButton(onClick = onCustomSettings) { Text("选择自定义模型") }
                }
                if (canSearch) TextButton(onClick = onSearch, enabled = phase == null && !searching) { Text("搜索资料补充") }
            }
        }
        if (organized != null && phase == null && error == null) {
            item {
                Column(Modifier.fillMaxWidth()) {
                    proofreadMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Row(Modifier.align(Alignment.End)) {
                        if (canProofread && configured) TextButton(onClick = onProofread, enabled = !searching) {
                            Text("校对正文")
                        }
                        TextButton(onClick = if (!configured && onSettings != null) onSettings else onOrganize, enabled = !searching) {
                            Text(if (!configured && onSettings != null) "配置联网服务" else "重新整理")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteBody(
    scroll: LazyListState, note: TextNote, organized: TextNote?, showOriginal: Boolean,
    onToggleOriginal: () -> Unit, onSource: (String) -> Unit, repository: NoteRepository, noteId: String,
    onSelectionStudy: ((String, String, String) -> Unit)?
) {
    val paragraphs = remember(note, showOriginal) {
        if (showOriginal) note.body.map { NoteParagraph(listOf(it)) } else note.paragraphs()
    }
    val fragments = remember(paragraphs, showOriginal) { paragraphs.flatMapIndexed { index, paragraph ->
        paragraph.blocks.mapIndexed { part, block ->
            ReadingFragment(block.source.id, if (showOriginal) block.text else paragraph.fragments[part], index)
        }
    } }
    val marksScope = rememberCoroutineScope()
    var marks by remember(noteId) { mutableStateOf(emptyList<ReadingMark>()) }
    var markError by remember(noteId) { mutableStateOf(false) }
    var markedFragment by remember { mutableStateOf<ReadingFragment?>(null) }
    var editingMark by remember { mutableStateOf<ReadingMark?>(null) }
    var markList by remember { mutableStateOf(false) }
    var favoritePicker by remember { mutableStateOf(false) }
    var folderChoices by remember { mutableStateOf(emptyList<com.justcolaboy.boardnote.data.FavoriteFolder>()) }
    var pickedFolders by remember { mutableStateOf(emptySet<Long>()) }
    var busyMarks by remember { mutableStateOf(false) }
    LaunchedEffect(repository, noteId) {
        try { marks = repository.readingMarks(noteId) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { markError = true }
    }
    fun updateMarks(action: suspend () -> Unit) {
        if (busyMarks) return
        busyMarks = true
        marksScope.launch {
            try { action(); marks = repository.readingMarks(noteId); markError = false }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { markError = true }
            finally { busyMarks = false }
        }
    }
    val indexed = remember(marks, fragments) {
        marks.mapNotNull { mark -> resolveReadingMark(mark.anchor, fragments)?.let { it to mark } }
    }
    val fragmentsByParagraph = remember(fragments) { fragments.withIndex().groupBy { it.value.paragraph } }
    val marksByFragment = remember(indexed) { indexed.groupBy { it.first.fragment } }
    val highlight = MaterialTheme.colorScheme.tertiaryContainer
    val ink = MaterialTheme.colorScheme.onTertiaryContainer
    markedFragment?.let { fragment ->
        ReadingMarkDialog(fragment, editingMark, { markedFragment = null; editingMark = null }, { mark ->
            updateMarks { repository.saveReadingMark(noteId, mark); markedFragment = null; editingMark = null }
        }, onSelectionStudy?.let { callback ->
            { mode, anchor -> markedFragment = null; callback(mode, anchor.blockId, anchor.quote) }
        }, {
            updateMarks {
                folderChoices = repository.favoriteFolders()
                pickedFolders = repository.folderMemberships()[noteId].orEmpty()
                markedFragment = null
                favoritePicker = true
            }
        })
    }
    if (favoritePicker) AlertDialog(onDismissRequest = { if (!busyMarks) favoritePicker = false },
        title = { Text("加入收藏夹") }, text = {
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                if (folderChoices.isEmpty()) item { Text("请先在笔记库新建收藏夹。") }
                itemsIndexed(folderChoices, key = { _, folder -> folder.id }) { _, folder ->
                    com.justcolaboy.boardnote.ui.home.CatalogCheck(folder.name, folder.id in pickedFolders, !busyMarks) {
                        pickedFolders = if (folder.id in pickedFolders) pickedFolders - folder.id else pickedFolders + folder.id
                    }
                }
            }
        }, confirmButton = { Button(enabled = !busyMarks && folderChoices.isNotEmpty(), onClick = {
            updateMarks { repository.setFavoriteFolders(noteId, pickedFolders); favoritePicker = false }
        }) { Text("保存") } }, dismissButton = { TextButton(onClick = { favoritePicker = false }) { Text("取消") } })
    if (markList) AlertDialog(onDismissRequest = { markList = false }, title = { Text("正文标注") },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                if (marks.isEmpty()) item { Text("还没有标注。") }
                itemsIndexed(marks, key = { _, mark -> mark.id }) { _, mark ->
                    val location = indexed.firstOrNull { it.second.id == mark.id }?.first
                    Text(mark.anchor.quote)
                    if (mark.comment.isNotBlank()) Text(mark.comment)
                    if (location == null) Text("当前版本待核对", color = MaterialTheme.colorScheme.error)
                    Row {
                        if (location != null) TextButton(onClick = {
                            markList = false
                            marksScope.launch {
                                scroll.scrollToItem(fragments[location.fragment].paragraph + 1 +
                                    if (organized?.body?.any { it.repaired } == true) 1 else 0)
                            }
                        }) { Text("跳到原段") }
                        TextButton(onClick = {
                            editingMark = mark
                            markedFragment = fragments.getOrNull(location?.fragment ?: -1)
                                ?: ReadingFragment(mark.anchor.blockId, mark.anchor.quote, 0)
                            markList = false
                        }) { Text("编辑") }
                        TextButton(enabled = !busyMarks, onClick = {
                            updateMarks { repository.deleteReadingMark(noteId, mark.id) }
                        }) { Text("删除") }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { markList = false }) { Text("关闭") } })
    LazyColumn(state = scroll, contentPadding = PaddingValues(20.dp)) {
        item {
            TextButton(onClick = { markList = true }) { Text("正文标注 · ${marks.size}") }
            if (markError) {
                Text("标注操作失败。", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = { updateMarks {} }) { Text("重新加载标注") }
            }
        }
        if (organized?.body?.any { it.repaired } == true) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (showOriginal) "原始识别" else "整理后的正文",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = onToggleOriginal) {
                        Text(if (showOriginal) "查看整理稿" else stringResource(R.string.text_note_body_only))
                    }
                }
            }
        }
        itemsIndexed(paragraphs, key = { index, paragraph -> "${paragraph.blocks.first().source.id}:$index" }) { index, paragraph ->
            val top = if (index == 0) 18.dp else 0.dp
            val bottom = if (index == paragraphs.lastIndex) 18.dp else 0.dp
            val shape = RoundedCornerShape(top, top, bottom, bottom)
            run {
                val heading = paragraph.blocks.first().source.type == "title"
                Surface(shape = shape, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp,
                        vertical = if (heading) 8.dp else 4.dp)) {
                        Text(buildAnnotatedString {
                            fragmentsByParagraph[index].orEmpty().forEach { (fragmentIndex, fragment) ->
                                val start = length
                                withLink(LinkAnnotation.Clickable(fragment.blockId, linkInteractionListener = { onSource(fragment.blockId) })) {
                                    append(fragment.text)
                                }
                                marksByFragment[fragmentIndex].orEmpty().forEach { (range, mark) ->
                                    val style = if (mark.kind == "highlight") SpanStyle(background = highlight, color = ink)
                                        else SpanStyle(textDecoration = TextDecoration.Underline)
                                    addStyle(style, start + range.start, start + range.end)
                                }
                            }
                        }, style = if (heading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
                        ReviewLabel(paragraph.repaired, paragraph.needsReview)
                        fragmentsByParagraph[index].orEmpty().forEachIndexed { part, (_, fragment) ->
                            TextButton(onClick = { editingMark = null; markedFragment = fragment }) {
                                Text(if (paragraph.blocks.size == 1) "选择文字" else "选择第 ${part + 1} 段文字")
                            }
                        }
                    }
                }
            }
        }
        if (note.links.isNotEmpty()) {
            item {
                Text("板书关系", Modifier.padding(top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
                for (link in note.links) {
                    Surface(shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(bottom = 6.dp)) {
                        Column(Modifier.fillMaxWidth()) {
                            SourceText(link.from, false, onClick = { onSource(link.fromId) })
                            Text(if (link.arrow) "↓  指向" else "↕  关联", Modifier.padding(horizontal = 14.dp),
                                color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                            SourceText(link.to, false, onClick = { onSource(link.toId) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceText(text: String, needsReview: Boolean, heading: Boolean = false, repaired: Boolean = false, shape: Shape = MaterialTheme.shapes.medium, onClick: () -> Unit) {
    val label = stringResource(R.string.text_note_show_source)
    Surface(shape = shape, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().clip(shape).clickable(
            onClickLabel = label, onClick = onClick
        ).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center) {
            Text(text, style = if (heading) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
            ReviewLabel(repaired, needsReview)
        }
    }
}

@Composable
private fun ReviewLabel(repaired: Boolean, needsReview: Boolean) {
    if (repaired) Text("AI 修订 · 点文字核对原图", style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.primary)
    else if (needsReview) Text(stringResource(R.string.result_needs_review), style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.tertiary)
}

@Composable
private fun ExportOption(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Outlined.Description, null, tint = MaterialTheme.colorScheme.primary)
            Text(label)
        }
    }
}
