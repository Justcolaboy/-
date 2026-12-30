package com.justcolaboy.boardnote.ui.result

import androidx.compose.material3.Button

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.FitScreen
import androidx.compose.material.icons.outlined.Photo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.R
import androidx.activity.compose.BackHandler
import com.justcolaboy.boardnote.data.BoardLink
import com.justcolaboy.boardnote.data.lessonEvidence
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.suspiciousLength
import com.justcolaboy.boardnote.data.searchLessonEvidence
import com.justcolaboy.boardnote.data.searchMaterialEvidence
import com.justcolaboy.boardnote.data.MaterialEvidence
import com.justcolaboy.boardnote.ui.home.MaterialViewer
import com.justcolaboy.boardnote.data.displayTitle
import com.justcolaboy.boardnote.data.LinkAction
import com.justcolaboy.boardnote.data.links
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.NoteRecord
import com.justcolaboy.boardnote.data.validateResultBinding
import com.justcolaboy.boardnote.data.model.ContentBlock
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.ui.components.ZoomableSourceImage
import com.justcolaboy.boardnote.util.ImageLoader
import com.justcolaboy.boardnote.util.LoadedImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResultScreen(
    noteId: String,
    repository: NoteRepository,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onTextNote: (() -> Unit)? = null,
    onStudy: (() -> Unit)? = null,
    focusBlockId: String? = null,
    onFocusHandled: () -> Unit = {},
    onEvidenceSource: (String, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val saveFailed = stringResource(R.string.result_review_save_failed)
    val retry = stringResource(R.string.result_review_retry)
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var document by remember(noteId) { mutableStateOf<ResultDocument?>(null) }
    var image by remember(noteId) { mutableStateOf<LoadedImage?>(null) }
    var selectedId by rememberSaveable(noteId) { mutableStateOf<String?>(null) }
    var focusRequest by remember(noteId) { mutableIntStateOf(0) }
    var resetRequest by remember(noteId) { mutableIntStateOf(0) }
    var onlyPending by rememberSaveable(noteId) { mutableStateOf(false) }
    var editingId by rememberSaveable(noteId) { mutableStateOf<String?>(null) }
    var editSaveFailed by remember(noteId) { mutableStateOf(false) }
    var loadError by remember(noteId) { mutableStateOf<String?>(null) }
    var noteRecord by remember(noteId) { mutableStateOf<NoteRecord?>(null) }
    var saving by remember(noteId) { mutableStateOf(false) }
    var formulaBlockId by remember(noteId) { mutableStateOf<String?>(null) }
    val localOcr = remember(context) { PpOcrExecutor(context) }
    var retryBlock by remember(noteId) { mutableStateOf<ContentBlock?>(null) }
    var candidate by remember(noteId) { mutableStateOf<String?>(null) }
    var retryError by remember(noteId) { mutableStateOf(false) }
    var candidateSaveError by remember(noteId) { mutableStateOf(false) }
    var recognizingBlock by remember(noteId) { mutableStateOf(false) }
    var recognitionJob by remember(noteId) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var drawingBlock by rememberSaveable(noteId) { mutableStateOf(false) }
    var drawnRegion by rememberSaveable(noteId) { mutableStateOf<FloatArray?>(null) }
    var changingTypeId by rememberSaveable(noteId) { mutableStateOf<String?>(null) }
    var structureSaveFailed by remember(noteId) { mutableStateOf(false) }

    var relationMode by rememberSaveable(noteId) { mutableStateOf(false) }
    var adding by rememberSaveable(noteId) { mutableStateOf(false) }
    var start by rememberSaveable(noteId) { mutableStateOf<String?>(null) }
    var scanning by remember(noteId) { mutableStateOf(true) }
    var asking by remember(noteId) { mutableStateOf<String?>(null) }
    var keyword by remember(asking) { mutableStateOf("") }
    var searchKeyword by remember(asking) { mutableStateOf<String?>(null) }
    var searchVersion by remember(asking) { mutableIntStateOf(0) }
    var searchResults by remember(asking) { mutableStateOf<List<com.justcolaboy.boardnote.data.Evidence>?>(null) }
    var materialResults by remember(asking) { mutableStateOf(emptyList<MaterialEvidence>()) }
    var materialTarget by remember { mutableStateOf<MaterialEvidence?>(null) }
    LaunchedEffect(asking, searchKeyword, searchVersion) {
        val query = searchKeyword ?: return@LaunchedEffect
        searchResults = try { repository.searchLessonEvidence(noteId, query) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        materialResults = try { repository.searchMaterialEvidence(noteId, query) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
    }
    var manualPages by remember(asking) { mutableStateOf(false) }
    var lessonPages by remember(asking) { mutableStateOf<List<NoteRecord>>(emptyList()) }
    var evidence by remember(asking) { mutableStateOf<List<com.justcolaboy.boardnote.data.Evidence>?>(null) }
    LaunchedEffect(asking) {
        val id = asking ?: return@LaunchedEffect
        evidence = try { repository.lessonEvidence(noteId, id) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
        lessonPages = try { repository.lessonsForNote(noteId).filter { it.id != noteId } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { emptyList() }
    }

    fun leaveRelations() {
        if (adding) adding = false else relationMode = false
        start = null
    }
    BackHandler(relationMode) { leaveRelations() }
    BackHandler(drawingBlock) { drawingBlock = false }

    LaunchedEffect(noteId) {
        try {
            val note = withContext(Dispatchers.IO) { repository.get(noteId) } ?: error("笔记不存在")
            noteRecord = note
            val result = repository.result(note) ?: error("草稿还没有识别结果")
            document = result
            val uri = repository.imageUri(note)
            val loaded = withContext(Dispatchers.IO) { ImageLoader.load(context, uri) } ?: error("原图读取失败")
            validateResultBinding(note, result, loaded.originalWidth, loaded.originalHeight)
            image = loaded
            try {
                document = repository.discoverLinks(note, loaded)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { scope.launch { snackbarHostState.showSnackbar("未能检测连线，仍可手动添加关系") } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { loadError = e.message ?: "笔记加载失败" }
        finally { scanning = false }
    }

    val blocks = document?.blocks.orEmpty()
    val visibleBlocks = if (onlyPending) blocks.filter { it.status == "needs_review" } else blocks
    LaunchedEffect(visibleBlocks, selectedId) {
        if (document == null) return@LaunchedEffect
        val index = visibleBlocks.indexOfFirst { it.id == selectedId }
        if (index >= 0) {
            listState.animateScrollToItem(index)
        } else {
            selectedId = visibleBlocks.firstOrNull()?.id
        }
    }

    fun selectBlock(id: String) {
        if (onlyPending && visibleBlocks.none { it.id == id }) onlyPending = false
        selectedId = id
    }

    LaunchedEffect(focusBlockId, document) {
        val id = focusBlockId ?: return@LaunchedEffect
        val result = document ?: return@LaunchedEffect
        if (result.blocks.any { it.id == id }) {
            selectBlock(id)
            focusRequest++
        }
        onFocusHandled()
    }

    fun editLink(action: LinkAction, link: BoardLink) {
        if (saving || scanning) return
        saving = true
        scope.launch {
            try {
                document = repository.changeLink(noteId, action, link)
                noteRecord = noteRecord?.copy(status = "complete")
                adding = false
                start = null
                resetRequest++
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { scope.launch { snackbarHostState.showSnackbar("关系保存失败，请重试") } }
            finally { saving = false }
        }
    }

    fun pick(id: String) {
        selectBlock(id)
        if (relationMode && adding && start == null) start = id
    }

    fun saveReview(blockId: String, text: List<String>? = null) {
        if (saving) return
        saving = true
        editSaveFailed = false
        scope.launch {
            var failed = false
            try {
                document = repository.saveBlockReview(noteId, blockId, text)
                noteRecord = noteRecord?.copy(status = "complete")
                editingId = null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
                editSaveFailed = text != null
            } finally {
                saving = false
            }
            if (failed && text == null &&
                snackbarHostState.showSnackbar(saveFailed, actionLabel = retry) == SnackbarResult.ActionPerformed
            ) {
                saveReview(blockId)
            }
        }
    }

    fun saveStructure(
        change: suspend () -> ResultDocument,
        onSuccess: (ResultDocument) -> Unit = {}
    ) {
        if (saving || scanning) return
        saving = true
        structureSaveFailed = false
        scope.launch {
            try {
                val updated = change()
                document = updated
                noteRecord = noteRecord?.copy(status = "complete")
                onSuccess(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                structureSaveFailed = true
                if (drawnRegion == null && changingTypeId == null) {
                    scope.launch { snackbarHostState.showSnackbar(saveFailed) }
                }
            } finally {
                saving = false
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        stringResource(
                            R.string.result_title
                        )
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        when {
                            drawingBlock -> drawingBlock = false
                            relationMode -> leaveRelations()
                            else -> onBack()
                        }
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.common_back)
                        )
                    }
                },
                actions = {
                    if (onTextNote != null) {
                        TextButton(onClick = onTextNote, enabled = !saving && !scanning && !drawingBlock && document != null) {
                            Text(stringResource(R.string.text_note_title))
                        }
                    }
                    if (onStudy != null && document != null && !saving && !scanning && !drawingBlock) {
                        TextButton(onClick = onStudy) { Text("AI 讲解") }
                    }
                    if (noteRecord?.sample == true && noteRecord?.status != "complete") TextButton(
                        enabled = !saving && image != null && document != null,
                        onClick = {
                            val note = noteRecord ?: return@TextButton
                            saving = true
                            scope.launch {
                                runCatching { repository.saveSample(note.id, note.quad) }
                                    .onSuccess { onSaved() }
                                    .onFailure { snackbarHostState.showSnackbar("保存失败，请重试") }
                                saving = false
                            }
                        }
                    ) {
                        Text(if (saving) "正在保存" else "保存示例")
                    }
                }
            )
        }
    ) { innerPadding ->
        val result = document
        if (result == null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                if (loadError == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator()
                        Text(stringResource(R.string.result_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else Text(requireNotNull(loadError))
            }
        } else {
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                SourcePane(image, result.blocks, selectedId, focusRequest, resetRequest, loadError != null,
                    ::pick, { resetRequest++ }, modifier,
                    onRegionDrawn = if (drawingBlock) { rect ->
                        drawnRegion = floatArrayOf(rect.left, rect.top, rect.right, rect.bottom)
                        drawingBlock = false
                        structureSaveFailed = false
                    } else null)
            }
            val content: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.result_note), style = MaterialTheme.typography.titleLarge)
                            Text(stringResource(R.string.result_block_count, result.blocks.size),
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!relationMode) TextButton(
                            enabled = image != null && !saving && !scanning,
                            onClick = { drawingBlock = !drawingBlock }
                        ) {
                            Text(stringResource(if (drawingBlock) R.string.result_cancel_box else R.string.result_add_box))
                        }
                        if (!drawingBlock) {
                            TextButton(enabled = !saving && !scanning, onClick = {
                                relationMode = !relationMode
                                adding = false
                                start = null
                                onlyPending = false
                                resetRequest++
                            }) {
                                Text(if (scanning) "检测中" else if (relationMode) "返回文字" else "关系 " + result.links().size)
                            }
                            if (!relationMode) FilterChip(
                                selected = onlyPending,
                                onClick = { onlyPending = !onlyPending },
                                label = { Text(stringResource(R.string.result_review_count, result.review.needsReview)) }
                            )
                        }
                    }
                    if (drawingBlock) {
                        Text(stringResource(R.string.result_draw_box), Modifier.padding(14.dp))
                    } else if (relationMode) {
                        RelationPanel(blocks, result.links(), selectedId, adding, start, saving || scanning,
                            onAdd = { adding = it; start = null; resetRequest++ },
                            onPick = ::pick,
                            onLocate = { selectBlock(it); focusRequest++ },
                            onEdit = ::editLink)
                    } else {
                        if (onlyPending && visibleBlocks.isEmpty()) {
                            Text(stringResource(R.string.result_review_empty), Modifier.padding(14.dp))
                        }
                        LazyColumn(
                            state = listState, modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(visibleBlocks, key = { it.id }) { block ->
                                val canEdit = block.id == selectedId && !saving && !scanning
                                BlockCard(
                                    block = block,
                                    selected = block.id == selectedId,
                                    onClick = { selectBlock(block.id); focusRequest++ },
                                    onEdit = if (canEdit && block.editableText.isNotEmpty()) {
                                        { editSaveFailed = false; editingId = block.id }
                                    } else null,
                                    onReRecognize = if (canEdit && block.type == "text" && block.polygon.size == 4) {
                                        { candidate = null; retryError = false; retryBlock = block }
                                    } else null,
                                    onConfirm = if (canEdit && block.status == "needs_review") {
                                        { saveReview(block.id) }
                                    } else null,
                                    onChangeType = if (canEdit) {
                                        { structureSaveFailed = false; changingTypeId = block.id }
                                    } else null,
                                    onMoveUp = if (canEdit && !onlyPending && blocks.firstOrNull()?.id != block.id) {
                                        { saveStructure({ repository.moveContentBlock(noteId, block.id, -1) }) }
                                    } else null,
                                    onMoveDown = if (canEdit && !onlyPending && blocks.lastOrNull()?.id != block.id) {
                                        { saveStructure({ repository.moveContentBlock(noteId, block.id, 1) }) }
                                    } else null
                                )
                                if (canEdit && image != null && block.polygon.size == 4 &&
                                    block.polygon.all { it.size >= 2 && it.take(2).all(Float::isFinite) }) {
                                    TextButton(onClick = { formulaBlockId = block.id }) { Text("公式校对") }
                                }
                                if (block.id == selectedId && block.reviewedFormula != null) {
                                    FormulaTypeset(block.reviewedFormula.latex)
                                }
                                if (block.id == selectedId && (block.type in setOf("formula", "diagram", "table") || block.relations.isNotEmpty() || result.links().any { it.edge.to == block.id })) {
                                    TextButton(onClick = { asking = block.id }) { Text("这一步为什么") }
                                }
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 12.dp)) {
                if (maxWidth >= 700.dp || maxWidth >= 540.dp && maxHeight < 440.dp) {
                    Row(Modifier.fillMaxSize().padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        preview(Modifier.weight(1.15f).fillMaxSize())
                        content(Modifier.weight(1f).fillMaxSize())
                    }
                } else {
                    var fraction by rememberSaveable { mutableFloatStateOf(.42f) }
                    val height = maxHeight
                    val heightPx = with(LocalDensity.current) { height.toPx() }.coerceAtLeast(1f)
                    Column(Modifier.fillMaxSize()) {
                        preview(Modifier.fillMaxWidth().height(height * fraction))
                        Box(
                            Modifier.fillMaxWidth().height(26.dp)
                                .semantics { contentDescription = "拖动调整原图区域" }
                                .pointerInput(heightPx) {
                                    detectVerticalDragGestures { change, amount ->
                                        change.consume()
                                        fraction = (fraction + amount / heightPx).coerceIn(.24f, .64f)
                                    }
                                }, contentAlignment = Alignment.Center
                        ) {
                            Surface(Modifier.width(34.dp).height(4.dp), shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.outlineVariant) {}
                        }
                        content(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }
    }

    asking?.let {
        AlertDialog(onDismissRequest = { asking = null }, title = { Text("这一步为什么") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(keyword, { keyword = it.take(80) }, singleLine = true,
                    label = { Text("本课程原文关键词") })
                TextButton(enabled = keyword.trim().length >= 2, onClick = {
                    searchResults = null
                    searchKeyword = keyword.trim()
                    searchVersion++
                }) { Text("查找已核对原文") }
                searchResults?.let { matches ->
                    if (matches.isEmpty() && materialResults.isEmpty()) Text("没有找到可用原文，请换关键词或手选前页。")
                    else {
                        Text("可能相关的原文，请核对推导依据。")
                        matches.forEach { item ->
                            TextButton(onClick = {
                                if (item.noteId == noteId) {
                                    onlyPending = false
                                    selectBlock(item.blockId)
                                    focusRequest++
                                } else onEvidenceSource(item.noteId, item.blockId)
                                asking = null
                            }) { Text("${item.title} · ${item.text.take(100)}") }
                        }
                        materialResults.forEach { item ->
                            TextButton(onClick = { materialTarget = item; asking = null }) {
                                Text("课件 · ${item.material.name} · 第 ${item.page.number} 页/张")
                            }
                        }
                    }
                }
                val edges = document?.links().orEmpty().filter {
                    it.edge.status in setOf("confirmed", "manual") && (it.from == asking || it.edge.to == asking)
                }
                if (edges.isNotEmpty()) {
                    Text("已确认或手动添加的板书关系，请查看对应原图。")
                    edges.forEach { link ->
                        val target = if (link.from == asking) link.edge.to else link.from
                        TextButton(onClick = {
                            onlyPending = false
                            selectBlock(target)
                            focusRequest++
                            asking = null
                        }) { Text(if (link.from == asking) "查看下游块 · $target" else "查看上游块 · $target") }
                    }
                }
                when {
                    evidence == null -> CircularProgressIndicator()
                    evidence!!.isEmpty() -> Text("原文依据不足。请核对本页，手动选择本课程其他板书或补拍。")
                    else -> {
                        Text("可能相关的原文，请对照核实。相似文字仍不足以证明推导关系。")
                        evidence!!.forEach { item ->
                            TextButton(onClick = {
                                if (item.noteId == noteId) {
                                    onlyPending = false
                                    selectBlock(item.blockId)
                                    focusRequest++
                                } else onEvidenceSource(item.noteId, item.blockId)
                                asking = null
                            }) { Text("${item.title} · ${item.text.take(100)}") }
                        }
                    }
                }
                if (lessonPages.isNotEmpty()) {
                    TextButton(onClick = { manualPages = !manualPages }) { Text("手动选择课程板书") }
                    if (manualPages) lessonPages.forEach { page ->
                        TextButton(onClick = {
                            onEvidenceSource(page.id, "")
                            asking = null
                        }) { Text(page.displayTitle(null)) }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { asking = null }) { Text("关闭") } })
    }
    materialTarget?.let { com.justcolaboy.boardnote.ui.home.MaterialViewer(repository, it.material, it.page.number) { materialTarget = null } }
    val formulaBlock = blocks.firstOrNull { it.id == formulaBlockId }
    val formulaImage = image
    val formulaNote = noteRecord
    if (formulaBlock != null && formulaImage != null && formulaNote != null) {
        FormulaReviewDialog(
            block = formulaBlock,
            image = formulaImage,
            onClose = { formulaBlockId = null },
            onRecognize = { selected ->
                val uri = repository.imageUri(formulaNote)
                withContext(Dispatchers.Default) { localOcr.recognizeBlock(uri, selected) }
            },
            onSave = { latex, polygon ->
                document = repository.saveFormula(noteId, formulaBlock.id, latex, polygon)
            }
        )
    }
    retryBlock?.let { block ->
        AlertDialog(
            onDismissRequest = { if (!recognizingBlock && !saving) retryBlock = null },
            title = { Text("局部重识别") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("当前文字", style = MaterialTheme.typography.titleSmall)
                    Text(block.editableText.joinToString("\n").ifBlank { "（空）" })
                    if (recognizingBlock) CircularProgressIndicator()
                    if (retryError) Text("未得到可用候选，原文字已保留。请重试或手动修改。", color = MaterialTheme.colorScheme.error)
                    if (candidateSaveError) Text("候选保存失败，原文字已保留。请重试保存或重新识别。", color = MaterialTheme.colorScheme.error)
                    candidate?.let {
                        Text("候选文字", style = MaterialTheme.typography.titleSmall)
                        Text(it)
                        if (block.editableText.size > 1 && it.lines().size != block.editableText.size) {
                            Text("候选行数与原块的行数不同，请取消后手动编辑各行。",
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                val compatible = candidate?.let { block.editableText.size == 1 || it.lines().size == block.editableText.size } ?: true
                if (!compatible) TextButton(onClick = { candidate = null; candidateSaveError = false }) { Text("重新识别") }
                Button(enabled = !recognizingBlock && !saving && compatible, onClick = {
                    val text = candidate
                    if (text != null) {
                        saving = true
                        candidateSaveError = false
                        scope.launch {
                            try {
                                val lines = if (block.editableText.size == 1) listOf(text) else text.lines()
                                require(lines.size == block.editableText.size)
                                document = repository.saveBlockReview(noteId, block.id, lines)
                                retryBlock = null
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { candidateSaveError = true }
                            finally { saving = false }
                        }
                    } else {
                        val note = noteRecord ?: return@Button
                        recognizingBlock = true
                        retryError = false
                        candidateSaveError = false
                        recognitionJob = scope.launch {
                            try {
                                val uri = repository.imageUri(note)
                                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                                    localOcr.recognizeBlock(uri, block)
                                }
                                if (result.isBlank()) retryError = true else candidate = result
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { retryError = true }
                            finally { recognizingBlock = false }
                        }
                    }
                }) { Text(if (candidate == null) "识别此块" else "采用候选") }
            },
            dismissButton = { TextButton(enabled = !saving, onClick = {
                recognitionJob?.cancel()
                retryBlock = null
            }) { Text("取消") } }
        )
    }
    blocks.firstOrNull { it.id == editingId }?.let { block ->
        EditBlockDialog(
            block = block,
            saving = saving,
            saveFailed = editSaveFailed,
            onDismiss = { if (!saving) editingId = null },
            onSave = { saveReview(block.id, it) }
        )
    }
    blocks.firstOrNull { it.id == changingTypeId }?.let { block ->
        BlockTypeDialog(
            currentType = block.type,
            saving = saving,
            saveFailed = structureSaveFailed,
            onDismiss = { if (!saving) changingTypeId = null },
            onSave = { type, _ ->
                saveStructure({ repository.changeContentBlockType(noteId, block.id, type) }) {
                    changingTypeId = null
                }
            }
        )
    }
    val source = image
    val region = drawnRegion
    if (source != null && region != null) {
        BlockTypeDialog(
            currentType = null,
            saving = saving,
            saveFailed = structureSaveFailed,
            onDismiss = { if (!saving) drawnRegion = null },
            onSave = { type, text ->
                val left = region[0].coerceIn(0f, 1f) * source.originalWidth
                val top = region[1].coerceIn(0f, 1f) * source.originalHeight
                val right = region[2].coerceIn(0f, 1f) * source.originalWidth
                val bottom = region[3].coerceIn(0f, 1f) * source.originalHeight
                val polygon = listOf(listOf(left, top), listOf(right, top), listOf(right, bottom), listOf(left, bottom))
                saveStructure({ repository.addContentBlock(noteId, type, polygon, text) }) { updated ->
                    drawnRegion = null
                    onlyPending = false
                    updated.blocks.lastOrNull()?.let {
                        selectBlock(it.id)
                        focusRequest++
                    }
                }
            }
        )
    }
}

@Composable
private fun SourcePane(
    image: LoadedImage?, blocks: List<ContentBlock>, selectedId: String?,
    focusRequest: Int, resetRequest: Int, imageFailed: Boolean,
    onBlockTap: (String) -> Unit, onReset: () -> Unit, modifier: Modifier,
    onRegionDrawn: ((Rect) -> Unit)? = null
) {
    Box(modifier.clip(MaterialTheme.shapes.large).background(Color(0xFF131A22))) {
        if (image != null) {
            ZoomableSourceImage(image.bitmap, image.displayScale, blocks, selectedId, onBlockTap,
                Modifier.fillMaxSize().testTag("manual-block-source"), focusRequest, resetRequest, onRegionDrawn)
            Surface(
                Modifier.align(Alignment.TopStart).padding(10.dp),
                shape = MaterialTheme.shapes.small, color = Color(0xD91B2430), contentColor = Color.White
            ) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Photo, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.result_source), style = MaterialTheme.typography.labelLarge)
                }
            }
            Surface(Modifier.align(Alignment.BottomEnd).padding(10.dp), shape = MaterialTheme.shapes.medium,
                color = Color(0xD91B2430), contentColor = Color.White) {
                IconButton(onClick = onReset) { Icon(Icons.Outlined.FitScreen, stringResource(R.string.result_source_hint)) }
            }
        } else if (imageFailed) {
            Text(stringResource(R.string.result_image_failed), Modifier.align(Alignment.Center), color = Color.White)
        } else {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color(0xFFB5F5FF))
        }
    }
}

@Composable
private fun EditBlockDialog(
    block: ContentBlock,
    saving: Boolean,
    saveFailed: Boolean,
    onDismiss: () -> Unit,
    onSave: (List<String>) -> Unit
) {
    var text by rememberSaveable(
        block.id,
        stateSaver = listSaver<List<String>, String>(save = { it }, restore = { it })
    ) { mutableStateOf(block.editableText) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.result_edit_text)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                text.forEachIndexed { index, line ->
                    OutlinedTextField(
                        value = line,
                        onValueChange = { value -> text = text.mapIndexed { i, old -> if (i == index) value else old } },
                        label = { Text(stringResource(R.string.result_edit_line, index + 1)) },
                        enabled = !saving,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (block.lines.any { it.humanText != null }) {
                    Text("原始识别", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(block.lines.joinToString("\n") { it.machineText },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (saveFailed) {
                    Text(stringResource(R.string.result_review_save_failed), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = !saving && text.any { it.isNotBlank() }) {
                Text(stringResource(when {
                    saving -> R.string.result_review_saving
                    saveFailed -> R.string.result_review_retry
                    else -> R.string.result_edit_save
                }))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.result_edit_cancel)) }
        }
    )
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun BlockTypeDialog(
    currentType: String?,
    saving: Boolean,
    saveFailed: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit
) {
    var type by rememberSaveable(currentType) { mutableStateOf(currentType ?: "text") }
    var text by rememberSaveable { mutableStateOf("") }
    val addingBlock = currentType == null
    val requiresText = type in listOf("text", "title", "note")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (addingBlock) R.string.result_add_block else R.string.result_change_type)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in listOf("text", "title", "note", "formula", "diagram", "table")) {
                        FilterChip(
                            selected = type == option,
                            enabled = !saving,
                            onClick = { type = option },
                            modifier = Modifier.testTag("block-type-$option"),
                            label = { Text(stringResource(blockTypeLabel(option))) }
                        )
                    }
                }
                if (addingBlock) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        enabled = !saving,
                        label = { Text(stringResource(if (requiresText) R.string.result_block_text else R.string.result_block_optional_text)) },
                        modifier = Modifier.fillMaxWidth().testTag("manual-block-text")
                    )
                }
                if (saveFailed) {
                    Text(stringResource(R.string.result_review_save_failed), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(type, text.trim().takeIf { addingBlock && it.isNotEmpty() }) },
                enabled = !saving && if (addingBlock) !requiresText || text.isNotBlank() else type != currentType
            ) {
                Text(stringResource(if (saving) R.string.result_review_saving else R.string.result_save_block))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.result_edit_cancel)) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BlockCard(
    block: ContentBlock,
    selected: Boolean,
    onClick: () -> Unit,
    onEdit: (() -> Unit)?,
    onReRecognize: (() -> Unit)?,
    onConfirm: (() -> Unit)?,
    onChangeType: (() -> Unit)?,
    onMoveUp: (() -> Unit)?,
    onMoveDown: (() -> Unit)?
) {
    var menuOpen by remember { mutableStateOf(false) }
    val border = if (selected) {
        BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        border = border,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TypeBadge(block.type)
                Text(
                    text = stringResource(
                        R.string.result_confidence,
                        (block.confidence * 100).roundToInt()
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (block.status == "needs_review") {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.result_needs_review),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                } else if (block.status == "confirmed") {
                    Text(stringResource(R.string.result_confirmed), style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.weight(1f))
                if (block.relations.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.result_relation_count, block.relations.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            if (block.suspiciousLength()) {
                Text("内容可能未识全，可局部重识别或手动核对。",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(progress = { block.confidence.coerceIn(0f, 1f) },
                modifier = Modifier.width(80.dp).height(3.dp).clip(MaterialTheme.shapes.small),
                color = if (block.status == "needs_review") MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(10.dp))
            when (block.type) {
                "formula" -> {
                    Text(
                        text = block.text ?: stringResource(R.string.result_formula),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic
                        )
                    )
                }

                "diagram", "table" -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.shapes.small
                            ).padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Photo, null, Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = "查看原图区域",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!block.text.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = block.text,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                else -> {
                    val emptyLine = stringResource(R.string.result_empty_line)
                    val text = block.lines.joinToString("\n") { it.displayText }
                        .ifBlank { block.text.orEmpty() }
                    Text(
                        text = text.ifBlank { emptyLine },
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
            if (onEdit != null || onConfirm != null || onChangeType != null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    onEdit?.let { TextButton(onClick = it) { Text(stringResource(R.string.result_edit_text)) } }
                    onReRecognize?.let { TextButton(onClick = it) { Text("局部重识别") } }
                    onConfirm?.let { TextButton(onClick = it) { Text(stringResource(R.string.result_confirm_current)) } }
                    if (onChangeType != null) {
                        Box {
                            TextButton(onClick = { menuOpen = true }) { Text(stringResource(R.string.result_adjust_block)) }
                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.result_change_type)) },
                                    onClick = { menuOpen = false; onChangeType() }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.result_move_up)) },
                                    enabled = onMoveUp != null,
                                    onClick = { menuOpen = false; onMoveUp?.invoke() }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.result_move_down)) },
                                    enabled = onMoveDown != null,
                                    onClick = { menuOpen = false; onMoveDown?.invoke() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeBadge(type: String) {
    val color = when (type) {
        "title" -> MaterialTheme.colorScheme.primary
        "formula" -> MaterialTheme.colorScheme.tertiary
        "diagram", "table" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Text(
            text = stringResource(blockTypeLabel(type)),
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun blockTypeLabel(type: String) = when (type) {
    "title" -> R.string.result_title_block
    "formula" -> R.string.result_formula
    "diagram" -> R.string.result_diagram
    "table" -> R.string.result_table
    "note" -> R.string.result_note_block
    else -> R.string.result_text_block
}

