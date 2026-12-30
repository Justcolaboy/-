package com.justcolaboy.boardnote

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.ui.result.ResultScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class LessonEvidenceUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun evidenceOpensExactPageAndHighlightsBlock() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "lesson-ui-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val notes = mutableListOf<NoteRecord>()
        val image = File.createTempFile("lesson", ".png", context.cacheDir)
        try {
            runBlocking {
                context.assets.open("sample_board.png").use { input -> image.outputStream().use(input::copyTo) }
                repeat(2) { index ->
                    val n = repo.createImage(Uri.fromFile(image)).also(notes::add)
                    val request = repo.recognitionRequest(n.id, n.quad)
                    val block = JSONObject().put("id", "row-${index + 1}").put("type", "text")
                        .put("order", 0).put("text", if (index == 0) "行列式展开定理" else "a11A11+a12A12+a13A13").put("confidence", .99)
                        .put("review_state", "accepted")
                        .put("polygon", JSONArray(listOf(listOf(20,20), listOf(320,20), listOf(320,55), listOf(20,55))))
                    val raw = JSONObject().put("schema_version", "0.1").put("status", "ok")
                        .put("image", JSONObject().put("id", n.id).put("path", n.imagePath)
                            .put("width", n.width).put("height", n.height).put("orientation", "upright"))
                        .put("blocks", JSONArray().put(block)).put("error", JSONObject.NULL)
                    repo.saveRecognition(request, RecognitionOutcome.Success(request.source, raw.toString()))
                    if (index == 1) repo.changeContentBlockType(n.id, "row-2", "formula")
                    repo.renameNote(n.id, if (index == 0) "定义页" else "例题页")
                }
                val course = repo.createCourse("线代")
                repo.moveNotes(notes.map { it.id }.toSet(), course)
                repo.orderLesson(repo.createLesson(course, "行列式"), notes.map { it.id })
                assertTrue("纯公式不应自动匹配数字片段", repo.lessonEvidence(notes[1].id, "row-2").isEmpty())
            }
            var page by mutableStateOf(notes[1].id)
            var block by mutableStateOf<String?>(null)
            var target by mutableStateOf<Pair<String, String>?>(null)
            compose.setContent {
                BoardNoteTheme {
                    key(page) {
                        ResultScreen(page, repo, {}, {}, focusBlockId = block, onEvidenceSource = { id, b ->
                            target = id to b
                            page = id
                            block = b
                        })
                    }
                }
            }
            compose.waitUntil(15_000) { compose.onAllNodesWithText("这一步为什么").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("这一步为什么").performClick()
            try {
                compose.waitUntil(15_000) {
                    compose.onAllNodesWithText("本课程原文关键词").fetchSemanticsNodes().isNotEmpty()
                }
            } catch (failure: Exception) {
                throw AssertionError("关键词弹窗未出现。当前语义：\n" +
                    compose.onRoot(useUnmergedTree = true).printToString(), failure)
            }
            compose.onNodeWithText("本课程原文关键词").performTextInput("行列式展开定理")
            compose.onNodeWithText("查找已核对原文").performClick()
            compose.waitUntil(15_000) { compose.onAllNodesWithText("定义页 · 行列式展开定理").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("定义页 · 行列式展开定理").performClick()
            compose.runOnIdle { assertEquals(notes[0].id to "row-1", target) }
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("manual-block-source").fetchSemanticsNodes().isNotEmpty() }
            val pixels = compose.onNodeWithTag("manual-block-source").captureToImage().toPixelMap()
            assertTrue((0 until pixels.height).any { y -> (0 until pixels.width).any { x -> pixels[x,y] == Color(0xFFB5F5FF) } })
            compose.onNodeWithText("这一步为什么").assertDoesNotExist()
        } finally {
            image.delete()
            notes.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }
}
