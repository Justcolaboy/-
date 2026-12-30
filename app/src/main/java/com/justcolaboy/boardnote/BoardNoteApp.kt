package com.justcolaboy.boardnote

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.background
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.justcolaboy.boardnote.ui.home.createCaptureUri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.NoteRecord
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.storageFailureMessage
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import com.justcolaboy.boardnote.ui.board.BoardConfirmScreen
import com.justcolaboy.boardnote.ui.home.HomeScreen
import com.justcolaboy.boardnote.ui.home.LibraryScreen
import com.justcolaboy.boardnote.ui.home.SettingsScreen
import com.justcolaboy.boardnote.ui.theme.ThemeMode
import com.justcolaboy.boardnote.ui.result.ResultScreen
import com.justcolaboy.boardnote.ui.result.TextNoteScreen

private const val ROUTE_HOME = "home"
private const val ROUTE_BOARD = "board/{id}?autoSelect={autoSelect}"
private const val ROUTE_RESULT = "result/{id}?source={source}&archive={archive}"
private const val ROUTE_TEXT_NOTE = "text-note/{id}?overview={overview}"
private const val SOURCE_BLOCK = "text-note-source-block"
private const val ROUTE_LIBRARY = "library"
private const val ROUTE_SETTINGS = "settings"

@Composable
fun BoardNoteApp(themeMode: ThemeMode, onThemeChange: (ThemeMode) -> Unit, repositoryOverride: NoteRepository? = null,
    libraryPreferencesName: String = "library_sections") {
    val navController = rememberNavController()
    val currentEntry by navController.currentBackStackEntryAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val repository = remember(context, repositoryOverride) { repositoryOverride ?: NoteRepository(context) }
    val executor = remember { PpOcrExecutor(context) }
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }

    fun openNote(note: NoteRecord) {
        val id = Uri.encode(note.id)
        if (note.status != "complete") navController.navigate("board/$id")
        else scope.launch {
            val hasImage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                java.io.File(requireNotNull(repository.imageUri(note).path)).isFile
            }
            if (hasImage) navController.navigate("result/$id")
            else {
                navController.navigate("text-note/$id")
                error = "此笔记未附原图，可阅读正文。"
            }
        }
    }

    fun openBoard(create: suspend () -> NoteRecord) {
        scope.launch {
            runCatching { create() }
                .onSuccess { navController.navigate("board/${it.id}?autoSelect=${!it.sample}") }
                .onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    error = storageFailureMessage(it, it.message ?: "图片保存失败，请重试")
                }
        }
    }

    var pendingCapture by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCapture
        pendingCapture = null
        if (ok && uri != null) openBoard { repository.createImage(uri.toUri()) }
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) openBoard { repository.createImage(uri) }
    }
    val capture: () -> Unit = {
        try {
            val uri = createCaptureUri(context)
            pendingCapture = uri.toString()
            camera.launch(uri)
        } catch (_: Exception) {
            pendingCapture = null
            error = "无法打开相机，请从首页导入照片"
        }
    }
    val importPhoto: () -> Unit = {
        try { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        catch (_: Exception) { error = "无法打开相册，请重试" }
    }
    val route = currentEntry?.destination?.route
    val circlesTab = "circles?note={note}"
    val isCirclesTab = route == circlesTab && currentEntry?.arguments?.getString("note") == null
    val topLevel = route in setOf(ROUTE_HOME, ROUTE_LIBRARY, ROUTE_SETTINGS) || isCirclesTab
    fun selectTab(target: String) {
        if (navController.currentDestination?.route == target) return
        if (target == ROUTE_HOME) {
            navController.popBackStack(ROUTE_HOME, inclusive = false, saveState = true)
            return
        }
        navController.navigate(target) {
            popUpTo(ROUTE_HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(error) {
        val message = error ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        error = null
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val background = MaterialTheme.colorScheme.background
    val pageBackground = background
    Column(Modifier.fillMaxSize().background(pageBackground)) {
        Box(Modifier.weight(1f).then(if (topLevel) Modifier.imePadding() else Modifier)) {
            NavHost(
                navController = navController,
                startDestination = ROUTE_HOME
            ) {
                composable(ROUTE_HOME) {
                    HomeScreen(
                        onSampleReady = { sample -> openBoard { repository.createSample(sample) } },
                        onOpen = ::openNote,
                        repository = repository,
                        refreshKey = currentEntry?.destination?.route,
                        onLibrary = { selectTab(ROUTE_LIBRARY) },
                        capture = capture, importPhoto = importPhoto,
                        onPractice = { note -> navController.navigate("study?note=${Uri.encode(note.id)}&mode=quiz") },
                        onFramework = { navController.navigate("framework") },
                        onProfile = { selectTab(ROUTE_SETTINGS) },
                        onAiNote = { note -> navController.navigate("text-note/${Uri.encode(note.id)}?overview=true") }
                    )
                }

                composable("circles?note={note}", arguments = listOf(navArgument("note") { type = NavType.StringType; nullable = true; defaultValue = null })) { entry ->
                    com.justcolaboy.boardnote.ui.CircleScreen(repository, BuildConfig.CIRCLES_URL, entry.arguments?.getString("note")) { navController.popBackStack() }
                }
                composable(ROUTE_LIBRARY) {
                    LibraryScreen(repository, currentEntry?.destination?.route, ::openNote,
                        onFramework = { course, chapter -> navController.navigate("framework?course=$course&chapter=${chapter ?: 0}") },
                        onPractice = { course, chapter ->
                            navController.navigate("study?course=$course&chapter=${chapter ?: 0}&mode=quiz")
                        },
                        onPublish = { id -> navController.navigate("circles?note=" + Uri.encode(id)) }, topLevel = true, sectionPreferencesName = libraryPreferencesName, onBack = { selectTab(ROUTE_HOME) })
                }
                composable("framework?course={course}&chapter={chapter}", arguments = listOf(
                    navArgument("course") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("chapter") { type = NavType.LongType; defaultValue = 0L }
                )) { entry ->
                    com.justcolaboy.boardnote.ui.home.FrameworkScreen(repository,
                        entry.arguments?.getLong("course")?.takeIf { it > 0 },
                        entry.arguments?.getLong("chapter")?.takeIf { it > 0 },
                        { navController.popBackStack() },
                        { navController.navigate("framework?course=$it") }) { note, block ->
                        navController.navigate("result/${Uri.encode(note)}?source=${Uri.encode(block)}")
                    }
                }
                composable("study?note={note}&course={course}&chapter={chapter}&mode={mode}", arguments = listOf(
                    navArgument("note") { type = NavType.StringType; nullable = true; defaultValue = null },
                    navArgument("course") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("chapter") { type = NavType.LongType; defaultValue = 0L },
                    navArgument("mode") { type = NavType.StringType; defaultValue = "plain" }
                )) { entry ->
                    val selectionBlock by entry.savedStateHandle.getStateFlow<String?>("studySelectionBlock", null).collectAsState()
                    val selectionQuote by entry.savedStateHandle.getStateFlow<String?>("studySelectionQuote", null).collectAsState()
                    val initialTopic by entry.savedStateHandle.getStateFlow("studyTopic", "").collectAsState()
                    val selection = selectionBlock?.let { block -> selectionQuote?.let { quote -> block to quote } }
                    com.justcolaboy.boardnote.ui.result.StudyScreen(repository, entry.arguments?.getString("note"),
                        entry.arguments?.getLong("course")?.takeIf { it > 0 },
                        entry.arguments?.getLong("chapter")?.takeIf { it > 0 },
                        entry.arguments?.getString("mode") ?: "plain", { navController.popBackStack() },
                        selection, initialTopic) { note, block ->
                        navController.navigate("result/${Uri.encode(note)}?source=${Uri.encode(block)}")
                    }
                }
                composable(ROUTE_SETTINGS) {
                    SettingsScreen(themeMode, onThemeChange, onBack = { selectTab(ROUTE_HOME) }, topLevel = true,
                        onStudyHistory = { navController.navigate("study-history") })
                }
                composable("study-history") {
                    com.justcolaboy.boardnote.ui.result.StudyHistory(repository, { navController.popBackStack() },
                        { note, block -> navController.navigate("result/${Uri.encode(note)}?source=${Uri.encode(block)}") },
                        { note, topic ->
                            navController.navigate("study?note=${Uri.encode(note)}&mode=quiz")
                            navController.currentBackStackEntry?.savedStateHandle?.set("studyTopic", topic)
                        })
                }
                composable("settings-detail") {
                    SettingsScreen(themeMode, onThemeChange) { navController.popBackStack() }
                }
                composable("settings-custom-ai") {
                    SettingsScreen(themeMode, onThemeChange, showCustom = true) { navController.popBackStack() }
                }

                composable(
                    route = ROUTE_BOARD,
                    arguments = listOf(
                        navArgument("id") { type = NavType.StringType },
                        navArgument("autoSelect") { type = NavType.BoolType; defaultValue = false }
                    )
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    BoardConfirmScreen(
                        noteId = id,
                        repository = repository,
                        executor = executor,
                        autoSelect = entry.arguments?.getBoolean("autoSelect") == true,
                        onBack = { navController.popBackStack() },
                        onRecognized = {
                            navController.navigate("result/$id?archive=true") {
                                popUpTo(entry.destination.id) { inclusive = true }
                            }
                        },
                        onSave = { sample ->
                            if (sample) navController.navigate("result/$id") else navController.popBackStack(ROUTE_HOME, false)
                        }
                    )
                }

                composable(
                    route = ROUTE_RESULT,
                    arguments = listOf(navArgument("id") { type = NavType.StringType },
                        navArgument("source") { type = NavType.StringType; nullable = true; defaultValue = null },
                        navArgument("archive") { type = NavType.BoolType; defaultValue = false })
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    val focusedBlock by entry.savedStateHandle.getStateFlow(SOURCE_BLOCK, entry.arguments?.getString("source")).collectAsState()
                    var archive by rememberSaveable(id) { mutableStateOf(entry.arguments?.getBoolean("archive") == true) }
                    ResultScreen(
                        noteId = id,
                        repository = repository,
                        onBack = { navController.popBackStack() },
                        onSaved = { navController.popBackStack(ROUTE_HOME, false) },
                        onTextNote = { navController.navigate("text-note/${Uri.encode(id)}") },
                        onStudy = { navController.navigate("study?note=${Uri.encode(id)}&mode=plain") },
                        focusBlockId = focusedBlock,
                        onEvidenceSource = { sourceId, blockId ->
                            navController.navigate("result/${Uri.encode(sourceId)}?source=${Uri.encode(blockId)}")
                        },
                        onFocusHandled = { entry.savedStateHandle.set<String?>(SOURCE_BLOCK, null) }
                    )
                    if (archive) com.justcolaboy.boardnote.ui.home.ArchiveDialog(repository, id) { archive = false }
                }

                composable(
                    route = ROUTE_TEXT_NOTE,
                    arguments = listOf(navArgument("id") { type = NavType.StringType },
                        navArgument("overview") { type = NavType.BoolType; defaultValue = false })
                ) { entry ->
                    val id = entry.arguments?.getString("id").orEmpty()
                    TextNoteScreen(
                        noteId = id,
                        repository = repository,
                        startWithAi = entry.arguments?.getBoolean("overview") == true,
                        onStudy = { mode -> navController.navigate("study?note=${Uri.encode(id)}&mode=$mode") },
                        onSelectionStudy = { mode, block, quote ->
                            navController.navigate("study?note=${Uri.encode(id)}&mode=$mode")
                            navController.currentBackStackEntry?.savedStateHandle?.let {
                                it["studySelectionBlock"] = block
                                it["studySelectionQuote"] = quote
                            }
                        },
                        onBack = { navController.popBackStack() },
                        onSettings = { navController.navigate("settings-detail") },
                        onCustomSettings = { navController.navigate("settings-custom-ai") },
                        onSource = { blockId ->
                            scope.launch {
                                val record = repository.get(id)
                                val hasImage = record != null && kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    java.io.File(requireNotNull(repository.imageUri(record).path)).isFile
                                }
                                val previous = navController.previousBackStackEntry
                                if (!hasImage) error = "此笔记未附原图，可阅读正文。"
                                else if (previous?.destination?.route == ROUTE_RESULT) {
                                    previous.savedStateHandle[SOURCE_BLOCK] = blockId
                                    navController.popBackStack()
                                } else navController.navigate("result/${Uri.encode(id)}?source=${Uri.encode(blockId)}")
                            }
                        }
                    )
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
        if (topLevel && !keyboardVisible) {
            LearningNavigation(if (isCirclesTab) "circles" else route, ::selectTab, capture)
        }
    }
}

@Composable
private fun LearningNavigation(route: String?, selectTab: (String) -> Unit, capture: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val tabs = listOf(Triple(ROUTE_HOME, "首页", Icons.Outlined.Home),
                    Triple(ROUTE_LIBRARY, "笔记库", Icons.Outlined.AutoStories),
                    Triple("camera", "", Icons.Outlined.PhotoCamera),
                    Triple("circles", "学习圈", Icons.Outlined.Groups),
                    Triple(ROUTE_SETTINGS, "我的", Icons.Outlined.Person))
                tabs.forEach { (target, label, icon) ->
                    if (target == "camera") {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Surface(onClick = capture, modifier = Modifier.size(50.dp),
                                shape = androidx.compose.foundation.shape.CircleShape,
                                color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary) {
                                Box(contentAlignment = Alignment.Center) { Icon(icon, "拍摄板书") }
                            }
                        }
                        return@forEach
                    }
                    val selected = route == target
                    val color by animateColorAsState(
                        if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                        label = "tab color"
                    )
                    val corner by animateDpAsState(if (selected) 26.dp else 18.dp, label = "tab shape")
                    Surface(
                        onClick = { selectTab(target) },
                        modifier = Modifier.weight(1f).testTag("tab-$target").semantics {
                            role = Role.Tab
                            this.selected = selected
                        },
                        shape = RoundedCornerShape(corner),
                        color = color,
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    ) {
                        Column(Modifier.height(54.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Icon(icon, null, Modifier.size(21.dp))
                            Text(label, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}
