package com.justcolaboy.boardnote

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.decodeResultDocument
import com.justcolaboy.boardnote.data.exportArchive
import com.justcolaboy.boardnote.data.textNoteFor
import com.justcolaboy.boardnote.ui.result.ResultScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class RealBoardLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun classroomPhotoReadingOrderAndEditedArchive() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assumeTrue(InstrumentationRegistry.getArguments().getString("classroom11") == "true")
        val photo = File(context.cacheDir, "board-layout-classroom-11.jpg")
        check(photo.isFile) { "Place the classroom-11 photo in the app cache before running this test" }
        val database = "real-board-layout-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, database)
        val record = runBlocking { repository.createImage(Uri.fromFile(photo)) }
        val zipFile = File.createTempFile("real-board-layout", ".zip", context.cacheDir)
        try {
            assertEquals(1440, record.width)
            assertEquals(966, record.height)
            val initial = runBlocking {
                val quad = listOf(65f, 390f, 1345f, 390f, 1345f, 965f, 65f, 965f)
                val request = repository.recognitionRequest(record.id, quad)
                val outcome = PpOcrExecutor(context).execute(request)
                check(outcome is RecognitionOutcome.Success) { outcome.toString() }
                repository.saveRecognition(request, outcome)
                requireNotNull(repository.result(requireNotNull(repository.get(record.id))))
            }
            val left = initial.blocks.filter { it.polygon.map { p -> p[0] }.average() < 665 }
            val right = initial.blocks.filter { it.polygon.map { p -> p[0] }.average() > 700 }
            assertTrue("Sample must contain both handwritten columns", left.size >= 4 && right.size >= 4)
            assertTrue("The left column must finish before the right column starts", left.last().order < right.first().order)
            assertEquals(initial.blocks.map { it.id }, initial.readingOrder)
            Log.i("RealBoardLayout", "OCR blocks=${initial.blocks.size}, left=${left.size}, right=${right.size}, boundary=${left.last().order}/${right.first().order}")

            val openCount = mutableIntStateOf(0)
            compose.setContent {
                BoardNoteTheme(darkTheme = false) {
                    key(openCount.intValue) {
                        val opened = remember { NoteRepository(context, database) }
                        ResultScreen(record.id, opened, {}, {}, {})
                    }
                }
            }
            awaitText("补框")
            compose.onNodeWithText("补框").performClick()
            compose.onNodeWithTag("manual-block-source").performTouchInput {
                val scale = minOf(width / 1440f, height / 966f)
                val topLeft = Offset((width - 1440f * scale) / 2, (height - 966f * scale) / 2)
                swipe(topLeft + Offset(1090f, 490f) * scale, topLeft + Offset(1280f, 760f) * scale, 500)
            }
            awaitText("补充内容块")
            compose.onNodeWithTag("block-type-formula").performClick()
            compose.onNodeWithText("保存内容块").performClick()
            awaitText("调整")
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("改类型").performClick()
            compose.onNodeWithTag("block-type-diagram").performClick()
            compose.onNodeWithText("保存内容块").performClick()
            awaitText("调整")
            compose.onNodeWithText("调整").performClick()
            compose.onNodeWithText("上移").performClick()

            compose.waitUntil(12_000) {
                runBlocking {
                    repository.result(requireNotNull(repository.get(record.id)))?.blocks?.getOrNull(initial.blocks.lastIndex)?.type == "diagram"
                }
            }
            compose.runOnIdle { openCount.intValue++ }
            awaitText("补框")
            val reopened = runBlocking {
                val repo = NoteRepository(context, database)
                val saved = requireNotNull(repo.get(record.id))
                val result = requireNotNull(repo.result(saved))
                assertEquals(initial, decodeResultDocument(requireNotNull(saved.resultJson), record.id))
                exportArchive(context, repo, saved.id, textNoteFor(result), Uri.fromFile(zipFile), false)
                result
            }
            val manual = reopened.blocks.single { it.id.startsWith("manual-") }
            assertEquals("diagram", manual.type)
            assertEquals(initial.blocks.size, manual.order)
            assertEquals(initial.blocks.dropLast(1).map { it.id } + manual.id + initial.blocks.last().id, reopened.readingOrder)
            assertTrue(manual.polygon.minOf { it[0] } in 1075f..1130f)
            assertTrue(manual.polygon.maxOf { it[0] } in 1260f..1300f)
            ZipFile(zipFile).use { zip ->
                fun read(name: String) = zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() }
                val exported = decodeResultDocument(read("result.json"), record.id)
                assertEquals(reopened.readingOrder, exported.readingOrder)
                assertEquals(reopened.blocks, exported.blocks.map { it.copy(crop = null) })
                val written = exported.blocks.single { it.id == manual.id }
                val crop = zip.getInputStream(zip.getEntry(requireNotNull(written.crop))).use { BitmapFactory.decodeStream(it) }
                assertTrue(crop.width in 140..225 && crop.height in 205..305)
                crop.recycle()
                assertTrue(read("notes.md").contains("### 第 ${manual.order} 块 · 图示\n\n![板书裁片 ${manual.order}](${written.crop})"))
                Log.i("RealBoardLayout", "Reopened ${reopened.blocks.size} blocks. Added diagram at position ${manual.order}. Export ZIP has ${zip.size()} entries.")
            }
        } finally {
            zipFile.delete()
            File(context.filesDir, record.imagePath).delete()
            context.deleteDatabase(database)
        }
    }

    private fun awaitText(text: String) {
        compose.waitUntil(12_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
