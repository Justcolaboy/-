package com.justcolaboy.boardnote

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.ui.home.LibraryScreen
import com.justcolaboy.boardnote.ui.result.TextNoteScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class NoteShareUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun libraryShareDefaultsToText() = checkEntry(false)
    @Test fun textNoteShareDefaultsToText() = checkEntry(true)

    private fun checkEntry(textPage: Boolean) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "share-ui-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val note = runBlocking { repo.createSample().also { repo.saveSample(it.id, it.quad) } }
        try {
            compose.setContent {
                BoardNoteTheme {
                    if (textPage) TextNoteScreen(note.id, repo, onBack = {}, onSource = {})
                    else LibraryScreen(repo, null, {}, onBack = {})
                }
            }
            if (textPage) {
                compose.waitUntil(10_000) { compose.onAllNodesWithText("分享").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("分享").performClick()
            } else {
                compose.onNodeWithContentDescription("笔记操作").performClick()
                compose.onNodeWithText("分享笔记").performClick()
            }
            compose.onNodeWithText("将分享 UTF-8 文本文件。").assertExists()
            compose.onNodeWithText("同时分享原图").performClick()
            compose.onNodeWithText("将分享 ZIP 文件，包含文本和原图。").assertExists()
            compose.onNodeWithText("取消").performClick()
        } finally {
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }
}
