package com.justcolaboy.boardnote

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import com.justcolaboy.boardnote.ui.theme.ThemeMode
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class CourseAiDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun realCourseAndWebCitationsOpenTheirTargets() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("courseAi") == "true")
        val legacyGateway = args.getString("courseLegacy") == "true"
        val customProvider = args.getString("courseCustom") == "true"
        val summaryOnly = args.getString("courseSummaryOnly") == "true"
        val context = ApplicationProvider.getApplicationContext<Context>()
        val credential = File(context.cacheDir, "course-ai-local-test-token.txt")
        val customCredential = File(context.cacheDir, "course-ai-custom-test.json")
        val localGateway = !customProvider && BuildConfig.PUBLIC_AI_URL.isEmpty()
        val previous = if (localGateway) loadCloudAiSettings(context) else null
        val previousCustom = if (customProvider) loadCustomAiSettings(context) else null
        val wasUsingCustom = useCustomAi(context)
        val database = "course-ai-device-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, database)
        val image = File.createTempFile("course-board", ".png", context.cacheDir)
        val notes = mutableListOf<NoteRecord>()
        try {
            if (customProvider) {
                val payload = try { JSONObject(customCredential.readText()) } finally { customCredential.delete() }
                val personal = CustomAiSettings(payload.getString("baseUrl"), payload.getString("apiKey"), payload.getString("modelId"))
                saveCustomAiSettings(context, personal)
                assertTrue("Encrypted custom settings must be readable", loadCustomAiSettings(context) == personal)
                setUseCustomAi(context, false)
            } else {
                setUseCustomAi(context, false)
                if (localGateway) {
                    saveCloudAiSettings(context, CloudAiSettings("http://127.0.0.1:8771", credential.readText().trim()))
                }
            }
            context.assets.open("sample_board.png").use { input -> image.outputStream().use(input::copyTo) }
            val (earlier, current, later) = runBlocking {
                val course = repository.createCourse("大学微积分 QA")
                val a = seed(repository, image, "微积分 · 上一节", listOf(
                    "使用拉格朗日中值定理时，函数必须在闭区间上连续，并在开区间内可导。"
                )).also(notes::add)
                val b = seed(repository, image, "微积分 · 当前页", listOf(
                    "拉格朗日中值定理把区间上的平均变化率和某个内点的导数联系起来。",
                    "课堂练习比较了函数整体变化和局部切线斜率的对应关系。",
                    "使用拉格朗日中值定理前要逐一检查检查函数满足的条件。"
                ), keepLastPending = true).also(notes::add)
                val c = seed(repository, image, "微积分 · 下一节", listOf(
                    "拉格朗日中值定理可以证明导数恒为零的函数在同一区间上为常数。"
                )).also(notes::add)
                repository.moveNotes(notes.map { it.id }.toSet(), course)
                seed(repository, image, "其他课程", listOf("拉格朗日中值定理在此只是排除项。"))
                    .also(notes::add).also { repository.setTrashed(setOf(it.id), true) }
                val record = requireNotNull(repository.get(b.id))
                val sources = repository.courseSources(record, textNoteFor(requireNotNull(repository.result(record))))
                assertEquals(setOf(a.id, c.id), sources.map { it.noteId }.toSet())
                Triple(a, b, c)
            }
            var openedUrl: String? = null
            compose.setContent {
                CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                    override fun openUri(uri: String) { openedUrl = uri }
                }) {
                    BoardNoteTheme { BoardNoteApp(ThemeMode.Light, {}, repository) }
                }
            }
            if (customProvider) {
                compose.onNodeWithTag("tab-settings").performClick()
                compose.onNodeWithText("自定义模型").performScrollTo().performClick()
                compose.onNodeWithText("测试连接").performScrollTo().performClick()
                compose.waitUntil(60_000) {
                    compose.onAllNodes(hasText("连接成功，模型支持 JSON 输出")).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("保存并使用").performScrollTo().performClick()
                compose.waitUntil(5000) { useCustomAi(context) }
                compose.onNodeWithText("首页").performClick()
            }
            awaitText("微积分 · 当前页")
            compose.onNodeWithText("微积分 · 当前页").performClick()
            awaitText("文字笔记")
            compose.onNodeWithText("文字笔记").performClick()
            awaitText("AI 整理")
            compose.onNodeWithText("AI 整理").performClick()
            awaitText("开始整理")
            compose.onNodeWithText("开始整理").performClick()

            fun organized() = runBlocking { readNote(context, repository, current.id).organized }
            compose.waitUntil(65_000) { organized() != null }
            val initial = requireNotNull(organized())
            assertNotNull(initial.summary)
            assertTrue(initial.keyPoints.isNotEmpty())
            assertTrue(initial.supplements.isEmpty())
            val original = runBlocking { readNote(context, repository, current.id).original }
            assertEquals(1, original.proofreadBlocks().size)
            assertEquals(original.body, initial.body)
            if (legacyGateway) {
                assertFalse(initial.related)
                return
            }
            if (summaryOnly) return
            val citation = initial.keyPoints.flatMap { it.citations }.first { it.noteId != null }
            assertTrue(citation.noteId in setOf(earlier.id, later.id))
            val caption = "同课程 · ${citation.title}"
            compose.onNodeWithText(caption).assertDoesNotExist()
            val source = runBlocking { requireNotNull(repository.result(requireNotNull(repository.get(requireNotNull(citation.noteId))))) }
            assertTrue(source.blocks.single { it.id == citation.blockId }.editableText.any { citation.quote in it })
            if (customProvider) {
                compose.onNodeWithTag("ai-overview").performScrollToNode(hasText("校对正文"))
                compose.onNodeWithText("校对正文").performClick()
                compose.waitUntil(60_000) {
                    compose.onAllNodes(hasText("校对完成", substring = true)).fetchSemanticsNodes().isNotEmpty()
                }
                val proofread = requireNotNull(organized())
                assertEquals(initial.summary, proofread.summary)
                assertEquals(initial.keyPoints, proofread.keyPoints)
                assertEquals(initial.body.filter { it.locked }, proofread.body.filter { it.locked })
            }
            compose.onNodeWithTag("ai-overview").performScrollToNode(hasText("搜索资料补充"))
            compose.onNodeWithText("搜索资料补充").performClick()
            compose.onNodeWithText("检索主题").performTextReplacement("拉格朗日中值定理的适用条件和典型应用，大学公开课讲义")
            compose.onNodeWithText("开始搜索").performClick()
            compose.waitUntil(60_000) { organized()?.supplements?.isNotEmpty() == true }
            val sourceWeb = requireNotNull(organized()).supplements.first().sources.first()
            val webCaption = "出处 · ${sourceWeb.title}"
            val exported = requireNotNull(organized()).toFileText(true)
            assertTrue(citation.title.orEmpty() in exported && sourceWeb.url in exported)
            val reopened = NoteRepository(context, database)
            assertEquals(sourceWeb, runBlocking { readNote(context, reopened, current.id).organized?.supplements?.first()?.sources?.first() })
            compose.onNodeWithTag("ai-overview").performScrollToNode(hasText(webCaption))
            compose.onNodeWithText(webCaption).performClick()
            compose.runOnIdle { assertEquals(sourceWeb.url, openedUrl) }
        } finally {
            if (localGateway) saveCloudAiSettings(context, previous)
            if (customProvider) saveCustomAiSettings(context, previousCustom)
            setUseCustomAi(context, wasUsingCustom)
            credential.delete()
            customCredential.delete()
            image.delete()
            notes.forEach { note ->
                File(context.filesDir, note.imagePath).delete()
                val owner = MessageDigest.getInstance("SHA-256").digest(note.id.toByteArray()).joinToString("") { "%02x".format(it) }
                android.util.AtomicFile(File(context.noBackupFilesDir, "$owner.ai-note")).delete()
            }
            context.deleteDatabase(database)
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(12_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun prepareOrRemoveManualMobileFixtures(): Unit = runBlocking {
        val action = InstrumentationRegistry.getArguments().getString("courseFixtures")
        assumeTrue(action == "seed" || action == "cleanup")
        val context = ApplicationProvider.getApplicationContext<Context>()
        val marker = File(context.cacheDir, "course-ai-manual-fixtures.json")
        val prefix = "流量测试 · 微积分"
        val courseName = "流量测试 · 大学微积分"
        val repo = NoteRepository(context)
        if (action == "cleanup") {
            if (!marker.isFile) return@runBlocking
            val saved = JSONObject(marker.readText())
            val ids = saved.getJSONArray("notes")
            val records = (0 until ids.length()).mapNotNull { repo.get(ids.getString(it)) }
            require(records.all { it.title?.startsWith(prefix) == true && it.courseId == saved.getLong("course") })
            context.openOrCreateDatabase("board_notes.db", Context.MODE_PRIVATE, null).use { db ->
                db.setForeignKeyConstraintsEnabled(true)
                db.beginTransaction()
                try {
                    records.forEach { db.delete("notes", "id=?", arrayOf(it.id)) }
                    db.delete("courses", "id=? AND name=?", arrayOf(saved.getLong("course").toString(), courseName))
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
            records.forEach { record ->
                File(context.filesDir, record.imagePath).delete()
                val owner = MessageDigest.getInstance("SHA-256").digest(record.id.toByteArray()).joinToString("") { "%02x".format(it) }
                File(context.noBackupFilesDir, "$owner.ai-note").delete()
            }
            marker.delete()
        } else {
            check(!marker.exists()) { "Prior manual fixtures still exist" }
            val image = File.createTempFile("course-board", ".png", context.cacheDir)
            val course = repo.createCourse(courseName)
            val ids = mutableListOf<String>()
            try {
                context.assets.open("sample_board.png").use { input -> image.outputStream().use(input::copyTo) }
                val entries = listOf(
                    "上一节" to listOf("使用拉格朗日中值定理时，函数必须在闭区间上连续，并在开区间内可导。"),
                    "当前页" to listOf("拉格朗日中值定理把区间上的平均变化率和某个内点的导数联系起来。",
                        "课堂练习比较了函数整体变化和局部切线斜率的对应关系。",
                        "使用拉格朗日中值定理前要逐一检查函数满足的条件。"),
                    "下一节" to listOf("拉格朗日中值定理可以证明导数恒为零的函数在同一区间上为常数。")
                )
                for ((title, lines) in entries) {
                    val record = seed(repo, image, "$prefix · $title", lines)
                    repo.moveNotes(setOf(record.id), course)
                    ids += record.id
                    marker.writeText(JSONObject().put("course", course).put("notes", JSONArray(ids)).toString())
                }
            } finally { image.delete() }
        }
    }

    private suspend fun seed(
        repo: NoteRepository, image: File, title: String, lines: List<String>, keepLastPending: Boolean = false
    ): NoteRecord {
        val record = repo.createImage(Uri.fromFile(image))
        val request = repo.recognitionRequest(record.id, record.quad)
        val blocks = lines.mapIndexed { index, line ->
            val y = 20 + index * 60
            val polygon = listOf(listOf(20, y), listOf(320, y), listOf(320, y + 35), listOf(20, y + 35))
            JSONObject().put("id", "row-${index + 1}").put("order", index).put("type", "text")
                .put("text", line).put("confidence", .96).put("review_state", "accepted").put("polygon", JSONArray(polygon))
        }
        val input = JSONObject().put("id", record.id).put("path", record.imagePath)
            .put("width", record.width).put("height", record.height).put("orientation", "upright")
        val result = JSONObject().put("schema_version", "0.1").put("status", "ok")
            .put("image", input).put("blocks", JSONArray(blocks)).put("error", JSONObject.NULL)
        repo.saveRecognition(request, RecognitionOutcome.Success(request.source, result.toString()))
        repo.renameNote(record.id, title)
        lines.indices.forEach {
            if (!keepLastPending || it != lines.lastIndex) repo.saveBlockReview(record.id, "row-${it + 1}")
        }
        return record
    }
}
