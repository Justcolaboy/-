package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.NoteOutputCache
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InferenceResourcesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun readsLegacyAndReplacesOnlyThisNotesCache() {
        val root = folder.root
        val legacy = folder.newFile("first.note").apply { writeText("旧版摘要") }
        val cache = NoteOutputCache(root, "one", "first")
        assertEquals("旧版摘要", cache.read())
        cache.write("摘要\n要点")
        assertTrue(legacy.exists())
        assertEquals("旧版摘要", NoteOutputCache(root, "another", "first").read())
        assertEquals("摘要\n要点", cache.read())
        val next = NoteOutputCache(root, "one", "second")
        assertNull(next.read())
        val other = NoteOutputCache(root, "two", "third")
        other.write("另一篇")
        next.write("重做")
        assertNull(cache.read())
        assertEquals("重做", next.read())
        assertEquals("另一篇", other.read())
        assertEquals(3, root.listFiles()!!.size)
    }
}
