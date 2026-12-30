package com.justcolaboy.boardnote

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import com.justcolaboy.boardnote.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class WorkbenchUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun workbenchReopensInDarkThemeAndLinksToLibrary() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "workbench-ui-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, name)
        var chosenTheme = ThemeMode.Light
        try {
            compose.setContent {
                var theme by remember { mutableStateOf(chosenTheme) }
                BoardNoteTheme(darkTheme = theme == ThemeMode.Dark) {
                    BoardNoteApp(theme, {
                        theme = it
                        chosenTheme = it
                    }, repositoryOverride = repository)
                }
            }
            compose.onNodeWithText("拍摄板书").assertExists()
            compose.onNodeWithText("相册导入").assertExists()
            compose.onNodeWithText("离线识别").assertDoesNotExist()
            compose.onNodeWithTag("tab-home").assertIsSelected()
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("tab-settings").assertIsSelected()
            compose.onNodeWithText("外观").assertExists()
            compose.onNodeWithText("深色").performClick()
            compose.runOnIdle { assertEquals(ThemeMode.Dark, chosenTheme) }
            compose.onNodeWithTag("tab-home").performClick()
            compose.onNodeWithTag("tab-home").assertIsSelected()
            compose.onNodeWithText("课堂学习助手").assertExists()
            compose.onNodeWithText("拍摄板书").assertExists()
            compose.onNodeWithTag("tab-library").performClick()
            compose.onNodeWithTag("tab-library").assertIsSelected()
            compose.onNode(hasSetTextAction()).performTextInput("微积分")
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.waitUntil(5000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("tab-settings")).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("tab-library").performClick()
            compose.onNodeWithText("微积分").assertExists()
        } finally {
            context.deleteDatabase(name)
        }
    }
}
