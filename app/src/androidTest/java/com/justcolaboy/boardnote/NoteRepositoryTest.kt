package com.justcolaboy.boardnote

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.justcolaboy.boardnote.data.BoardSample
import com.justcolaboy.boardnote.data.NoteRepository
import com.justcolaboy.boardnote.data.RecognitionExecutor
import com.justcolaboy.boardnote.data.RecognitionOutcome
import com.justcolaboy.boardnote.data.PpOcrExecutor
import com.justcolaboy.boardnote.data.RecognitionRequest
import com.justcolaboy.boardnote.data.RecognitionSource
import com.justcolaboy.boardnote.data.decodeResultDocument
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class NoteRepositoryTest {
    companion object {
        private val ocr by lazy { PpOcrExecutor(ApplicationProvider.getApplicationContext<Context>()) }
    }

    @Test
    fun captureIsDiscardedOnlyAfterSuccessfulImport(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = "capture-qa-${UUID.randomUUID()}.db"
        val repository = NoteRepository(context, db)
        val dir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File.createTempFile("capture_", ".jpg", dir)
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        var saved: File? = null
        try {
            file.writeText("invalid")
            assertTrue(runCatching { repository.createImage(uri) }.isFailure)
            assertTrue(file.isFile)
            val bytes = context.assets.open("sample_board.png").use { it.readBytes() }
            file.writeBytes(bytes)
            val note = repository.createImage(uri)
            saved = File(context.filesDir, note.imagePath)
            assertTrue(!file.exists())
            assertTrue(bytes.contentEquals(saved.readBytes()))
            assertNotNull(repository.get(note.id))
        } finally {
            file.delete()
            saved?.delete()
            context.deleteDatabase(db)
        }
    }

    @Test
    fun versionOneNoteMigratesWithoutRewritingMachineResult(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "review-migration-${UUID.randomUUID()}.db"
        val id = "existing-note"
        val path = "notes/existing.img"
        val raw = """{"schema_version":"0.1","status":"ok","image":{"id":"$id","path":"$path","width":40,"height":30,"orientation":"upright"},"blocks":[{"id":"line-001","type":"text","polygon":[[1,1],[20,1],[20,10],[1,10]],"text":"原识别","confidence":0.8,"review_state":"pending","order":0}],"error":null}"""
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                db.execSQL(
                    "CREATE TABLE notes(id TEXT PRIMARY KEY, image_path TEXT NOT NULL, status TEXT NOT NULL, " +
                        "modified INTEGER NOT NULL, quad TEXT NOT NULL, result_json TEXT, " +
                        "sample INTEGER NOT NULL, width INTEGER NOT NULL, height INTEGER NOT NULL)"
                )
                db.execSQL("INSERT INTO notes VALUES(?, ?, 'complete', 1, '0,0,40,0,40,30,0,30', ?, 0, 40, 30)",
                    arrayOf(id, path, raw))
                db.version = 1
            }
            val repository = NoteRepository(context, name)
            val before = requireNotNull(repository.get(id))
            assertTrue(!before.textOrganized)
            assertEquals(1L, before.created)
            assertEquals(null, before.title)
            assertTrue(!before.pinned && !before.favorite && before.trashedAt == null)
            assertEquals(listOf(id), repository.recentRecognitions().map { it.id })
            assertEquals(1, repository.result(before)?.review?.needsReview)
            repository.saveBlockReview(id, "line-001", listOf("修订文字"))
            repository.saveBlockReview(id, "line-001")
            repository.saveTextOrganization(id, enabled = true)
            val reopened = NoteRepository(context, name)
            val saved = requireNotNull(reopened.get(id))
            val result = requireNotNull(reopened.result(saved))
            val line = result.blocks.single().lines.single()
            assertEquals(raw, saved.resultJson)
            assertTrue(saved.textOrganized)
            assertEquals("原识别", line.machineText)
            assertEquals("修订文字", line.displayText)
            assertEquals(0, result.review.needsReview)
            assertEquals(1, result.review.confirmed)
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun localHandwrittenPageRecognizesWideLinesAndReopens(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "long-line-qa-input.img")
        org.junit.Assume.assumeTrue("Local handwritten regression photo not supplied", source.exists())
        val database = "long-line-test-${UUID.randomUUID()}.db"
        var image: File? = null
        try {
            val repository = NoteRepository(context, database)
            val draft = repository.createImage(Uri.fromFile(source))
            image = File(context.filesDir, draft.imagePath)
            val request = repository.recognitionRequest(draft.id, draft.quad)
            val start = android.os.SystemClock.elapsedRealtime()
            val outcome = ocr.execute(request)
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - start
            assertTrue("Handwriting inference failed", outcome is RecognitionOutcome.Success)
            repository.saveRecognition(request, outcome as RecognitionOutcome.Success)

            val reopened = NoteRepository(context, database)
            val saved = requireNotNull(reopened.get(draft.id))
            val result = requireNotNull(reopened.result(saved))
            assertEquals("complete", saved.status)
            assertTrue(result.blocks.count { block -> block.text.orEmpty().count { it.isLetterOrDigit() } >= 25 } >= 10)
            assertTrue(outcome.rawJson == saved.resultJson)
            File(context.cacheDir, "long-line-qa-result.json").writeText(outcome.rawJson)
            File(context.cacheDir, "long-line-qa-elapsed-ms.txt").writeText(elapsedMs.toString())
        } finally {
            image?.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun localClassroomPhotoWhenProvided(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.filesDir, "classroom-qa-input.jpg")
        org.junit.Assume.assumeTrue("Local QA photo not supplied", source.exists())
        val database = "classroom-test-${UUID.randomUUID()}.db"
        var image: File? = null
        try {
            val repository = NoteRepository(context, database)
            val draft = repository.createImage(Uri.fromFile(source))
            image = File(context.filesDir, draft.imagePath)
            val request = repository.recognitionRequest(draft.id, listOf(
                0f, 0f, draft.width.toFloat(), 0f,
                draft.width.toFloat(), draft.height.toFloat(), 0f, draft.height.toFloat()
            ))
            val outcome = ocr.execute(request)
            assertTrue("Recognition failed: $outcome", outcome is RecognitionOutcome.Success)
            repository.saveRecognition(request, outcome as RecognitionOutcome.Success)
            val result = requireNotNull(repository.result(requireNotNull(repository.get(draft.id))))
            assertEquals(16, result.blocks.size)
            File(context.cacheDir, "classroom-qa-result.json").writeText(outcome.rawJson)
        } finally {
            image?.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun realModelRecognizesBundledHandoff(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "golden-test-${UUID.randomUUID()}.db"
        var image: File? = null
        try {
            val repository = NoteRepository(context, database)
            val sample = repository.createSample(BoardSample.HANDOFF)
            image = File(context.filesDir, sample.imagePath)
            val request = RecognitionRequest(
                RecognitionSource(sample.id, sample.imagePath, "test"),
                repository.imageUri(sample), sample.quad
            )
            val outcome = ocr.execute(request)
            assertTrue("Model failed: $outcome", outcome is RecognitionOutcome.Success)
            val result = decodeResultDocument((outcome as RecognitionOutcome.Success).rawJson, sample.id)
            assertEquals(8, result.blocks.size)
        } finally {
            image?.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun retrySavesOnlyTheMatchingDraftAndReopensResult() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "recognition-test-${UUID.randomUUID()}.db"
        val source = File(context.cacheDir, "source-${UUID.randomUUID()}.png")
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        val images = mutableListOf<File>()
        try {
            val repository = NoteRepository(context, database)
            val draft = repository.createImage(Uri.fromFile(source))
            images += File(context.filesDir, draft.imagePath)
            val other = repository.createImage(Uri.fromFile(source))
            images += File(context.filesDir, other.imagePath)
            val request = repository.recognitionRequest(draft.id, draft.quad)
            var attempts = 0
            val executor = RecognitionExecutor { input ->
                attempts++
                if (attempts == 1) {
                    RecognitionOutcome.Failure("INFERENCE_FAILED", "test failure", true)
                } else {
                    val raw = """{"schema_version":"0.1","status":"ok","image":{"id":"${input.source.noteId}","path":"${input.source.imagePath}","width":40,"height":30,"orientation":"upright"},"blocks":[{"id":"b1","type":"text","polygon":[[1,1],[20,1],[20,10],[1,10]],"text":"test","confidence":0.9,"review_state":"accepted","order":0}],"error":null}"""
                    RecognitionOutcome.Success(input.source, raw)
                }
            }
            assertTrue(executor.execute(request) is RecognitionOutcome.Failure)
            assertEquals(null, repository.get(draft.id)?.resultJson)
            val success = executor.execute(request) as RecognitionOutcome.Success
            val otherRequest = repository.recognitionRequest(other.id, other.quad)
            val rejected = runCatching { repository.saveRecognition(otherRequest, success) }.isFailure
            assertTrue(rejected)
            repository.saveRecognition(request, success)
            assertTrue(runCatching { repository.saveRecognition(request, success) }.isFailure)
            val reopened = NoteRepository(context, database)
            val restored = requireNotNull(reopened.get(draft.id))
            assertEquals("complete", restored.status)
            assertEquals("test", reopened.result(restored)?.blocks?.single()?.text)
            assertEquals(null, reopened.get(other.id)?.resultJson)
            assertEquals(2, reopened.list().size)
        } finally {
            images.forEach { it.delete() }
            source.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun realHandoffPairKeepsOriginalImageAndResultAfterReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "handoff-test-${UUID.randomUUID()}.db"
        var storedImage: File? = null
        try {
            val repository = NoteRepository(context, database)
            val draft = repository.createSample(BoardSample.HANDOFF)
            storedImage = File(context.filesDir, draft.imagePath)
            repository.saveSample(draft.id, draft.quad)

            val reopened = NoteRepository(context, database)
            val restored = requireNotNull(reopened.get(draft.id))
            val document = requireNotNull(reopened.result(restored))
            val image = requireNotNull(ImageLoader.load(context, reopened.imageUri(restored)))
            assertEquals("complete", restored.status)
            assertEquals(draft.resultJson, restored.resultJson)
            assertEquals(document.image.width, image.originalWidth)
            assertEquals(document.image.height, image.originalHeight)
            assertEquals(8, document.blocks.size)
        } finally {
            storedImage?.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun sampleBindingAndQuadSurviveRepositoryRecreation() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "note-test-${UUID.randomUUID()}.db"
        var storedImage: File? = null
        try {
            val first = NoteRepository(context, database)
            val draft = first.createSample()
            storedImage = File(context.filesDir, draft.imagePath)
            assertEquals("draft", draft.status)
            assertTrue(draft.sample)

            val savedQuad = listOf(1f, 2f, 100f, 2f, 100f, 80f, 1f, 80f)
            first.saveSample(draft.id, savedQuad)
            first.saveSample(draft.id, savedQuad)

            val reopened = NoteRepository(context, database)
            val restored = reopened.get(draft.id)
            assertNotNull(restored)
            assertEquals("complete", restored!!.status)
            assertEquals(savedQuad, restored.quad)
            assertTrue(restored.resultJson!!.contains("\"schema_version\": \"0.1\""))
            assertEquals(1, reopened.list().size)
        } finally {
            storedImage?.delete()
            context.deleteDatabase(database)
        }
    }

    @Test
    fun ordinaryImageDraftReopensWithoutSampleJson() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = "draft-test-${UUID.randomUUID()}.db"
        val source = File(context.cacheDir, "source-${UUID.randomUUID()}.png")
        val bitmap = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888)
        source.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        var storedImage: File? = null
        try {
            val repository = NoteRepository(context, database)
            val draft = repository.createImage(Uri.fromFile(source))
            storedImage = File(context.filesDir, draft.imagePath)
            assertEquals(listOf(0f, 0f, 40f, 0f, 40f, 30f, 0f, 30f), draft.quad)
            val custom = listOf(3f, 2f, 37f, 2f, 37f, 28f, 3f, 28f)
            repository.saveDraft(draft.id, custom)
            assertEquals("draft", draft.status)
            assertEquals(false, draft.sample)
            assertEquals(null, draft.resultJson)

            val reopened = NoteRepository(context, database).get(draft.id)
            assertNotNull(reopened)
            assertEquals(draft.id, reopened!!.id)
            assertEquals(custom, reopened.quad)
            assertEquals(null, reopened.resultJson)
            assertEquals(1, NoteRepository(context, database).list().size)
        } finally {
            storedImage?.delete()
            source.delete()
            context.deleteDatabase(database)
        }
    }
}
