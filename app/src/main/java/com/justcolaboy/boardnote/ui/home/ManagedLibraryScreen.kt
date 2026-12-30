package com.justcolaboy.boardnote.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.justcolaboy.boardnote.ui.NoteShareDialog

private sealed interface LibraryDialog {
    data class Rename(val note: NoteRecord) : LibraryDialog
    data object Create : LibraryDialog
    data class RenameCourse(val course: NoteCourse) : LibraryDialog
    data class DeleteCourse(val course: NoteCourse) : LibraryDialog
    data class Move(val ids: Set<String>) : LibraryDialog
    data class EditChapter(val course: Long, val chapter: LibraryChapter? = null) : LibraryDialog
    data class DeleteChapter(val chapter: LibraryChapter) : LibraryDialog
    data class EditFolder(val folder: FavoriteFolder? = null) : LibraryDialog
    data class DeleteFolder(val folder: FavoriteFolder) : LibraryDialog
    data class NoteFolders(val id: String, val selected: Set<Long>) : LibraryDialog
    data class MoveMaterial(val material: LessonMaterial, val course: Long) : LibraryDialog
    data class Trash(val ids: Set<String>) : LibraryDialog
    data class EmptyTrash(val snapshot: List<TrashEntry>) : LibraryDialog
    data class PermanentlyDelete(val snapshot: List<TrashEntry>, val title: String? = null) : LibraryDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(repository: NoteRepository, refreshKey: String?, onOpen: (NoteRecord) -> Unit, topLevel: Boolean = false, sectionPreferencesName: String = "library_sections", onBack: () -> Unit, onPublish: (String) -> Unit = {}, onPractice: ((Long, Long?) -> Unit)? = null, onFramework: ((Long, Long?) -> Unit)? = null) {
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    var query by rememberSaveable { mutableStateOf("") }
    var section by rememberSaveable { mutableLongStateOf(SECTION_ALL) }
    val preferences = remember(context, sectionPreferencesName) {
        context.getSharedPreferences(sectionPreferencesName, android.content.Context.MODE_PRIVATE)
    }
    var pendingCourse by remember { mutableStateOf<Long?>(null) }
    var recent by remember {
        mutableStateOf(preferences.getString("recent", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() })
    }
    val sectionScroll = rememberLazyListState()
    var trash by rememberSaveable { mutableStateOf(false) }
    var managingCourses by rememberSaveable { mutableStateOf(false) }
    var order by rememberSaveable { mutableStateOf(LibraryOrder.MODIFIED) }
    var revision by remember { mutableIntStateOf(0) }
    var selecting by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf(emptySet<String>()) }
    var busy by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<LibraryDialog?>(null) }
    var shareId by remember { mutableStateOf<String?>(null) }
    var creatingDestination by remember { mutableStateOf(false) }
    var newDestinationName by remember { mutableStateOf("") }
    var destinationError by remember { mutableStateOf(false) }
    var newestDestination by remember { mutableStateOf<Long?>(null) }
    var cleanupPending by remember { mutableStateOf(false) }
    var expandedCourses by rememberSaveable { mutableStateOf(arrayListOf<Long>()) }
    var collapsedSelectedCourses by rememberSaveable { mutableStateOf(arrayListOf<Long>()) }
    var collapsedChapters by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var folderFilter by rememberSaveable { mutableStateOf<Long?>(null) }
    var managingFolders by rememberSaveable { mutableStateOf(false) }
    var materialView by remember { mutableStateOf<LessonMaterial?>(null) }
    var materialCourse by remember { mutableStateOf<NoteCourse?>(null) }
    var destinationCourse by remember { mutableStateOf<Long?>(null) }
    var archiveExport by remember { mutableStateOf<Pair<Long?, Long?>?>(null) }
    var importing by remember { mutableStateOf(false) }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            scope.launch {
                try {
                    val created = importCourseZip(context, repository, uri)
                    pendingCourse = created
                    revision++
                    launch { snackbar.showSnackbar("已导入为独立课程。未附原图的笔记可阅读正文。") }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { launch { snackbar.showSnackbar("导入失败，请检查 ZIP 格式、附件及大小。") } }
                finally { importing = false }
            }
        }
    }

    LaunchedEffect(repository, trash) {
        if (trash) {
            try {
                cleanupPending = repository.retryFileCleanup() > 0
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                cleanupPending = true
            }
        }
    }

    fun resetSelection() {
        selecting = false
        deleting = false
        selection = emptySet()
    }
    fun selectSection(id: Long, rememberClick: Boolean = true) {
        if (id != section) {
            section = id
            query = ""
            resetSelection()
            focusManager.clearFocus()
        }
        if (rememberClick && id >= SECTION_UNCLASSIFIED) {
            val updatedRecent = (listOf(id) + recent).distinct()
            recent = updatedRecent
            preferences.edit().putString("recent", recent.joinToString(",")).apply()
        }
    }
    fun toggle(id: String) {
        selection = if (id in selection) selection - id else selection + id
    }
    fun switchTrash() {
        resetSelection()
        query = ""
        trash = !trash
    }
    fun leave() {
        when {
            selecting -> resetSelection()
            managingCourses -> managingCourses = false
            managingFolders -> managingFolders = false
            trash -> switchTrash()
            else -> onBack()
        }
    }
    BackHandler(selecting || trash || managingCourses || managingFolders) { leave() }

    fun update(keepDialog: Boolean = false, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
                if (!keepDialog) dialog = null
                resetSelection()
                revision++
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                launch { snackbar.showSnackbar("操作未保存，请检查名称或重试。") }
            } finally {
                busy = false
            }
        }
    }

    fun confirmNoteDeletion(note: NoteRecord, title: String) {
        val time = note.trashedAt ?: return
        dialog = LibraryDialog.PermanentlyDelete(listOf(TrashEntry(note.id, time)), title)
    }

    val library by produceState<Result<Pair<List<NoteCourse>, List<NoteRecord>>>?>(null, repository,
        listOf(refreshKey, revision, trash)) {
        value = try {
            Result.success(repository.courses() to repository.list(trash))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    val courses = library?.getOrNull()?.first.orEmpty()
    val notes = library?.getOrNull()?.second.orEmpty()
    val catalog by produceState<Result<Triple<List<LibraryChapter>, List<FavoriteFolder>, Map<String, Set<Long>>>>?>(
        null, repository, listOf(refreshKey, revision)
    ) {
        value = try { Result.success(Triple(repository.chapters(), repository.favoriteFolders(), repository.folderMemberships())) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }
    val chapters = catalog?.getOrNull()?.first.orEmpty()
    val folders = catalog?.getOrNull()?.second.orEmpty()
    val memberships = catalog?.getOrNull()?.third.orEmpty()
    val tree = !trash && (section == SECTION_ALL || section > 0)
    val visibleCourses = if (section > 0) courses.filter { it.id == section } else courses
    val materialByCourse by produceState(emptyMap<Long, List<LessonMaterial>>(), repository,
        listOf(visibleCourses, expandedCourses, section, query, revision, refreshKey, tree)) {
        value = emptyMap()
        if (tree) {
            for (course in visibleCourses.filter { it.id in expandedCourses || section > 0 || query.isNotBlank() }) {
                try { value = value + (course.id to repository.courseMaterials(course.id)) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { launch { snackbar.showSnackbar("课程资料加载失败，可刷新重试。") } }
            }
        }
    }
    val sections = remember(courses, recent) { orderedLibrarySections(courses, recent) }
    LaunchedEffect(courses, section, sections, pendingCourse, trash) {
        val created = pendingCourse
        if (created != null && courses.any { it.id == created }) {
            pendingCourse = null
            selectSection(created)
        } else if (section !in sections && library?.isSuccess == true) {
            selectSection(SECTION_ALL, false)
        } else {
            val index = sections.indexOf(section)
            if (!trash && index >= 0) sectionScroll.scrollToItem(if (index <= 2) 0 else index)
        }
    }
    val filtered = remember(notes, order, section, trash, folderFilter, memberships) {
        val scoped = when {
            trash -> notes.filter { it.trashedAt != null }
            section == SECTION_FAVORITES -> favoriteSectionNotes(notes, memberships, folderFilter)
            else -> librarySectionNotes(notes, section)
        }
        sortLibrary(scoped, order, trash)
    }
    val search by key(query, filtered) {
        produceState<List<NoteRecord>?>(null) {
            if (query.isNotBlank()) {
                delay(220)
                value = searchLibrary(context, repository, filtered, query)
            }
        }
    }
    val shown = if (query.isBlank()) filtered else search
    val courseNames = courses.associate { it.id to it.name }
    val selected = selection.intersect(shown.orEmpty().map { it.id }.toSet())
    val menu = buildList {
        if (!trash) add("管理课程" to { resetSelection(); managingCourses = true })
        if (!trash) add("新建课程" to { dialog = LibraryDialog.Create })
        if (!trash) add("导入课程 ZIP" to { if (!importing) importPicker.launch(arrayOf("application/zip", "application/octet-stream")) })
        if (!trash) add("管理收藏夹" to { resetSelection(); managingFolders = true })
        add((if (selecting) "结束多选" else "多选") to {
            if (selecting) resetSelection() else selecting = true
        })
        add((if (trash) "返回笔记库" else "回收站") to ::switchTrash)
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = if (topLevel) WindowInsets(0) else ScaffoldDefaults.contentWindowInsets,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(title = { Text(if (managingFolders) "管理收藏夹" else if (managingCourses) "管理课程" else if (deleting) "删除笔记 · 已选 ${selected.size} 篇" else if (selecting) "已选 " + selected.size + " 项" else if (trash) "回收站" else "笔记库") },
                navigationIcon = { if (!topLevel || trash || selecting || managingCourses || managingFolders) IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回") } },
                actions = {
                    if (managingFolders) IconButton(onClick = { dialog = LibraryDialog.EditFolder() }) { Icon(Icons.Default.Add, "新建收藏夹") }
                    else if (!managingCourses) {
                        if (!trash && !selecting) IconButton(enabled = !busy, onClick = {
                            resetSelection(); selecting = true; deleting = true
                        }) {
                            Icon(Icons.Default.Delete, "进入删除模式")
                        }
                        if (!trash && !selecting) IconButton(enabled = !busy, onClick = { dialog = LibraryDialog.Create }) {
                            Icon(Icons.Default.Add, "新建课程")
                        }
                        ActionMenu("笔记库选项", busy, menu)
                    }
                })
        }
    ) { padding ->
        if (managingFolders) {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp)) {
                if (folders.isEmpty()) item { Text("尚未创建收藏夹。") }
                items(folders, key = { it.id }) { folder ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(folder.name, Modifier.weight(1f))
                        ActionMenu("收藏夹操作", busy, listOf(
                            "导出收藏夹" to { archiveExport = null to folder.id },
                            "重命名" to { dialog = LibraryDialog.EditFolder(folder) },
                            "删除收藏夹" to { dialog = LibraryDialog.DeleteFolder(folder) }
                        ))
                    }
                }
            }
        } else if (managingCourses) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                if (library?.isFailure == true) TextButton(onClick = { revision++ }) { Text("加载失败，重试") }
                else if (library == null) CircularProgressIndicator()
                else if (courses.isEmpty()) Text("尚未创建课程。", Modifier.padding(20.dp))
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sections.filter { it > 0 }.mapNotNull { id -> courses.find { it.id == id } }, key = { it.id }) { course ->
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(course.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                ActionMenu("课程操作", busy, listOf(
                                    "重命名" to { dialog = LibraryDialog.RenameCourse(course) },
                                    "删除课程" to { dialog = LibraryDialog.DeleteCourse(course) }
                                ))
                            }
                        }
                    }
                }
            }
        } else
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedTextField(query, { query = it; selection = emptySet() },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                singleLine = true, shape = MaterialTheme.shapes.large,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                leadingIcon = { Icon(Icons.Outlined.Search, null) },
                label = { Text(if (trash) "搜索标题、正文或知识点" else "搜索笔记或资料") })
            if (!trash && section == SECTION_FAVORITES) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(folderFilter == null, { folderFilter = null; resetSelection() }, { Text("全部收藏") }) }
                    items(folders, key = { it.id }) { folder ->
                        FilterChip(folderFilter == folder.id, { folderFilter = folder.id; resetSelection() }, { Text(folder.name) })
                    }
                    item { TextButton(onClick = { dialog = LibraryDialog.EditFolder() }) { Text("新建收藏夹") } }
                }
            }
            if (!trash) {
                LazyRow(modifier = Modifier.testTag("library-sections"), state = sectionScroll, contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(sections, key = { it }) { id ->
                        val name = when (id) {
                            SECTION_ALL -> "全部课程"
                            SECTION_FAVORITES -> "收藏"
                            SECTION_UNCLASSIFIED -> "未分类"
                            else -> courses.firstOrNull { it.id == id }?.name.orEmpty()
                        }
                        FilterChip(section == id, { selectSection(id) },
                            { Text(name, maxLines = 1, modifier = Modifier.widthIn(max = 170.dp)) },
                            modifier = Modifier.testTag("section-$id"))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (shown == null) "搜索中" else shown.size.toString() + " 份笔记", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (selecting && !shown.isNullOrEmpty()) {
                    val all = selected.size == shown.size
                    TextButton(enabled = !busy, onClick = {
                        selection = if (all) emptySet() else shown.map { it.id }.toSet()
                    }) { Text(if (all) "取消全选" else "全选") }
                }
                if (!trash) ActionMenu(order.label, busy, LibraryOrder.entries.map { option ->
                    option.label to { order = option }
                }, icon = false)
                if (trash && !selecting && notes.isNotEmpty()) TextButton(enabled = !busy, onClick = {
                    // Capture the entire trash list, independently of search and selection.
                    dialog = LibraryDialog.EmptyTrash(notes.mapNotNull { note ->
                        note.trashedAt?.let { TrashEntry(note.id, it) }
                    })
                }) { Text("清空回收站") }
            }
            if (trash && cleanupPending) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("笔记已删除，部分私有文件待清理。", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        update { cleanupPending = repository.retryFileCleanup() > 0 }
                    }) { Text("重试清理") }
                }
            }
            if (deleting) {
                Text("全选仅包含当前分区及搜索结果中的笔记。", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (selecting && (deleting || selected.isNotEmpty())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.End) {
                    if (trash) {
                        TextButton(enabled = !busy, onClick = {
                            update { repository.setTrashed(selected, false) }
                        }) { Text("恢复所选") }
                        TextButton(enabled = !busy, onClick = {
                            dialog = LibraryDialog.PermanentlyDelete(notes.filter { it.id in selected }
                                .mapNotNull { note -> note.trashedAt?.let { TrashEntry(note.id, it) } })
                        }) { Text("永久删除所选") }
                    } else {
                        if (!deleting) TextButton(enabled = !busy, onClick = { dialog = LibraryDialog.Move(selected) }) { Text("移动所选") }
                        TextButton(enabled = !busy && selected.isNotEmpty(), onClick = { dialog = LibraryDialog.Trash(selected) }) { Text("删除所选") }
                    }
                }
            }
            @Composable
            fun LibraryNoteTile(note: NoteRecord, flat: Boolean = false) {
                NoteTile(note, repository, courseNames[note.courseId], action = { title ->
                    if (selecting) Checkbox(note.id in selected, { toggle(note.id) }, enabled = !busy)
                    else if (trash) Row {
                        TextButton(enabled = !busy, onClick = { update { repository.setTrashed(setOf(note.id), false) } }) { Text("恢复") }
                        ActionMenu("回收站笔记操作", busy, listOf("永久删除" to { confirmNoteDeletion(note, title) }))
                    } else ActionMenu("笔记操作", busy, listOf(
                        "分享笔记" to { shareId = note.id },
                        "发布到学习圈" to { onPublish(note.id) },
                        "重命名" to { dialog = LibraryDialog.Rename(note) },
                        (if (note.favorite) "取消星标" else "添加星标") to { update { repository.toggleFavorite(note.id, !note.favorite) } },
                        "添加到收藏夹" to {
                            if (catalog?.isSuccess == true) dialog = LibraryDialog.NoteFolders(note.id, memberships[note.id].orEmpty())
                        },
                        (if (note.pinned) "取消置顶" else "置顶") to { update { repository.togglePinned(note.id, !note.pinned) } },
                        "移动到课程" to { dialog = LibraryDialog.Move(setOf(note.id)) },
                        "移入回收站" to { dialog = LibraryDialog.Trash(setOf(note.id)) }
                    ))
                }, flat = flat) {
                    if (!busy && selecting) toggle(note.id)
                    else if (!busy && !trash) onOpen(note)
                }
            }
            when {
                library?.isFailure == true -> TextButton(onClick = { revision++ }) { Text("加载失败，重试") }
                !trash && section == SECTION_FAVORITES && catalog?.isFailure == true ->
                    TextButton(onClick = { revision++ }) { Text("收藏夹加载失败，重试") }
                !trash && section == SECTION_FAVORITES && catalog == null -> CircularProgressIndicator()
                library == null || shown == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                tree && visibleCourses.isNotEmpty() -> LazyColumn(
                    Modifier.testTag("library-grid"), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    for (course in visibleCourses) {
                        val courseNotes = shown.filter { it.courseId == course.id }
                        val courseMaterials = materialByCourse[course.id].orEmpty().filter {
                            query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) ||
                                it.pages.any { page -> page.text.contains(query.trim(), ignoreCase = true) }
                        }
                        if (query.isNotBlank() && courseNotes.isEmpty() && courseMaterials.isEmpty()) continue
                        val open = query.isNotBlank() || selecting || if (section > 0)
                            course.id !in collapsedSelectedCourses else course.id in expandedCourses
                        item("course-${course.id}") {
                            CatalogTreeRow(course.name, open, courseNotes.size + courseMaterials.size, 0, toggle = {
                                if (section > 0) {
                                    collapsedSelectedCourses = ArrayList(if (course.id in collapsedSelectedCourses)
                                        collapsedSelectedCourses - course.id else collapsedSelectedCourses + course.id)
                                } else expandedCourses = ArrayList(if (course.id in expandedCourses)
                                    expandedCourses - course.id else expandedCourses + course.id)
                            }) {
                                ActionMenu("课程目录操作", busy, listOf(
                                    "新建章节" to { dialog = LibraryDialog.EditChapter(course.id) },
                                    "导入或管理资料" to { materialCourse = course },
                                    "导出课程" to { archiveExport = course.id to null },
                                    "重命名课程" to { dialog = LibraryDialog.RenameCourse(course) },
                                    "删除课程" to { dialog = LibraryDialog.DeleteCourse(course) }
                                ) + (if (onPractice == null) emptyList() else listOf("按课程出题" to { onPractice(course.id, null) })) +
                                    (if (onFramework == null) emptyList() else listOf("课程知识框架" to { onFramework(course.id, null) })))
                            }
                        }
                        if (!open) continue
                        val groups = chapters.filter { it.courseId == course.id }.map { it.id to it } + (null to null)
                        for ((chapterId, chapter) in groups) {
                            val groupNotes = courseNotes.filter { it.chapterId == chapterId }
                            val groupMaterials = courseMaterials.filter { it.chapterId == chapterId }
                            if (query.isNotBlank() && groupNotes.isEmpty() && groupMaterials.isEmpty()) continue
                            val key = "${course.id}:${chapterId ?: 0}"
                            val showContents = query.isNotBlank() || selecting || key !in collapsedChapters
                            item("chapter-$key") {
                                CatalogTreeRow(chapter?.name ?: "未分章", showContents,
                                    groupNotes.size + groupMaterials.size, 1, toggle = {
                                        collapsedChapters = ArrayList(if (key in collapsedChapters)
                                            collapsedChapters - key else collapsedChapters + key)
                                    }) {
                                    if (chapter != null) ActionMenu("章节操作", busy, listOf(
                                        "重命名章节" to { dialog = LibraryDialog.EditChapter(course.id, chapter) },
                                        "上移章节" to { update { repository.shiftChapter(course.id, chapter.id, -1) } },
                                        "下移章节" to { update { repository.shiftChapter(course.id, chapter.id, 1) } },
                                        "删除章节" to { dialog = LibraryDialog.DeleteChapter(chapter) }
                                    ) + (if (onPractice == null) emptyList() else listOf("按章节出题" to { onPractice(course.id, chapter.id) })) +
                                        (if (onFramework == null) emptyList() else listOf("章节知识框架" to { onFramework(course.id, chapter.id) })))
                                }
                            }
                            if (!showContents) continue
                            items(groupNotes, key = { it.id }) { note ->
                                Box(Modifier.padding(start = 24.dp)) { LibraryNoteTile(note, flat = true) }
                            }
                            if (!selecting) items(groupMaterials, key = { "material-${it.id}" }) { material ->
                                Row(Modifier.fillMaxWidth().clickable { materialView = material }
                                    .padding(start = 44.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(material.kind.uppercase(), Modifier.padding(end = 12.dp), color = MaterialTheme.colorScheme.primary)
                                    Text(material.name, Modifier.weight(1f))
                                    ActionMenu("资料操作", busy, listOf(
                                        "移动到章节" to { dialog = LibraryDialog.MoveMaterial(material, course.id) },
                                        "管理课程资料" to { materialCourse = course }
                                    ))
                                }
                            }
                        }
                    }
                    val unclassified = shown.filter { it.courseId == null }
                    if (unclassified.isNotEmpty()) item { Text("未分类", style = MaterialTheme.typography.titleMedium) }
                    items(unclassified, key = { it.id }) { LibraryNoteTile(it) }
                    if (query.isNotBlank() && shown.isEmpty() && materialByCourse.values.flatten().none {
                            it.name.contains(query.trim(), true) || it.pages.any { page -> page.text.contains(query.trim(), true) }
                        }) item { Text("未找到匹配的笔记或资料。") }
                }
                shown.isEmpty() -> Box(Modifier.padding(16.dp)) {
                    when {
                        trash && notes.isEmpty() -> EmptyNotes("回收站为空。")
                        query.isNotBlank() -> Text("没有符合搜索条件的笔记。")
                        trash -> EmptyNotes("移入回收站的笔记可以恢复。")
                        section != SECTION_ALL -> Text("当前分类没有笔记。")
                        else -> EmptyNotes("拍摄或导入的板书会出现在这里。")
                    }
                }
                else -> LazyVerticalGrid(modifier = Modifier.testTag("library-grid"), columns = GridCells.Adaptive(320.dp), contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(shown, key = { it.id }) { LibraryNoteTile(it) }
                }
            }
        }
    }

    val dismiss = { if (!busy) dialog = null }
    shareId?.let { NoteShareDialog(repository, it) { shareId = null } }
    archiveExport?.let { (course, folder) -> CourseArchiveDialog(repository, course, folder) { archiveExport = null } }
    materialView?.let { MaterialViewer(repository, it) { materialView = null } }
    materialCourse?.let { course ->
        AlertDialog(onDismissRequest = { materialCourse = null }, title = { Text(course.name + " · 资料") },
            text = { Column(Modifier.heightIn(max = 420.dp)) {
                CourseMaterials(repository, course.id, onChanged = { revision++ })
            } }, confirmButton = { TextButton(onClick = { materialCourse = null }) { Text("关闭") } })
    }
    when (val action = dialog) {
        is LibraryDialog.MoveMaterial -> AlertDialog(onDismissRequest = dismiss, title = { Text("移动资料") },
            text = {
                CatalogChoice("章节", action.material.chapterId,
                    listOf(null to "未分章") + chapters.filter { it.courseId == action.course }.map { it.id to it.name }, !busy) {
                    update { repository.moveMaterialToChapter(action.material.id, action.course, it) }
                }
            }, confirmButton = { TextButton(onClick = dismiss, enabled = !busy) { Text("取消") } })
        is LibraryDialog.EditChapter -> NameDialog(if (action.chapter == null) "新建章节" else "重命名章节",
            action.chapter?.name.orEmpty(), false, busy, dismiss, "章节") {
            update { repository.saveChapter(action.course, action.chapter?.id, it) }
        }
        is LibraryDialog.DeleteChapter -> AlertDialog(onDismissRequest = dismiss, title = { Text("删除章节？") },
            text = { Text("「${action.chapter.name}」中的笔记和资料将移到未分章。") },
            confirmButton = { Button(enabled = !busy, onClick = { update { repository.deleteChapter(action.chapter.id) } }) { Text("删除章节") } },
            dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
        is LibraryDialog.EditFolder -> NameDialog(if (action.folder == null) "新建收藏夹" else "重命名收藏夹",
            action.folder?.name.orEmpty(), false, busy, dismiss, "收藏夹") {
            update { repository.saveFavoriteFolder(action.folder?.id, it) }
        }
        is LibraryDialog.DeleteFolder -> AlertDialog(onDismissRequest = dismiss, title = { Text("删除收藏夹？") },
            text = { Text("将删除「${action.folder.name}」及其收藏关系，笔记会保留。") },
            confirmButton = { Button(enabled = !busy, onClick = {
                update {
                    repository.deleteFavoriteFolder(action.folder.id)
                    if (folderFilter == action.folder.id) folderFilter = null
                }
            }) { Text("删除收藏夹") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
        is LibraryDialog.NoteFolders -> {
            var chosen by remember(action) { mutableStateOf(action.selected) }
            AlertDialog(onDismissRequest = dismiss, title = { Text("添加到收藏夹") },
                text = { Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    if (folders.isEmpty()) Text("请先新建收藏夹。")
                    folders.forEach { folder -> CatalogCheck(folder.name, folder.id in chosen, !busy) {
                        chosen = if (folder.id in chosen) chosen - folder.id else chosen + folder.id
                    } }
                } }, confirmButton = { Button(enabled = !busy && catalog?.isSuccess == true, onClick = {
                    update { repository.setFavoriteFolders(action.id, chosen) }
                }) { Text("保存收藏夹") } }, dismissButton = { TextButton(onClick = dismiss) { Text("取消") } })
        }
        is LibraryDialog.Rename -> NameDialog("重命名笔记", action.note.title.orEmpty(), true, busy, dismiss) {
            update { repository.renameNote(action.note.id, it) }
        }
        LibraryDialog.Create -> NameDialog("新建课程", "", false, busy, dismiss) {
            update {
                val id = repository.createCourse(it)
                pendingCourse = id
            }
        }
        is LibraryDialog.RenameCourse -> NameDialog("重命名课程", action.course.name, false, busy, dismiss) {
            update { repository.renameCourse(action.course.id, it) }
        }
        is LibraryDialog.DeleteCourse -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("删除课程？") },
            text = { Text("「${action.course.name}」中的笔记（包括回收站里的笔记）将移到未分类。笔记内容和收藏会保留，课程资料及其私有原件将永久删除。") },
            confirmButton = {
                Button(enabled = !busy, onClick = {
                    update {
                        repository.deleteCourse(action.course.id)
                        recent = recent.filterNot { it == action.course.id }
                        preferences.edit().putString("recent", recent.joinToString(",")).apply()
                        if (section == action.course.id) selectSection(SECTION_ALL, false)
                    }
                }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("删除课程") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("取消") } }
        )
        is LibraryDialog.Move -> {
            LaunchedEffect(action) { destinationCourse = null; creatingDestination = false }
            AlertDialog(onDismissRequest = dismiss, title = { Text("移动到课程") }, text = {
            Column(Modifier.heightIn(max = 290.dp).verticalScroll(rememberScrollState())) {
                if (creatingDestination) {
                    OutlinedTextField(newDestinationName, { newDestinationName = it.take(80); destinationError = false },
                        label = { Text("课程名称") }, singleLine = true, isError = destinationError,
                        supportingText = if (destinationError) ({ Text("创建失败，请检查名称是否重复。") }) else null)
                    Row {
                        TextButton(onClick = { creatingDestination = false }) { Text("取消创建") }
                        Button(enabled = !busy && newDestinationName.isNotBlank(), onClick = {
                            scope.launch {
                                if (busy) return@launch
                                busy = true
                                try {
                                    newestDestination = repository.createCourse(newDestinationName)
                                    revision++
                                    creatingDestination = false
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { destinationError = true }
                                finally { busy = false }
                            }
                        }) { Text("创建课程") }
                    }
                } else TextButton(enabled = !busy, onClick = {
                    newDestinationName = ""
                    destinationError = false
                    creatingDestination = true
                }) { Text("＋ 新建课程") }
                val destinations = listOf(null to "未分类") + courses.sortedBy { if (it.id == newestDestination) 0 else 1 }.map { it.id to it.name }
                destinations.forEach { (id, label) ->
                    HorizontalDivider()
                    TextButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                        if (id != null && chapters.any { it.courseId == id }) destinationCourse = id
                        else update { repository.moveNotes(action.ids, id) }
                    }) { Text(label, Modifier.fillMaxWidth()) }
                    if (id != null && destinationCourse == id) {
                        val options = listOf(null to "未分章") + chapters.filter { it.courseId == id }.map { it.id to it.name }
                        options.forEach { (chapterId, name) -> TextButton(enabled = !busy, onClick = {
                            update { repository.moveNotes(action.ids, id, chapterId) }
                        }) { Text(name, Modifier.padding(start = 20.dp)) } }
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("取消") } })
        }
        is LibraryDialog.Trash -> AlertDialog(onDismissRequest = dismiss, title = { Text("移入回收站？") },
            text = { Text(action.ids.size.toString() + " 份笔记可从回收站恢复。") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                update { repository.setTrashed(action.ids, true) }
            }) { Text("移入回收站") } },
            dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("取消") } })
        is LibraryDialog.EmptyTrash -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("清空回收站？") },
            text = { Text("将永久删除回收站中的 ${action.snapshot.size} 份笔记。此操作不可恢复。") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    update {
                        val result = repository.emptyTrash(action.snapshot)
                        cleanupPending = result.pendingFiles > 0
                        query = ""
                    }
                }) { Text("永久删除") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("取消") } }
        )
        is LibraryDialog.PermanentlyDelete -> AlertDialog(
            onDismissRequest = dismiss,
            title = { Text("永久删除？") },
            text = {
                Text(if (action.title != null) "将永久删除「${action.title}」。此操作不可恢复。"
                    else "将永久删除所选的 ${action.snapshot.size} 份笔记。此操作不可恢复。")
            },
            confirmButton = {
                TextButton(enabled = !busy && action.snapshot.isNotEmpty(), onClick = {
                    update {
                        cleanupPending = repository.emptyTrash(action.snapshot).pendingFiles > 0
                    }
                }) { Text("确认永久删除") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = dismiss) { Text("取消") } }
        )
        null -> Unit
    }
}

@Composable
private fun CatalogTreeRow(title: String, expanded: Boolean, count: Int, depth: Int, toggle: () -> Unit,
    actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = (depth * 20).dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClickLabel = if (expanded) "折叠" else "展开", onClick = toggle)
            .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Icon(if (expanded) Icons.Default.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            Icon(Icons.Default.Folder, null, tint = MaterialTheme.colorScheme.primary)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(count.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        actions()
    }
}

@Composable
private fun ActionMenu(label: String, busy: Boolean, actions: List<Pair<String, () -> Unit>>, icon: Boolean = true) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (icon) IconButton(onClick = { expanded = true }, enabled = !busy) { Icon(Icons.Filled.MoreVert, label) }
        else TextButton(onClick = { expanded = true }, enabled = !busy) { Text(label + " ▾") }
        DropdownMenu(expanded, { expanded = false }) {
            actions.forEach { (text, action) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { expanded = false; action() })
            }
        }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, allowEmpty: Boolean, busy: Boolean, dismiss: () -> Unit,
                       entity: String = if (allowEmpty) "笔记" else "课程",
                       save: (String) -> Unit) {
    var name by rememberSaveable(initial) { mutableStateOf(initial) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) }, text = {
        OutlinedTextField(name, { if (it.length <= 80) name = it }, singleLine = true,
            label = { Text("${entity}名称") }, supportingText = if (allowEmpty) ({ Text("留空后恢复自动标题") }) else null)
    }, confirmButton = {
        Button(onClick = { save(name) }, enabled = !busy && (allowEmpty || name.isNotBlank())) {
            Text(if (initial.isEmpty() && !allowEmpty) "创建$entity" else "保存")
        }
    }, dismissButton = { TextButton(onClick = dismiss, enabled = !busy) { Text("取消") } })
}
