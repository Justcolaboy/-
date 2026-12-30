package com.justcolaboy.boardnote.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

internal fun ownedNoteCache(root: File, id: String): File {
    val owner = MessageDigest.getInstance("SHA-256").digest(id.toByteArray())
        .joinToString("") { "%02x".format(it) }
    return File(root, "$owner.ai-note")
}

internal class NoteOutputCache(private val root: File, id: String, private val key: String) {
    private val current = ownedNoteCache(root, id)
    private val legacy = File(root, "$key.note")

    fun read(): String? {
        if (current.isFile) return current.bufferedReader().use {
            if (it.readLine() == key) it.readText() else null
        }
        return if (legacy.isFile) legacy.readText() else null
    }

    // Same-directory rename keeps the previous generation intact until success.
    fun write(value: String) {
        val temp = File.createTempFile("note", ".tmp", root)
        try {
            temp.bufferedWriter().use { it.write(key + "\n" + value) }
            Files.move(temp.toPath(), current.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }
}
