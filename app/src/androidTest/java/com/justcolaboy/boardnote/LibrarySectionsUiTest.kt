package com.justcolaboy.boardnote

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import com.justcolaboy.boardnote.ui.theme.ThemeMode
import com.justcolaboy.boardnote.ui.home.LibraryScreen
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class LibrarySectionsUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun createDestinationDoesNotMoveUntilSelected() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "destination-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val note = runBlocking { repo.createSample().also { repo.saveSample(it.id, it.quad) } }
        try {
            compose.setContent { BoardNoteTheme { LibraryScreen(repo, null, {}, onBack = {}) } }
            compose.onNodeWithContentDescription("笔记操作").performClick()
            compose.onNodeWithText("移动到课程").performClick()
            compose.onNodeWithText("＋ 新建课程").performClick()
            compose.onNodeWithText("课程名称").performTextInput("线代")
            compose.onNodeWithText("创建课程").performClick()
            compose.waitUntil(10000) {
                compose.onAllNodesWithText("线代").fetchSemanticsNodes().isNotEmpty()
            }
            assertEquals(null, runBlocking { repo.get(note.id)?.courseId })
            compose.onNodeWithText("线代").performClick()
            compose.waitUntil(10000) { runBlocking { repo.get(note.id)?.courseId != null } }
        } finally {
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun overflowOpensTrash() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "shortcut-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        try {
            compose.setContent { BoardNoteTheme { LibraryScreen(repo, null, {}, onBack = {}) } }
            compose.onNodeWithContentDescription("笔记库选项").performClick()
            compose.onNodeWithText("回收站").performClick()
            compose.onNodeWithText("回收站为空。").assertExists()
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun deleteModeSelectsOnlyMatchingNotesAndDrafts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "delete-mode-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val records = runBlocking {
            List(3) { index -> repo.createSample().also {
                repo.renameNote(it.id, if (index < 2) "本次测试$index" else "保留笔记")
                if (index == 0) repo.saveSample(it.id, it.quad)
            } }
        }
        try {
            compose.setContent { BoardNoteTheme { LibraryScreen(repo, null, {}, onBack = {}) } }
            compose.onNodeWithContentDescription("进入删除模式").performClick()
            compose.onNodeWithText("删除所选").assertIsNotEnabled()
            compose.onNodeWithText("搜索笔记或资料").performTextInput("本次测试")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("2 份笔记").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("全选").performClick()
            compose.onNodeWithText("取消全选").performClick()
            compose.onNodeWithText("删除所选").assertIsNotEnabled()
            compose.onNodeWithText("全选").performClick()
            compose.onNodeWithText("删除所选").performClick()
            compose.onNodeWithText("2 份笔记可从回收站恢复。").assertExists()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("删除所选").performClick()
            compose.onNodeWithText("移入回收站").performClick()
            compose.waitUntil(10_000) { runBlocking { repo.list(true).size == 2 } }
            assertEquals(records.take(2).map { it.id }.toSet(), runBlocking { repo.list(true).map { it.id }.toSet() })
            assertEquals(listOf(records.last().id), runBlocking { repo.list().map { it.id } })
        } finally {
            records.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }

    @Test fun permanentDeletionKeepsSelectionOnCancelAndOtherNotesRecoverable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "delete-selected-ui-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val records = runBlocking { List(4) { repo.createSample(BoardSample.MOCK) } }
        try {
            runBlocking {
                records.forEachIndexed { i, note ->
                    repo.renameNote(note.id, if (i in 1..2) "待删$i" else "保留$i")
                }
                repo.setTrashed(records.map { it.id }.toSet(), true)
            }
            compose.setContent { BoardNoteTheme { LibraryScreen(repo, null, {}, onBack = {}) } }
            compose.onNodeWithContentDescription("笔记库选项").performClick()
            compose.onNodeWithText("回收站").performClick()
            compose.onNodeWithTag("library-grid").performScrollToNode(hasTestTag("note-${records[0].id}"))
            val firstMenu = hasContentDescription("回收站笔记操作") and hasAnyAncestor(hasTestTag("note-${records[0].id}"))
            compose.onNode(firstMenu).performClick()
            compose.onNodeWithText("永久删除").performClick()
            compose.onNodeWithText("将永久删除「保留0」。此操作不可恢复。").assertExists()
            compose.onNodeWithText("取消").performClick()
            assertEquals(4, runBlocking { repo.list(true).size })
            compose.onNode(firstMenu).performClick()
            compose.onNodeWithText("永久删除").performClick()
            compose.onNodeWithText("确认永久删除").performClick()
            compose.waitUntil(10_000) { runBlocking { repo.list(true).size == 3 } }
            compose.onNodeWithContentDescription("笔记库选项").performClick()
            compose.onNodeWithText("多选").performClick()
            compose.onNodeWithText("搜索标题、正文或知识点").performTextInput("待删")
            compose.waitUntil(10_000) { compose.onAllNodesWithText("待删1").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("待删1").performClick()
            compose.onNodeWithTag("library-grid").performScrollToNode(hasTestTag("note-${records[2].id}"))
            compose.onNodeWithTag("note-${records[2].id}").performClick()
            compose.onNodeWithText("永久删除所选").performClick()
            compose.onNodeWithText("将永久删除所选的 2 份笔记。此操作不可恢复。").assertExists()
            compose.onNodeWithText("取消").performClick()
            compose.onNodeWithText("永久删除所选").performClick()
            compose.onNodeWithText("确认永久删除").performClick()
            compose.waitUntil(10_000) { runBlocking { repo.list(true).size == 1 } }
            compose.onNodeWithText("恢复").performClick()
            compose.waitUntil(10_000) { runBlocking { repo.list(true).isEmpty() } }
            assertEquals(1, runBlocking { repo.list().size })
        } finally {
            records.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }

    @Test fun emptyTrashRequiresConfirmationAndIgnoresSearch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "trash-ui-${UUID.randomUUID()}.db"
        val repo = NoteRepository(context, name)
        val records = runBlocking { List(2) { repo.createSample(BoardSample.MOCK) } }
        try {
            runBlocking {
                records.forEachIndexed { i, note -> repo.renameNote(note.id, "测试笔记$i") }
                repo.setTrashed(records.map { it.id }.toSet(), true)
            }
            compose.setContent { BoardNoteTheme { LibraryScreen(repo, null, {}, onBack = {}) } }
            compose.onNodeWithContentDescription("笔记库选项").performClick()
            compose.onNodeWithText("回收站").performClick()
            compose.onNodeWithText("搜索标题、正文或知识点").performTextInput("测试笔记0")
            compose.onNodeWithText("清空回收站").performClick()
            compose.onNodeWithText("将永久删除回收站中的 2 份笔记。此操作不可恢复。").assertExists()
            compose.onNodeWithText("取消").performClick()
            assertEquals(2, runBlocking { repo.list(true).size })
            compose.onNodeWithText("清空回收站").performClick()
            compose.onNodeWithText("永久删除").performClick()
            compose.waitUntil(10_000) { runBlocking { repo.list(true).isEmpty() } }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("回收站为空。").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("清空回收站").assertDoesNotExist()
        } finally {
            records.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(name)
        }
    }

    @Test fun sectionsAreExclusiveAndRecentOrderSurvivesTabSwitches() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val suffix = UUID.randomUUID().toString()
        val database = "sections-$suffix.db"
        val preferences = "sections-$suffix"
        val repo = NoteRepository(context, database)
        val records = mutableListOf<NoteRecord>()
        try {
            val courses = runBlocking {
                val physics = repo.createCourse("物理")
                val math = repo.createCourse("数学")
                repeat(3) { records.add(repo.createSample(BoardSample.MOCK)) }
                listOf("物理收藏", "物理普通", "数学收藏").forEachIndexed { i, title ->
                    repo.renameNote(records[i].id, title)
                }
                repo.moveNotes(setOf(records[0].id, records[1].id), physics)
                repo.moveNotes(setOf(records[2].id), math)
                repo.toggleFavorite(records[0].id, true)
                repo.toggleFavorite(records[2].id, true)
                physics to math
            }
            var restart by mutableIntStateOf(0)
            compose.setContent {
                key(restart) {
                    BoardNoteTheme {
                        BoardNoteApp(ThemeMode.Light, {}, repo, libraryPreferencesName = preferences)
                    }
                }
            }
            fun section(id: Long) {
                compose.onNodeWithTag("library-sections").performScrollToNode(hasTestTag("section-$id"))
                compose.onNodeWithTag("section-$id").performClick()
                compose.onNodeWithTag("section-$id").assertIsSelected()
            }
            fun awaitTitle(title: String) {
                compose.waitUntil(10_000) {
                    compose.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty()
                }
            }
            compose.onNodeWithTag("tab-library").performClick()
            section(courses.first)
            awaitTitle("物理普通")
            compose.onNodeWithText("物理收藏").assertExists()
            compose.onNodeWithText("数学收藏").assertDoesNotExist()
            section(SECTION_FAVORITES)
            awaitTitle("数学收藏")
            compose.onNodeWithText("物理收藏").assertExists()
            compose.onNodeWithText("物理普通").assertDoesNotExist()
            section(courses.second)
            awaitTitle("数学收藏")
            section(courses.first)
            awaitTitle("物理普通")
            val stored = context.getSharedPreferences(preferences, Context.MODE_PRIVATE)
                .getString("recent", "").orEmpty().split(",").mapNotNull { it.toLongOrNull() }
            assertEquals(listOf(courses.first, courses.second), stored)
            val ordered = orderedLibrarySections(runBlocking { repo.courses() }, stored)
            assertEquals(listOf(SECTION_ALL, SECTION_FAVORITES, courses.first, courses.second), ordered.take(4))
            compose.onNode(hasSetTextAction()).performTextInput("物理搜")
            compose.onNode(hasSetTextAction()).performImeAction()
            compose.onNodeWithTag("tab-settings").performClick()
            compose.onNodeWithTag("tab-library").performClick()
            compose.onNodeWithTag("section-${courses.first}").assertIsSelected()
            compose.onNodeWithText("物理搜").assertExists()
            section(SECTION_FAVORITES)
            compose.onNodeWithText("物理搜").assertDoesNotExist()
            awaitTitle("数学收藏")
            compose.onNodeWithText("物理普通").assertDoesNotExist()
            compose.runOnIdle { restart++ }
            compose.onNodeWithTag("tab-library").performClick()
            compose.onNodeWithTag("section-${SECTION_ALL}").assertIsSelected()
            compose.onNodeWithTag("library-sections").performScrollToNode(hasTestTag("section-${courses.first}"))
            val all = compose.onNodeWithTag("section-${SECTION_ALL}").getUnclippedBoundsInRoot()
            val favorites = compose.onNodeWithTag("section-${SECTION_FAVORITES}").getUnclippedBoundsInRoot()
            val recent = compose.onNodeWithTag("section-${courses.first}").getUnclippedBoundsInRoot()
            org.junit.Assert.assertTrue(all.left < favorites.left && favorites.left < recent.left)
        } finally {
            records.forEach { File(context.filesDir, it.imagePath).delete() }
            context.deleteDatabase(database)
            context.deleteSharedPreferences(preferences)
        }
    }
}
