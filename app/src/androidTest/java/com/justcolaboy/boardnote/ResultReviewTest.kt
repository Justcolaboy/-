package com.justcolaboy.boardnote

import android.content.Context
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.justcolaboy.boardnote.data.BoardSample
import com.justcolaboy.boardnote.data.CloudAiSettings
import com.justcolaboy.boardnote.data.loadCloudAiSettings
import com.justcolaboy.boardnote.data.saveCloudAiSettings
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.localNote
import com.justcolaboy.boardnote.ui.result.ResultScreen
import com.justcolaboy.boardnote.ui.result.TextNoteScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ResultReviewTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun organizesTextNoteAndLinksToTheSourceBlock() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val arguments = InstrumentationRegistry.getArguments()
        val server = arguments.getString("noteAiTestServer").orEmpty()
        val token = arguments.getString("noteAiTestToken").orEmpty()
        org.junit.Assume.assumeTrue(server.startsWith("http://127.0.0.1:") && token.isNotBlank())
        val previousSettings = loadCloudAiSettings(context)
        val name = "text-note-ui-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, name)
        val draft = runBlocking { repository.createSample(BoardSample.MOCK) }
        try {
            val result = runBlocking { requireNotNull(repository.result(draft)) }
            saveCloudAiSettings(context, CloudAiSettings(server, token))
            var sourceId: String? = null
            compose.setContent {
                BoardNoteTheme {
                    TextNoteScreen(draft.id, repository, onBack = {}, onSource = { sourceId = it })
                }
            }
            waitForText("AI 整理")
            compose.onNodeWithText("AI 整理").performClick()
            compose.onNodeWithText("开始整理").performClick()
            compose.waitUntil(timeoutMillis = 65_000) {
                compose.onAllNodesWithText("摘要").fetchSemanticsNodes().isNotEmpty()
            }
            val summary = requireNotNull(runBlocking { localNote(context, repository, draft.id) }.summary)
            check(result.blocks.any { it.id == summary.blockId })
            compose.onAllNodes(hasClickAction() and hasText(summary.text))[0].performClick()
            compose.runOnIdle { assertEquals(summary.blockId, sourceId) }
            compose.onNodeWithText("导出").performClick()
            waitForText("纯文本（.txt）")
            waitForText("Markdown（.md）")

            val saved = runBlocking { requireNotNull(NoteRepository(context, name).get(draft.id)) }
            assertEquals(true, saved.textOrganized)
            assertEquals(draft.resultJson, saved.resultJson)
        } finally {
            saveCloudAiSettings(context, previousSettings)
            val owner = java.security.MessageDigest.getInstance("SHA-256").digest(draft.id.toByteArray())
                .joinToString("") { "%02x".format(it) }
            File(context.noBackupFilesDir, "$owner.ai-note").delete()
            File(context.filesDir, draft.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun editAndConfirmPendingBlocksInResultScreen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "review-ui-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, name)
        val draft = runBlocking { repository.createSample(BoardSample.HANDOFF) }
        try {
            val original = runBlocking { requireNotNull(repository.result(draft)) }
            val firstPending = original.blocks.first { it.status == "needs_review" }
            val secondPending = original.blocks.filter { it.status == "needs_review" }[1]
            compose.setContent {
                BoardNoteTheme {
                    ResultScreen(draft.id, repository, onBack = {}, onSaved = {})
                }
            }
            waitForText("待核对 4 项")
            compose.onNodeWithText("待核对 4 项").performClick()
            waitForText("改字")
            compose.onNodeWithText("改字").performClick()
            compose.onNode(hasSetTextAction()).performTextReplacement("人工核对后的文字")
            compose.onNodeWithText("保存并确认").performClick()
            waitForText("待核对 3 项")
            waitForText("确认当前内容")
            compose.onNodeWithText("确认当前内容").performClick()
            waitForText("待核对 2 项")

            runBlocking {
                val reopened = NoteRepository(context, name)
                val saved = requireNotNull(reopened.get(draft.id))
                val result = requireNotNull(reopened.result(saved))
                val edited = result.blocks.single { it.id == firstPending.id }
                val confirmed = result.blocks.single { it.id == secondPending.id }
                assertEquals("complete", saved.status)
                assertEquals(draft.resultJson, saved.resultJson)
                assertEquals("人工核对后的文字", edited.lines.single().humanText)
                assertEquals(firstPending.lines.single().machineText, edited.lines.single().machineText)
                assertEquals(firstPending.polygon, edited.polygon)
                assertEquals("confirmed", confirmed.status)
                assertEquals(null, confirmed.lines.single().humanText)
                assertEquals(2, result.review.confirmed)
            }
        } finally {
            File(context.filesDir, draft.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(timeoutMillis = 10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
