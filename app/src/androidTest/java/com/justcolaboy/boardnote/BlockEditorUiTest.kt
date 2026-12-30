package com.justcolaboy.boardnote

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.justcolaboy.boardnote.data.BoardSample
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.ui.result.ResultScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BlockEditorUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun drawnBlockCanChangeTypeAndMoveUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "block-editor-ui-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, database)
        val note = runBlocking { repository.createSample(BoardSample.MOCK) }
        val original = runBlocking { requireNotNull(repository.result(note)) }
        try {
            compose.setContent {
                BoardNoteTheme {
                    ResultScreen(note.id, repository, onBack = {}, onSaved = {})
                }
            }
            awaitEnabled("补框")
            compose.onNodeWithText("补框").performClick()
            compose.onNodeWithTag("manual-block-source").performTouchInput {
                swipe(
                    center - Offset(width * .12f, height * .12f),
                    center + Offset(width * .12f, height * .12f)
                )
            }
            compose.onNodeWithText("补充内容块").assertExists()
            compose.onNodeWithTag("block-type-diagram").performClick()
            compose.onNodeWithTag("manual-block-text").performTextInput("图示校验")
            compose.onNodeWithText("保存内容块").performClick()
            awaitEnabled("调整")
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("改类型").performClick()
            compose.onNodeWithTag("block-type-formula").performClick()
            compose.onNodeWithText("保存内容块").performClick()
            awaitEnabled("调整")
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("上移").performClick()
            awaitEnabled("调整")
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("下移").performClick()
            awaitEnabled("调整")
            assertEquals("formula", runBlocking {
                requireNotNull(repository.result(note)).blocks.last().type
            })
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("上移").performClick()
            awaitEnabled("调整")

            val restored = runBlocking {
                val reopened = NoteRepository(context, database)
                val saved = requireNotNull(reopened.get(note.id))
                assertEquals("complete", saved.status)
                assertEquals(note.resultJson, saved.resultJson)
                requireNotNull(reopened.result(saved))
            }
            val added = restored.blocks[restored.blocks.lastIndex - 1]
            assertEquals(original.blocks.size + 1, restored.blocks.size)
            assertEquals("formula", added.type)
            assertEquals("图示校验", added.editableText.single())
            assertEquals(original.blocks.last().id, restored.blocks.last().id)
            assertEquals(added.id, restored.readingOrder[restored.readingOrder.lastIndex - 1])
            assertEquals(4, added.polygon.size)
            assertTrue(added.polygon.all { (x, y) ->
                x > 0 && x < restored.image.width && y > 0 && y < restored.image.height
            })
            assertTrue(added.polygon[0][0] < added.polygon[2][0] && added.polygon[0][1] < added.polygon[2][1])
        } finally {
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(database)
        }
    }

    private fun awaitEnabled(label: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(label) and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
