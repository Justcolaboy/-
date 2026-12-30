package com.justcolaboy.boardnote

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.content.Context
import android.net.Uri
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.RecognitionExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.analyzeBoardCapture
import com.justcolaboy.boardnote.ui.board.BoardConfirmScreen
import com.justcolaboy.boardnote.ui.theme.BoardNoteTheme
import com.justcolaboy.boardnote.util.LoadedImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class BoardCaptureAssessmentTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun autoSelectCanBeOverriddenAndAnExistingFullFrameIsPreserved() {
        withBoard { bitmap, _ ->
            val context = ApplicationProvider.getApplicationContext<Context>()
            val database = "board-capture-${UUID.randomUUID()}.db"
            val image = File.createTempFile("board-capture", ".png", context.cacheDir)
            image.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            val repo = NoteRepository(context, database)
            val note = runBlocking { repo.createImage(Uri.fromFile(image)) }
            val fresh = mutableStateOf(true)
            fun savedQuad() = runBlocking { requireNotNull(repo.get(note.id)).quad }
            try {
                compose.setContent {
                    BoardNoteTheme {
                        key(fresh.value) {
                            BoardConfirmScreen(note.id, repo, {}, {}, {}, autoSelect = fresh.value)
                        }
                    }
                }
                compose.waitUntil(12_000) { savedQuad() != note.quad }
                val autoQuad = savedQuad()
                compose.onNodeWithText("使用全图").performClick()
                compose.waitUntil(12_000) { savedQuad() == note.quad }
                compose.runOnIdle { fresh.value = false }
                compose.onNodeWithText("开始识别").assertExists()
                compose.onNodeWithText("已识别板面，可拖动四角微调").assertDoesNotExist()
                assertEquals(note.quad, savedQuad())
                compose.waitUntil(12_000) {
                    compose.onAllNodes(hasText("自动选板") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
                }
                compose.onNodeWithText("自动选板").performClick()
                compose.waitUntil(12_000) { savedQuad() == autoQuad }
            } finally {
                image.delete()
                File(context.filesDir, note.imagePath).delete()
                context.deleteDatabase(database)
            }
        }
    }

    @Test
    fun failedRecognitionSaveRetriesWithoutRunningOcrAgain() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "recognition-save-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, name)
        val fixture = File.createTempFile("board-retry", ".png", context.cacheDir)
        val calls = AtomicInteger()
        context.assets.open("sample_board.png").use { input -> fixture.outputStream().use(input::copyTo) }
        val note = runBlocking { repository.createImage(Uri.fromFile(fixture)) }
        fun sql(statement: String) = context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { it.execSQL(statement) }
        try {
            sql("CREATE TRIGGER blocked_result BEFORE UPDATE OF result_json ON notes " +
                "BEGIN SELECT RAISE(ABORT, 'No space left on device'); END")
            val executor = RecognitionExecutor { request ->
                calls.incrementAndGet()
                val raw = """{"schema_version":"0.1","status":"ok","image":{"id":"${note.id}","path":"${note.imagePath}","width":${note.width},"height":${note.height},"orientation":"upright"},
                    "blocks":[{"id":"line-1","type":"text","order":0,"text":"待保存的结果","confidence":0.95,"review_state":"accepted","polygon":[[10,10],[80,10],[80,30],[10,30]]}],"error":null}"""
                RecognitionOutcome.Success(request.source, raw)
            }
            compose.setContent {
                BoardNoteTheme { BoardConfirmScreen(note.id, repository, {}, {}, {}, executor = executor) }
            }
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("开始识别") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("开始识别").performScrollTo().performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasText("重试保存识别结果") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            assertEquals("draft", runBlocking { repository.get(note.id)?.status })
            assertEquals(1, calls.get())
            sql("DROP TRIGGER blocked_result")
            compose.onNodeWithText("重试保存识别结果").performScrollTo().performClick()
            compose.waitUntil(10_000) { runBlocking { repository.get(note.id)?.status == "complete" } }
            assertEquals(1, calls.get())
            assertEquals("待保存的结果", runBlocking {
                repository.get(note.id)?.let { repository.result(it) }?.blocks?.single()?.text
            })
        } finally {
            fixture.delete()
            File(context.filesDir, note.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun suggestsTheWholeBoardAndKeepsClearChalkUnflagged() {
        withBoard { bitmap, _ ->
            val result = analyzeBoardCapture(LoadedImage(bitmap, 1600, 1200, .5f))
            val quad = requireNotNull(result.suggestedQuad)
            assertTrue(quad[0] in 75f..160f && quad[1] in 65f..135f)
            assertTrue(quad[4] in 1440f..1530f && quad[5] in 1065f..1140f)
            assertFalse(result.quality(quad).isBlurry)
            assertFalse(result.quality(quad).hasGlare)
        }
    }

    @Test
    fun flagsOpticalQualityProblemsWithoutCroppingAnAmbiguousPhoto() {
        withBoard { bitmap, canvas ->
            val paint = Paint().apply {
                shader = RadialGradient(470f, 315f, 80f,
                    intArrayOf(Color.WHITE, Color.argb(230, 240, 240, 228), Color.TRANSPARENT),
                    floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
            }
            canvas.drawCircle(470f, 315f, 80f, paint)
            val reflection = analyzeBoardCapture(LoadedImage(bitmap, 800, 600, 1f))
            val full = listOf(0f, 0f, 800f, 0f, 800f, 600f, 0f, 600f)
            val board = listOf(65f, 55f, 735f, 55f, 735f, 545f, 65f, 545f)
            assertTrue(reflection.quality(board).hasGlare)

            val rgba = Mat()
            val blurred = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
            try {
                Utils.bitmapToMat(bitmap, rgba)
                Imgproc.GaussianBlur(rgba, rgba, Size(0.0, 0.0), 3.5)
                Utils.matToBitmap(rgba, blurred)
                assertTrue(analyzeBoardCapture(LoadedImage(blurred, 800, 600, 1f)).quality(board).isBlurry)
                canvas.drawColor(Color.rgb(222, 222, 218))
                val uniform = analyzeBoardCapture(LoadedImage(bitmap, 800, 600, 1f))
                assertNull(uniform.suggestedQuad)
                assertFalse(uniform.quality(full).isBlurry)
                assertFalse(uniform.quality(full).hasGlare)
            } finally {
                blurred.recycle()
                rgba.release()
            }
        }
    }

    private fun withBoard(run: (Bitmap, Canvas) -> Unit) {
        val bitmap = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.rgb(220, 218, 206))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(43, 83, 64) }
            canvas.drawRect(65f, 55f, 735f, 545f, paint)
            paint.color = Color.rgb(206, 209, 202)
            paint.textSize = 24f
            for (row in 0 until 12) {
                canvas.drawText("Method f(x + 1) + 2y = 40,  conditions and results", 117f, 115f + 34f * row, paint)
            }
            run(bitmap, canvas)
        } finally { bitmap.recycle() }
    }
}
