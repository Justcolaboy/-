package com.justcolaboy.boardnote
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.justcolaboy.boardnote.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File

class LocalAiQa {
    @Test fun selectedNote(): Unit = runBlocking {
        val selector = InstrumentationRegistry.getArguments().getString("noteContains")
        org.junit.Assume.assumeTrue(!selector.isNullOrBlank())
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("replay") == "true")
        val repo = NoteRepository(ctx)
        val row = repo.list().first { it.resultJson?.contains(requireNotNull(selector)) == true }
        val generated = localNote(ctx, repo, row.id)
        require(generated.summary != null && generated.keyPoints.isNotEmpty())
        File(ctx.cacheDir, "qa-generated.txt").writeText(generated.toFileText(false))
    }
}