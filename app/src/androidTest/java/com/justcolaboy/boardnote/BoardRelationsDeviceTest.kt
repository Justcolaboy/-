package com.justcolaboy.boardnote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.justcolaboy.boardnote.data.*
import com.justcolaboy.boardnote.data.model.*
import com.justcolaboy.boardnote.util.LoadedImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class BoardRelationsDeviceTest {
    @Test fun confirmReverseDeleteAndReopen(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "relations-" + UUID.randomUUID() + ".db"
        val repository = NoteRepository(context, name)
        val sample = repository.createSample(BoardSample.MOCK)
        val id = sample.id
        try {
            suspend fun reopen(): ResultDocument {
                val repo = NoteRepository(context, name)
                val saved = requireNotNull(repo.get(id))
                assertEquals(sample.resultJson, saved.resultJson)
                return requireNotNull(repo.result(saved))
            }
            val candidate = reopen().links().single()
            assertTrue(candidate.pending)
            repository.changeLink(id, LinkAction.CONFIRM, candidate)
            assertFalse(reopen().links().single().pending)
            repository.changeLink(id, LinkAction.REVERSE, reopen().links().single())
            assertEquals(candidate.edge.to, reopen().links().single().from)
            repository.changeLink(id, LinkAction.DELETE, reopen().links().single())
            assertTrue(reopen().links().isEmpty())
            repository.changeLink(id, LinkAction.ADD, BoardLink("b1", Relation("b3", "link")))
            repository.saveBlockReview(id, "b3", listOf("改字后第一行", "第二行"))
            assertTrue(textNoteFor(reopen()).toFileText(false).contains("牛顿第二定律 — 改字后第一行"))
            assertEquals("manual", reopen().links().single().edge.status)
        } finally {
            File(context.filesDir, sample.imagePath).delete()
            context.deleteDatabase(name)
        }
    }

    @Test fun detectsStraightStrokeBetweenBlocks() {
        val image = Bitmap.createBitmap(340,150,Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(android.graphics.Color.WHITE)
            val canvas = Canvas(image)
            val paint = Paint().apply { strokeWidth = 3f }
            canvas.drawLine(96f,70f,244f,70f,paint)
            fun block(id: String, x: Float) = ContentBlock(id,"text",x.toInt(),
                polygon = listOf(listOf(x,50f),listOf(x+80f,50f),listOf(x+80f,90f),listOf(x,90f)))
            val links = detectBoardLinks(LoadedImage(image,340,150,1f), listOf(block("a",10f),block("b",250f)))
            assertEquals("link",links.single().edge.type)
            assertTrue(links.single().pending)
        } finally { image.recycle() }
    }
}