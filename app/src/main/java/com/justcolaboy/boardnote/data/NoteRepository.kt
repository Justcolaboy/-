package com.justcolaboy.boardnote.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import com.justcolaboy.boardnote.data.model.ResultDocument
import com.justcolaboy.boardnote.data.model.withBlockReviews
import com.justcolaboy.boardnote.util.ImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.security.MessageDigest

data class NoteRecord(
    val id: String,
    val imagePath: String,
    val status: String,
    val modified: Long,
    val quad: List<Float>,
    val resultJson: String?,
    val sample: Boolean,
    val width: Int,
    val height: Int,
    val textOrganized: Boolean = false,
    val title: String? = null,
    val courseId: Long? = null,
    val favorite: Boolean = false,
    val pinned: Boolean = false,
    val created: Long = modified,
    val trashedAt: Long? = null,
    val chapterId: Long? = null
)

internal data class LibraryChapter(val id: Long, val courseId: Long, val name: String)
internal data class FavoriteFolder(val id: Long, val name: String)

internal data class TrashEntry(val id: String, val trashedAt: Long)
internal data class TrashCleanup(val deleted: Int, val pendingFiles: Int)

enum class BoardSample(val imageAsset: String, val resultAsset: String) {
    MOCK("sample_board.png", "result_v0.1.json"),
    HANDOFF("a_handoff/input.webp", "a_handoff/result.json")
}

fun validateResultBinding(note: NoteRecord, result: ResultDocument, decodedWidth: Int, decodedHeight: Int) {
    require(note.sample || note.resultJson != null) { "此笔记尚无识别结果" }
    require(result.schemaVersion == "0.1") { "结果版本不受支持" }
    require(note.width == decodedWidth && note.height == decodedHeight) { "原图尺寸与已保存记录不一致" }
    require(result.image.width == decodedWidth && result.image.height == decodedHeight) {
        "结果尺寸与正向原图不匹配，已暂停叠框"
    }
}

class NoteRepository(context: Context, databaseName: String = "board_notes.db") {
    private val app = context.applicationContext
    private val helper = NotesDb(app, databaseName)
    private val db: SQLiteDatabase get() = helper.writableDatabase
    private val mutex = Mutex()

    internal suspend fun importedAi(id: String): CloudNoteResult? = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT ai FROM imported_documents WHERE note_id=?", arrayOf(id)).use {
            if (it.moveToFirst() && !it.isNull(0)) Json.decodeFromString<CloudNoteResult>(it.getString(0)) else null
        }
    }

    internal suspend fun importCourse(archive: CourseArchive, staged: Map<String, File>): Long {
        archive.validate()
        val createdFiles = mutableListOf<File>()
        var committed = false
        return try {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
            val imported = catalogWrite {
                val course = generateSequence(1) { it + 1 }.map { index ->
                    if (index == 1) archive.title else archive.title.take(65) + "（导入 $index）"
                }.first { name -> !rawQuery("SELECT 1 FROM courses WHERE name=?", arrayOf(name)).use { it.moveToFirst() } }
                val courseId = insertOrThrow("courses", null, ContentValues().apply { put("name", libraryName(course)) })
                val chapters = archive.chapters.mapIndexed { index, chapter ->
                    chapter.id to insertOrThrow("chapters", null, ContentValues().apply {
                        put("course_id", courseId); put("name", libraryName(chapter.title)); put("position", index)
                    })
                }.toMap()
                val noteIds = archive.notes.associate { it.id to UUID.randomUUID().toString() }
                val materialIds = archive.materials.associate { it.id to UUID.randomUUID().toString() }
                fun copy(name: String, destination: File) {
                    destination.parentFile?.mkdirs()
                    check(!destination.exists())
                    createdFiles += destination
                    staged.getValue(name).copyTo(destination)
                }
                val now = System.currentTimeMillis()
                for ((index, note) in archive.notes.withIndex()) {
                    val id = noteIds.getValue(note.id)
                    val path = "notes/$id.img"
                    if (note.image) copy("images/${note.id}", File(app.filesDir, path))
                    val document = note.document.copy(noteId = id, revisionId = "$id-import",
                        image = note.document.image.copy(path = "$id.img"),
                        blocks = note.document.blocks.map { it.copy(crop = null) })
                    val raw = Json.encodeToString(document)
                    val quad = document.boardQuad.flatten().takeIf { it.size == 8 && it.all(Float::isFinite) }
                        ?: defaultQuad(document.image.width, document.image.height)
                    insertOrThrow("notes", null, ContentValues().apply {
                        put("id", id); put("image_path", path); put("status", "complete")
                        put("width", document.image.width); put("height", document.image.height)
                        put("sample", 0); put("quad", quad.joinToString(",")); put("result_json", raw)
                        put("created", now - index); put("modified", now - index); put("title", libraryName(note.title))
                        put("favorite", if (note.starred) 1 else 0); put("text_organized", if (note.ai != null) 1 else 0)
                        put("course_id", courseId); put("chapter_id", note.chapter?.let(chapters::getValue))
                    })
                    val ai = note.ai?.copy(course = note.ai.course.mapNotNull { source ->
                        noteIds[source.noteId]?.let { source.copy(noteId = it) }
                    })
                    insertOrThrow("imported_documents", null, ContentValues().apply {
                        put("note_id", id); put("document", raw); put("manual", if (note.manualOrder) 1 else 0)
                        put("ai", ai?.let { Json.encodeToString(it) })
                    })
                    for (mark in note.marks) {
                        val remapped = mark.copy(id = UUID.randomUUID().toString())
                        insertOrThrow("reading_marks", null, ContentValues().apply {
                            put("note_id", id); put("id", remapped.id); put("payload", Json.encodeToString(remapped))
                        })
                    }
                }
                if (archive.materials.isNotEmpty()) {
                    val lesson = insertOrThrow("lessons", null, ContentValues().apply {
                        put("course_id", courseId); put("name", "课程资料")
                    })
                    for (material in archive.materials) {
                        val id = materialIds.getValue(material.id)
                        copy("materials/${material.id}.${material.kind}", materialFile(id, material.kind))
                        insertOrThrow("materials", null, ContentValues().apply {
                            put("id", id); put("lesson_id", lesson); put("name", libraryName(material.title)); put("kind", material.kind)
                            put("chapter_id", material.chapter?.let(chapters::getValue))
                            put("pages", Json.encodeToString(material.pages.map { listOf(it.number.toString(), it.text) } +
                                if (material.limited) listOf(listOf("0", "")) else emptyList()))
                        })
                    }
                }
                for (framework in archive.frameworks) insertOrThrow("frameworks", null, ContentValues().apply {
                    val chapter = framework.chapter?.let(chapters::getValue)
                    put("course_id", courseId); put("scope_id", chapter ?: 0L); put("chapter_id", chapter)
                    put("payload", Json.encodeToString(remapFramework(framework.value, noteIds + materialIds)))
                })
                courseId
            }
            committed = true
            imported
            }
        } catch (failure: Exception) {
            if (!committed) createdFiles.forEach { it.delete() }
            throw failure
        }
    }

    internal suspend fun studyAttempts(): List<StudyAttempt> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT payload FROM study_attempts ORDER BY recorded DESC,rowid DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(Json.decodeFromString<StudyAttempt>(c.getString(0))) }
        }
    }

    internal suspend fun deleteStudyAttempt(id: String) = catalogWrite {
        check(delete("study_attempts", "id=?", arrayOf(id)) == 1)
    }

    internal suspend fun saveStudyAttempt(attempt: StudyAttempt) = catalogWrite {
        check(insertWithOnConflict("study_attempts", null, ContentValues().apply {
            put("id", attempt.id); put("recorded", attempt.recorded); put("payload", Json.encodeToString(attempt))
        }, SQLiteDatabase.CONFLICT_REPLACE) != -1L)
    }

    internal suspend fun readingMarks(note: String): List<ReadingMark> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT payload FROM reading_marks WHERE note_id=? ORDER BY rowid", arrayOf(note)).use { cursor ->
            buildList { while (cursor.moveToNext()) add(Json.decodeFromString<ReadingMark>(cursor.getString(0))) }
        }
    }

    internal suspend fun saveReadingMark(note: String, mark: ReadingMark) = catalogWrite {
        check(rawQuery("SELECT 1 FROM notes WHERE id=? AND trashed_at IS NULL", arrayOf(note)).use { it.moveToFirst() })
        val values = ContentValues().apply {
            put("note_id", note); put("id", mark.id); put("payload", Json.encodeToString(mark))
        }
        val existing = update("reading_marks", values, "note_id=? AND id=?", arrayOf(note, mark.id))
        if (existing == 0) insertOrThrow("reading_marks", null, values)
    }

    internal suspend fun deleteReadingMark(note: String, id: String) = catalogWrite {
        delete("reading_marks", "note_id=? AND id=?", arrayOf(note, id))
    }

    internal suspend fun framework(course: Long, chapter: Long?): SavedFramework? = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT payload FROM frameworks WHERE course_id=? AND scope_id=?",
            arrayOf(course.toString(), (chapter ?: 0).toString())).use {
            if (it.moveToFirst()) Json.decodeFromString<SavedFramework>(it.getString(0)) else null
        }
    }

    internal suspend fun saveFramework(course: Long, chapter: Long?, framework: SavedFramework) = catalogWrite {
        checkChapter(course, chapter)
        insertWithOnConflict("frameworks", null, ContentValues().apply {
            put("course_id", course)
            put("scope_id", chapter ?: 0)
            if (chapter == null) putNull("chapter_id") else put("chapter_id", chapter)
            put("payload", Json.encodeToString(framework))
        }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it != -1L) }
    }

    internal suspend fun chapters(course: Long? = null): List<LibraryChapter> = withContext(Dispatchers.IO) {
        val filter = if (course == null) "" else " WHERE course_id=?"
        db.rawQuery("SELECT id,course_id,name FROM chapters$filter ORDER BY position,id",
            course?.let { arrayOf(it.toString()) }).use { cursor ->
            buildList { while (cursor.moveToNext()) add(LibraryChapter(cursor.getLong(0), cursor.getLong(1), cursor.getString(2))) }
        }
    }

    internal suspend fun saveChapter(course: Long, id: Long?, name: String) = catalogWrite {
        val values = ContentValues().apply { put("name", libraryName(name)) }
        if (id == null) {
            val position = rawQuery("SELECT COALESCE(MAX(position),0)+1 FROM chapters WHERE course_id=?",
                arrayOf(course.toString())).use { it.moveToFirst(); it.getInt(0) }
            values.put("course_id", course)
            values.put("position", position)
            insertOrThrow("chapters", null, values)
        } else check(update("chapters", values, "id=? AND course_id=?", arrayOf(id.toString(), course.toString())) == 1)
    }

    internal suspend fun deleteChapter(id: Long) = catalogWrite {
        check(delete("chapters", "id=?", arrayOf(id.toString())) == 1)
    }

    internal suspend fun shiftChapter(course: Long, id: Long, offset: Int) = catalogWrite {
        require(offset == -1 || offset == 1)
        val ordered = rawQuery("SELECT id,position FROM chapters WHERE course_id=? ORDER BY position,id",
            arrayOf(course.toString())).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getInt(1)) } }
        val index = ordered.indexOfFirst { it.first == id }
        if (index < 0) error("章节已不存在")
        val neighbor = ordered.getOrNull(index + offset) ?: return@catalogWrite
        execSQL("UPDATE chapters SET position=? WHERE id=?", arrayOf<Any>(neighbor.second, id))
        execSQL("UPDATE chapters SET position=? WHERE id=?", arrayOf<Any>(ordered[index].second, neighbor.first))
    }

    internal suspend fun favoriteFolders(): List<FavoriteFolder> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT id,name FROM favorite_folders ORDER BY name COLLATE NOCASE,id", null).use { c ->
            buildList { while (c.moveToNext()) add(FavoriteFolder(c.getLong(0), c.getString(1))) }
        }
    }

    internal suspend fun folderMemberships(): Map<String, Set<Long>> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT note_id,folder_id FROM favorite_members", null).use { c ->
            val result = mutableMapOf<String, MutableSet<Long>>()
            while (c.moveToNext()) result.getOrPut(c.getString(0)) { mutableSetOf() }.add(c.getLong(1))
            result
        }
    }

    internal suspend fun saveFavoriteFolder(id: Long?, name: String) = catalogWrite {
        val values = ContentValues().apply { put("name", libraryName(name)) }
        if (id == null) insertOrThrow("favorite_folders", null, values)
        else check(update("favorite_folders", values, "id=?", arrayOf(id.toString())) == 1)
    }

    internal suspend fun deleteFavoriteFolder(id: Long) = catalogWrite {
        check(delete("favorite_folders", "id=?", arrayOf(id.toString())) == 1)
    }

    internal suspend fun setFavoriteFolders(note: String, folders: Set<Long>) = catalogWrite {
        writeMemberships(note, folders)
    }

    internal suspend fun archiveNote(note: String, course: Long?, chapter: Long?, folders: Set<Long>) = catalogWrite {
        moveCatalogNotes(setOf(note), course, chapter, completedOnly = true)
        writeMemberships(note, folders)
    }

    internal suspend fun moveMaterialToChapter(id: String, course: Long, chapter: Long?) = catalogWrite {
        checkChapter(course, chapter)
        val values = ContentValues().apply { if (chapter == null) putNull("chapter_id") else put("chapter_id", chapter) }
        check(update("materials", values, "id=? AND lesson_id IN (SELECT id FROM lessons WHERE course_id=?)",
            arrayOf(id, course.toString())) == 1)
    }

    private fun SQLiteDatabase.checkChapter(course: Long?, chapter: Long?) {
        if (chapter != null) require(course != null && rawQuery(
            "SELECT 1 FROM chapters WHERE id=? AND course_id=?", arrayOf(chapter.toString(), course.toString())
        ).use { it.moveToFirst() })
    }

    private fun SQLiteDatabase.writeMemberships(note: String, folders: Set<Long>) {
        check(rawQuery("SELECT 1 FROM notes WHERE id=? AND trashed_at IS NULL", arrayOf(note)).use { it.moveToFirst() })
        delete("favorite_members", "note_id=?", arrayOf(note))
        for (folder in folders) insertOrThrow("favorite_members", null, ContentValues().apply {
            put("note_id", note)
            put("folder_id", folder)
        })
    }

    private fun SQLiteDatabase.moveCatalogNotes(ids: Set<String>, course: Long?, chapter: Long?, completedOnly: Boolean) {
        checkChapter(course, chapter)
        for (id in ids) {
            val values = ContentValues().apply {
                if (course == null) putNull("course_id") else put("course_id", course)
                if (chapter == null) putNull("chapter_id") else put("chapter_id", chapter)
            }
            execSQL("UPDATE notes SET lesson_id=NULL, lesson_order=NULL WHERE id=? AND course_id IS NOT ?", arrayOf<Any?>(id, course))
            val status = if (completedOnly) " AND status='complete'" else ""
            check(update("notes", values, "id=? AND trashed_at IS NULL$status", arrayOf(id)) == 1)
        }
    }

    private suspend fun <T> catalogWrite(write: SQLiteDatabase.() -> T): T = mutex.withLock {
        withContext(Dispatchers.IO) {
            val database = db
            database.beginTransaction()
            try {
                val result = database.write()
                database.setTransactionSuccessful()
                result
            } finally { database.endTransaction() }
        }
    }

    internal suspend fun courseMaterialSpace(course: Long): Long = mutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = db.rawQuery("SELECT id FROM lessons WHERE course_id=? ORDER BY id LIMIT 1",
                arrayOf(course.toString())).use { if (it.moveToFirst()) it.getLong(0) else null }
            existing ?: db.insertOrThrow("lessons", null, ContentValues().apply {
                put("course_id", course)
                put("name", "课程资料")
            })
        }
    }

    internal suspend fun courseMaterials(course: Long): List<LessonMaterial> = withContext(Dispatchers.IO) {
        val lesson = db.rawQuery("SELECT id FROM lessons WHERE course_id=? ORDER BY id LIMIT 1",
            arrayOf(course.toString())).use { if (it.moveToFirst()) it.getLong(0) else null }
        if (lesson == null) emptyList() else materials(lesson)
    }

    internal suspend fun materials(lesson: Long): List<LessonMaterial> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT id,name,kind,pages,chapter_id FROM materials WHERE lesson_id=? ORDER BY rowid", arrayOf(lesson.toString())).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val stored = Json.decodeFromString<List<List<String>>>(c.getString(3))
                    add(LessonMaterial(c.getString(0), lesson, c.getString(1), c.getString(2),
                        stored.filter { it[0] != "0" }.map { MaterialPage(it[0].toInt(), it[1]) },
                        stored.any { it[0] == "0" }, if (c.isNull(4)) null else c.getLong(4)))
                }
            }
        }
    }

    internal fun materialFile(id: String, kind: String): File {
        require(UUID.fromString(id).toString() == id && kind in setOf("pdf", "pptx"))
        return File(app.filesDir, "materials/$id.$kind")
    }

    internal suspend fun materialDisplayName(uri: Uri): String = withContext(Dispatchers.IO) {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: error("无法读取文件名")
    }

    internal suspend fun importMaterial(lesson: Long, uri: Uri, name: String, kind: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            val file = materialFile(id, kind)
            file.parentFile?.mkdirs()
            try {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(8192)
                        var total = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= 100L * 1024 * 1024)
                            output.write(buffer, 0, n)
                        }
                    }
                } ?: error("无法读取文件")
                val (pages, limited) = limitIndex(extractMaterial(file, kind))
                val values = ContentValues().apply {
                    put("id", id); put("lesson_id", lesson); put("name", libraryName(name))
                    put("kind", kind); put("pages", Json.encodeToString(pages.map {
                        listOf(it.number.toString(), it.text)
                    } + if (limited) listOf(listOf("0", "")) else emptyList()))
                }
                db.insertOrThrow("materials", null, values)
            } catch (e: Exception) {
                file.delete()
                throw e
            }
        }
    }

    internal suspend fun deleteMaterial(id: String, kind: String): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) {
            materialFile(id, kind)
            val removed = db.delete("materials", "id=? AND kind=?", arrayOf(id, kind)) == 1
            cleanMaterialFiles()
            removed
        }
    }

    private fun cleanMaterialFiles() {
        val pending = db.rawQuery("SELECT id,kind FROM material_cleanup", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
        }
        for ((id, kind) in pending) {
            val file = materialFile(id, kind)
            if (!file.exists() || file.delete()) db.delete("material_cleanup", "id=?", arrayOf(id))
        }
    }

    internal suspend fun retryMaterialCleanup() = mutex.withLock {
        withContext(Dispatchers.IO) { cleanMaterialFiles() }
    }

    internal suspend fun deleteLesson(id: Long) = mutex.withLock {
        withContext(Dispatchers.IO) {
            check(db.delete("lessons", "id=?", arrayOf(id.toString())) == 1)
            cleanMaterialFiles()
        }
    }

    internal suspend fun lessons(course: Long): List<Lesson> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT id,name FROM lessons WHERE course_id=? ORDER BY id", arrayOf(course.toString())).use {
            buildList { while (it.moveToNext()) add(Lesson(it.getLong(0), it.getString(1))) }
        }
    }

    internal suspend fun createLesson(course: Long, name: String): Long = mutex.withLock {
        withContext(Dispatchers.IO) {
            db.insertOrThrow("lessons", null, ContentValues().apply {
                put("course_id", course)
                put("name", libraryName(name))
            })
        }
    }

    internal suspend fun orderLesson(lesson: Long, ids: List<String>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(ids.distinct().size == ids.size)
            val database = db
            database.beginTransaction()
            try {
                val course = database.rawQuery("SELECT course_id FROM lessons WHERE id=?", arrayOf(lesson.toString())).use {
                    check(it.moveToFirst())
                    it.getLong(0)
                }
                database.execSQL("UPDATE notes SET lesson_id=NULL, lesson_order=NULL WHERE lesson_id=?", arrayOf(lesson))
                ids.forEachIndexed { index, id ->
                    check(database.update("notes", ContentValues().apply {
                        put("lesson_id", lesson)
                        put("lesson_order", index)
                    }, "id=? AND course_id=? AND status='complete' AND trashed_at IS NULL AND (lesson_id IS NULL OR lesson_id=?)",
                        arrayOf(id, course.toString(), lesson.toString())) == 1)
                }
                database.setTransactionSuccessful()
            } finally { database.endTransaction() }
        }
    }

    internal suspend fun lessonPages(lesson: Long): List<NoteRecord> = withContext(Dispatchers.IO) {
        query("SELECT * FROM notes WHERE lesson_id=? AND status='complete' AND trashed_at IS NULL ORDER BY lesson_order,id",
            arrayOf(lesson.toString()))
    }

    internal suspend fun lessonsForNote(id: String): List<NoteRecord> = withContext(Dispatchers.IO) {
        query("SELECT * FROM notes WHERE course_id=(SELECT course_id FROM notes WHERE id=?) AND status='complete' AND trashed_at IS NULL ORDER BY lesson_order,created,id",
            arrayOf(id))
    }

    internal suspend fun lessonForNote(id: String): Long? = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT COALESCE(lesson_id,(SELECT id FROM lessons WHERE course_id=notes.course_id ORDER BY id LIMIT 1)) FROM notes WHERE id=? AND status='complete' AND trashed_at IS NULL",
            arrayOf(id)).use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
    }

    internal suspend fun lessonAvailable(course: Long, lesson: Long): List<NoteRecord> = withContext(Dispatchers.IO) {
        query("SELECT * FROM notes WHERE course_id=? AND status='complete' AND trashed_at IS NULL AND (lesson_id IS NULL OR lesson_id=?) ORDER BY created,id",
            arrayOf(course.toString(), lesson.toString()))
    }

    suspend fun list(trashed: Boolean = false): List<NoteRecord> = withContext(Dispatchers.IO) {
        val condition = if (trashed) "trashed_at IS NOT NULL" else "trashed_at IS NULL"
        query("SELECT * FROM notes WHERE $condition ORDER BY pinned DESC, modified DESC, id")
    }

    internal suspend fun recentRecognitions(): List<NoteRecord> = withContext(Dispatchers.IO) {
        query("SELECT * FROM notes WHERE status='complete' AND sample=0 AND trashed_at IS NULL AND result_json IS NOT NULL " +
            "ORDER BY COALESCE(recognized_at, created) DESC, created DESC, id LIMIT 3")
    }

    internal suspend fun adjacentCourseNotes(note: NoteRecord): List<NoteRecord> = withContext(Dispatchers.IO) {
        val course = note.courseId ?: return@withContext emptyList()
        val eligible = "FROM notes WHERE course_id=? AND status='complete' AND sample=0 AND trashed_at IS NULL AND result_json IS NOT NULL"
        val args = arrayOf(course.toString(), note.created.toString(), note.created.toString(), note.id)
        val before = query("SELECT * $eligible AND (created < ? OR (created = ? AND id < ?)) ORDER BY created DESC, id DESC LIMIT 1", args)
        val after = query("SELECT * $eligible AND (created > ? OR (created = ? AND id > ?)) ORDER BY created, id LIMIT 1", args)
        before + after
    }

    internal suspend fun courses(): List<NoteCourse> = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT id, name FROM courses ORDER BY name COLLATE NOCASE, id", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(NoteCourse(cursor.getLong(0), cursor.getString(1))) }
        }
    }

    internal suspend fun createCourse(name: String): Long = mutex.withLock {
        withContext(Dispatchers.IO) {
            db.insertOrThrow("courses", null, ContentValues().apply { put("name", libraryName(name)) })
        }
    }

    internal suspend fun renameCourse(id: Long, name: String) = mutex.withLock {
        require(id > 0)
        val normalized = libraryName(name)
        withContext(Dispatchers.IO) {
            val database = db
            database.beginTransaction()
            try {
                val current = database.rawQuery("SELECT name FROM courses WHERE id=?", arrayOf(id.toString())).use {
                    check(it.moveToFirst())
                    it.getString(0)
                }
                if (current != normalized) {
                    check(database.update("courses", ContentValues().apply { put("name", normalized) },
                        "id=?", arrayOf(id.toString())) == 1)
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
        }
    }

    internal suspend fun deleteCourse(id: Long) = mutex.withLock {
        require(id > 0)
        withContext(Dispatchers.IO) {
            // The foreign key clears course_id on all notes, including trash, in this statement.
            check(db.delete("courses", "id=?", arrayOf(id.toString())) == 1)
            cleanMaterialFiles()
        }
    }

    internal suspend fun renameNote(id: String, title: String) = changeManagement(setOf(id)) {
        if (title.isBlank()) putNull("title") else put("title", libraryName(title))
    }

    internal suspend fun toggleFavorite(id: String, enabled: Boolean) = changeManagement(setOf(id)) {
        put("favorite", if (enabled) 1 else 0)
    }

    internal suspend fun togglePinned(id: String, enabled: Boolean) = changeManagement(setOf(id)) {
        put("pinned", if (enabled) 1 else 0)
    }

    internal suspend fun moveNotes(ids: Set<String>, courseId: Long?, chapterId: Long? = null) = catalogWrite {
        moveCatalogNotes(ids, courseId, chapterId, completedOnly = false)
    }

    internal suspend fun setTrashed(ids: Set<String>, trashed: Boolean) = changeManagement(ids, fromTrash = !trashed) {
        if (trashed) put("trashed_at", System.currentTimeMillis()) else putNull("trashed_at")
    }

    internal suspend fun emptyTrash(snapshot: List<TrashEntry>): TrashCleanup = mutex.withLock {
        withContext(Dispatchers.IO) {
            val database = db
            var deleted = 0
            database.beginTransaction()
            try {
                for (entry in snapshot.distinctBy { it.id }) {
                    val note = query("SELECT * FROM notes WHERE id=? AND trashed_at=?",
                        arrayOf(entry.id, entry.trashedAt.toString())).firstOrNull() ?: continue
                    val removed = database.delete("notes", "id=? AND trashed_at=?",
                        arrayOf(entry.id, entry.trashedAt.toString()))
                    if (removed == 1) {
                        database.insertOrThrow("file_cleanup", null, ContentValues().apply {
                            put("note_id", note.id)
                            put("image_path", note.imagePath)
                        })
                        deleted++
                    }
                }
                database.setTransactionSuccessful()
            } finally {
                database.endTransaction()
            }
            // The deletion has committed. Cleanup failure must never be reported as a failed deletion.
            TrashCleanup(deleted, runCatching { cleanPendingFiles(database) }.getOrDefault(1))
        }
    }

    internal suspend fun retryFileCleanup(): Int = mutex.withLock {
        withContext(Dispatchers.IO) { cleanPendingFiles(db) }
    }

    internal suspend fun saveAiOutput(id: String, keyCache: NoteOutputCache, output: String, markOrganized: Boolean = false) =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db
                check(database.rawQuery("SELECT 1 FROM notes WHERE id=? AND trashed_at IS NULL", arrayOf(id))
                    .use { it.moveToFirst() }) { "笔记已移入回收站或删除" }
                keyCache.write(output)
                if (markOrganized) {
                    val values = ContentValues().apply {
                        put("text_organized", 1)
                        put("modified", System.currentTimeMillis())
                    }
                    check(database.update("notes", values, "id=? AND trashed_at IS NULL", arrayOf(id)) == 1)
                }
            }
        }

    private fun cleanPendingFiles(database: SQLiteDatabase): Int {
        val pending = database.rawQuery("SELECT note_id, image_path FROM file_cleanup", null).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0) to cursor.getString(1)) }
        }
        var failed = 0
        for ((id, path) in pending) {
            val cleaned = runCatching {
                val owned = id.matches(Regex("[0-9a-fA-F-]{36}")) &&
                    path.matches(Regex("notes/" + Regex.escape(id) + "[.](img|png|webp|jpg|jpeg)"))
                val referenced = database.rawQuery("SELECT 1 FROM notes WHERE image_path=? LIMIT 1", arrayOf(path))
                    .use { it.moveToFirst() }
                fun remove(file: File) {
                    check(!file.exists() || file.delete()) { "无法清理私有文件" }
                }
                if (owned && !referenced) remove(File(app.filesDir, path))
                remove(ownedNoteCache(app.noBackupFilesDir, id))
                database.delete("file_cleanup", "note_id=?", arrayOf(id))
            }.isSuccess
            if (!cleaned) failed++
        }
        return failed
    }

    private suspend fun changeManagement(ids: Set<String>, fromTrash: Boolean = false, fill: ContentValues.() -> Unit) {
        require(ids.isNotEmpty())
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db
                val values = ContentValues().apply(fill)
                val condition = if (fromTrash) "trashed_at IS NOT NULL" else "trashed_at IS NULL"
                database.beginTransaction()
                try {
                    for (id in ids) {
                        check(database.update("notes", values, "id=? AND $condition", arrayOf(id)) == 1)
                    }
                    database.setTransactionSuccessful()
                } finally {
                    database.endTransaction()
                }
            }
        }
    }

    suspend fun get(id: String): NoteRecord? = withContext(Dispatchers.IO) {
        query("SELECT * FROM notes WHERE id=?", arrayOf(id)).firstOrNull()
    }

    suspend fun createImage(source: Uri): NoteRecord = mutex.withLock {
        withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            val dir = File(app.filesDir, "notes").apply { mkdirs() }
            val temp = File(dir, "$id.tmp")
            val target = File(dir, "$id.img")
            try {
                app.contentResolver.openInputStream(source)?.use { input ->
                    temp.outputStream().use(input::copyTo)
                } ?: error("无法读取所选图片")
                val loaded = ImageLoader.load(app, Uri.fromFile(temp)) ?: error("图片损坏或格式不受支持")
                loaded.bitmap.recycle()
                check(temp.renameTo(target)) { "无法保存图片文件" }
                val w = loaded.originalWidth.toFloat()
                val h = loaded.originalHeight.toFloat()
                val q = listOf(0f, 0f, w, 0f, w, h, 0f, h)
                val record = NoteRecord(
                    id = id,
                    imagePath = "notes/${target.name}",
                    status = "draft",
                    modified = System.currentTimeMillis(),
                    quad = q,
                    resultJson = null,
                    sample = false,
                    width = loaded.originalWidth,
                    height = loaded.originalHeight
                )
                insert(record)
                // Only our FileProvider capture is disposable after the durable copy and database insert.
                if (source.scheme == "content" && source.authority == app.packageName + ".fileprovider" &&
                    source.pathSegments.size == 2 && source.pathSegments.first() == "captures" &&
                    source.lastPathSegment?.matches(Regex("capture_[0-9]+[.]jpg")) == true) {
                    runCatching { app.contentResolver.delete(source, null, null) }
                }
                record
            } catch (e: Exception) {
                temp.delete()
                target.delete()
                throw e
            }
        }
    }

    suspend fun createSample(sample: BoardSample = BoardSample.MOCK): NoteRecord = mutex.withLock {
        withContext(Dispatchers.IO) {
            val id = UUID.randomUUID().toString()
            val dir = File(app.filesDir, "notes").apply { mkdirs() }
            val temp = File(dir, "$id.tmp")
            val target = File(dir, "$id.${sample.imageAsset.substringAfterLast('.')}")
            try {
                app.assets.open(sample.imageAsset).use { input -> temp.outputStream().use(input::copyTo) }
                val loaded = ImageLoader.load(app, Uri.fromFile(temp)) ?: error("示例图片无法读取")
                loaded.bitmap.recycle()
                val raw = app.assets.open(sample.resultAsset).bufferedReader().use { it.readText() }
                val doc = decodeResultDocument(raw, id)
                require(doc.image.path == sample.imageAsset.substringAfterLast('/')) {
                    "示例结果未引用配套原图"
                }
                require(doc.image.width == loaded.originalWidth && doc.image.height == loaded.originalHeight) {
                    "示例图与结果尺寸不匹配"
                }
                check(temp.renameTo(target)) { "无法保存示例图片" }
                val record = NoteRecord(
                    id = id,
                    imagePath = "notes/${target.name}",
                    status = "draft",
                    modified = System.currentTimeMillis(),
                    quad = defaultQuad(loaded.originalWidth, loaded.originalHeight),
                    resultJson = raw,
                    sample = true,
                    width = loaded.originalWidth,
                    height = loaded.originalHeight
                )
                insert(record)
                record
            } catch (e: Exception) {
                temp.delete()
                target.delete()
                throw e
            }
        }
    }

    suspend fun saveQuad(id: String, quad: List<Float>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(quad.size == 8)
            val values = ContentValues().apply {
                put("quad", quad.joinToString(","))
                put("modified", System.currentTimeMillis())
            }
            check(db.update("notes", values, "id=?", arrayOf(id)) == 1) { "笔记已不存在" }
        }
    }

    suspend fun saveDraft(id: String, quad: List<Float>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(quad.size == 8)
            val values = ContentValues().apply {
                put("quad", quad.joinToString(","))
                put("modified", System.currentTimeMillis())
            }
            check(db.update("notes", values, "id=? AND status='draft'", arrayOf(id)) == 1) { "草稿已保存或不存在" }
        }
    }

    suspend fun saveSample(id: String, quad: List<Float>) = mutex.withLock {
        withContext(Dispatchers.IO) {
            require(quad.size == 8)
            val values = ContentValues().apply {
                put("quad", quad.joinToString(","))
                put("modified", System.currentTimeMillis())
                put("status", "complete")
            }
            check(db.update("notes", values, "id=? AND sample=1", arrayOf(id)) == 1) { "示例笔记不存在" }
        }
    }

    suspend fun imageUri(note: NoteRecord): Uri = Uri.fromFile(File(app.filesDir, note.imagePath))

    suspend fun recognitionRequest(id: String, quad: List<Float>): RecognitionRequest = withContext(Dispatchers.IO) {
        val note = get(id) ?: error("笔记不存在")
        require(!note.sample && note.status == "draft") { "仅普通草稿可识别" }
        require(quad.size == 8 && quad.all { it.isFinite() }) { "板面坐标有误" }
        val file = File(app.filesDir, note.imagePath)
        val source = RecognitionSource(id, note.imagePath, digest(file))
        RecognitionRequest(source, Uri.fromFile(file), quad.toList())
    }

    suspend fun saveRecognition(request: RecognitionRequest, outcome: RecognitionOutcome.Success) = mutex.withLock {
        withContext(Dispatchers.IO) {
            validateRecognitionSource(request.source, outcome.source)
            val note = get(request.source.noteId) ?: error("笔记不存在")
            require(!note.sample && note.status == "draft" && note.imagePath == request.source.imagePath) { "草稿来源已变更" }
            val file = File(app.filesDir, note.imagePath)
            require(digest(file) == request.source.sha256) { "原图已变更" }
            val loaded = ImageLoader.load(app, Uri.fromFile(file)) ?: error("图片无法读取")
            val document = decodeResultDocument(outcome.rawJson, note.id)
            validateProducedResult(request.source, document, outcome.rawJson)
            validateResultBinding(note.copy(resultJson = outcome.rawJson), document, loaded.originalWidth, loaded.originalHeight)
            require(request.quad.size == 8 && request.quad.all { it.isFinite() }) { "板面坐标有误" }
            val values = ContentValues().apply {
                put("result_json", outcome.rawJson)
                put("quad", request.quad.joinToString(","))
                put("status", "complete")
                val recognizedAt = System.currentTimeMillis()
                put("modified", recognizedAt)
                put("recognized_at", recognizedAt)
            }
            check(db.update("notes", values, "id=? AND image_path=? AND status='draft' AND sample=0",
                arrayOf(note.id, note.imagePath)) == 1) { "草稿已变更，请重新打开" }
        }
    }

    private fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }

    suspend fun result(note: NoteRecord): ResultDocument? = withContext(Dispatchers.IO) {
        structuredResult(note)?.withBlockReviews(blockReviews(db, note.id))
    }

    internal suspend fun addContentBlock(noteId: String, type: String, polygon: List<List<Float>>, text: String?): ResultDocument =
        changeBlockLayout(noteId) { document, layout ->
            val block = document.manualBlock(type, polygon, text)
            layout.copy(order = document.blocks.sortedBy { it.order }.map { it.id } + block.id, added = layout.added + block)
        }

    internal suspend fun changeContentBlockType(noteId: String, blockId: String, type: String): ResultDocument =
        changeBlockLayout(noteId) { document, layout ->
            require(type in noteBlockTypes) { "内容类型无效" }
            require(document.blocks.any { it.id == blockId }) { "内容块已不存在" }
            layout.copy(types = layout.types + (blockId to type))
        }

    internal suspend fun moveContentBlock(noteId: String, blockId: String, offset: Int): ResultDocument =
        changeBlockLayout(noteId) { document, layout ->
            require(offset == -1 || offset == 1) { "移动方向无效" }
            val order = document.blocks.sortedBy { it.order }.map { it.id }.toMutableList()
            val current = order.indexOf(blockId)
            require(current >= 0) { "内容块已不存在" }
            val target = current + offset
            if (target !in order.indices) layout else {
                order.removeAt(current)
                order.add(target, blockId)
                layout.copy(order = order)
            }
        }

    internal suspend fun saveFormula(
        noteId: String, blockId: String, latex: String, polygon: List<List<Float>>
    ): ResultDocument = changeBlockLayout(noteId) { document, layout ->
        require(document.blocks.any { it.id == blockId })
        require(latex.isNotBlank() && latex.length <= 800)
        document.manualBlock("formula", polygon, null)
        val formula = com.justcolaboy.boardnote.data.model.ReviewedFormula(latex, polygon)
        layout.copy(formulas = layout.formulas + (blockId to formula))
    }

    private suspend fun changeBlockLayout(
        noteId: String, change: (ResultDocument, NoteBlockLayout) -> NoteBlockLayout
    ): ResultDocument = mutex.withLock {
        withContext(Dispatchers.IO) {
            val database = db
            database.beginTransaction()
            try {
                val note = query("SELECT * FROM notes WHERE id=? AND trashed_at IS NULL", arrayOf(noteId)).firstOrNull()
                    ?: error("笔记已不存在")
                val original = machineResult(note) ?: error("笔记尚无识别结果")
                val layout = blockLayout(noteId) ?: NoteBlockLayout()
                val changed = change(layout.apply(original), layout)
                if (changed != layout) {
                    database.replaceOrThrow("block_layouts", null, ContentValues().apply {
                        put("note_id", noteId)
                        put("layout", Json.encodeToString(changed))
                    })
                    check(database.update("notes", ContentValues().apply {
                        put("modified", System.currentTimeMillis())
                        put("status", "complete")
                    }, "id=?", arrayOf(noteId)) == 1)
                }
                val document = changed.apply(original)
                val linked = savedLinks(noteId)?.let { document.withLinks(it) } ?: document
                val result = linked.withBlockReviews(blockReviews(database, noteId))
                database.setTransactionSuccessful()
                result
            } finally {
                database.endTransaction()
            }
        }
    }

    private fun savedLinks(id: String): List<BoardLink>? =
        db.rawQuery("SELECT links FROM board_links WHERE note_id=?", arrayOf(id)).use {
            if (it.moveToFirst()) Json.decodeFromString<List<BoardLink>>(it.getString(0)) else null
        }

    private fun storeLinks(id: String, links: List<BoardLink>) {
        db.replaceOrThrow("board_links", null, ContentValues().apply {
            put("note_id", id)
            put("links", Json.encodeToString(links))
        })
    }

    internal suspend fun discoverLinks(note: NoteRecord, image: com.justcolaboy.boardnote.util.LoadedImage): ResultDocument =
        withContext(Dispatchers.IO) {
            val initial = requireNotNull(result(note))
            if (savedLinks(note.id) != null || note.sample || initial.blocks.size < 2) return@withContext initial
            val found = withContext(Dispatchers.Default) { detectBoardLinks(image, initial.blocks) }
            mutex.withLock {
                if (savedLinks(note.id) == null) {
                    val existing = initial.links()
                    storeLinks(note.id, existing + found.filter { candidate -> existing.none { it.matches(candidate) } })
                }
                requireNotNull(result(note))
            }
        }

    internal suspend fun changeLink(id: String, action: LinkAction, link: BoardLink): ResultDocument =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val database = db
                database.beginTransaction()
                try {
                    val note = query("SELECT * FROM notes WHERE id=?", arrayOf(id)).single()
                    val doc = requireNotNull(structuredResult(note)).withBlockReviews(blockReviews(database, id))
                    val updated = doc.editLinks(action, link)
                    storeLinks(id, updated)
                    check(database.update("notes", ContentValues().apply {
                        put("modified", System.currentTimeMillis())
                        put("status", "complete")
                    }, "id=?", arrayOf(id)) == 1)
                    database.setTransactionSuccessful()
                    doc.withLinks(updated)
                } finally { database.endTransaction() }
            }
        }

    suspend fun saveTextOrganization(noteId: String, enabled: Boolean) = mutex.withLock {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("text_organized", if (enabled) 1 else 0)
                put("modified", System.currentTimeMillis())
            }
            check(db.update("notes", values, "id=? AND result_json IS NOT NULL", arrayOf(noteId)) == 1) {
                "笔记尚无可整理的文字"
            }
        }
    }

    suspend fun saveBlockReview(noteId: String, blockId: String, text: List<String>? = null): ResultDocument = mutex.withLock {
        withContext(Dispatchers.IO) {
            val database = db
            database.beginTransaction()
            try {
                val note = query("SELECT * FROM notes WHERE id=?", arrayOf(noteId)).firstOrNull()
                    ?: error("笔记已不存在")
                val original = structuredResult(note) ?: error("笔记尚无识别结果")
                val block = original.blocks.firstOrNull { it.id == blockId } ?: error("识别块已不存在")
                require(text == null || text.size == block.editableText.size && text.any { it.isNotBlank() }) {
                    "请填写要保存的文字"
                }
                val reviews = blockReviews(database, noteId)
                val editedText = text?.takeUnless { it == block.editableText }
                val savedText = if (text == null) reviews[blockId] else editedText
                val values = ContentValues().apply {
                    put("note_id", noteId)
                    put("block_id", blockId)
                    put("human_texts", savedText?.let { Json.encodeToString(it) })
                }
                check(database.replaceOrThrow("block_reviews", null, values) != -1L) { "核对结果保存失败" }
                val noteValues = ContentValues().apply {
                    put("modified", System.currentTimeMillis())
                    put("status", "complete")
                }
                check(database.update("notes", noteValues, "id=?", arrayOf(noteId)) == 1) { "笔记已不存在" }
                val result = original.withBlockReviews(reviews + (blockId to savedText))
                database.setTransactionSuccessful()
                result
            } finally {
                database.endTransaction()
            }
        }
    }

    private fun machineResult(note: NoteRecord): ResultDocument? {
        db.rawQuery("SELECT document,manual FROM imported_documents WHERE note_id=?", arrayOf(note.id)).use {
            if (it.moveToFirst()) return Json.decodeFromString<ResultDocument>(it.getString(0)).copy(manualOrder = it.getInt(1) == 1)
        }
        val raw = note.resultJson ?: return null
        val document = decodeResultDocument(raw, note.id)
        validateResultBinding(note, document, note.width, note.height)
        if (!note.sample) {
            validateProducedResult(RecognitionSource(note.id, note.imagePath, ""), document, raw)
        }
        return document
    }

    private fun blockLayout(id: String): NoteBlockLayout? =
        db.rawQuery("SELECT layout FROM block_layouts WHERE note_id=?", arrayOf(id)).use {
            if (it.moveToFirst()) Json.decodeFromString<NoteBlockLayout>(it.getString(0)) else null
        }

    private fun structuredResult(note: NoteRecord): ResultDocument? {
        val original = machineResult(note) ?: return null
        val document = blockLayout(note.id)?.apply(original) ?: original
        return savedLinks(note.id)?.let { document.withLinks(it) } ?: document
    }

    private fun blockReviews(database: SQLiteDatabase, noteId: String): Map<String, List<String>?> = buildMap {
        database.query("block_reviews", arrayOf("block_id", "human_texts"), "note_id=?",
            arrayOf(noteId), null, null, null).use { cursor ->
            while (cursor.moveToNext()) {
                put(cursor.getString(0), if (cursor.isNull(1)) null else Json.decodeFromString<List<String>>(cursor.getString(1)))
            }
        }
    }

    private fun insert(n: NoteRecord) {
        val values = ContentValues().apply {
            put("id", n.id)
            put("image_path", n.imagePath)
            put("status", n.status)
            put("modified", n.modified)
            put("quad", n.quad.joinToString(","))
            put("result_json", n.resultJson)
            put("sample", if (n.sample) 1 else 0)
            put("width", n.width)
            put("height", n.height)
            put("text_organized", if (n.textOrganized) 1 else 0)
            put("created", n.created)
        }
        db.insertOrThrow("notes", null, values)
    }

    private fun query(sql: String, args: Array<String> = emptyArray()): List<NoteRecord> {
        val records = mutableListOf<NoteRecord>()
        db.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                records += NoteRecord(
                    id = cursor.getString(0),
                    imagePath = cursor.getString(1),
                    status = cursor.getString(2),
                    modified = cursor.getLong(3),
                    quad = cursor.getString(4).split(',').map(String::toFloat),
                    resultJson = if (cursor.isNull(5)) null else cursor.getString(5),
                    sample = cursor.getInt(6) == 1,
                    width = cursor.getInt(7),
                    height = cursor.getInt(8),
                    textOrganized = cursor.getInt(9) == 1,
                    title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                    courseId = cursor.getColumnIndexOrThrow("course_id").let { if (cursor.isNull(it)) null else cursor.getLong(it) },
                    favorite = cursor.getInt(cursor.getColumnIndexOrThrow("favorite")) == 1,
                    chapterId = cursor.getColumnIndexOrThrow("chapter_id").let { if (cursor.isNull(it)) null else cursor.getLong(it) },
                    pinned = cursor.getInt(cursor.getColumnIndexOrThrow("pinned")) == 1,
                    created = cursor.getLong(cursor.getColumnIndexOrThrow("created")),
                    trashedAt = cursor.getColumnIndexOrThrow("trashed_at").let { if (cursor.isNull(it)) null else cursor.getLong(it) }
                )
            }
        }
        return records
    }

    private class NotesDb(context: Context, databaseName: String) : SQLiteOpenHelper(context, databaseName, null, 16) {
        override fun onConfigure(db: SQLiteDatabase) {
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE notes(" +
                    "id TEXT PRIMARY KEY, image_path TEXT NOT NULL, status TEXT NOT NULL, " +
                    "modified INTEGER NOT NULL, quad TEXT NOT NULL, result_json TEXT, " +
                    "sample INTEGER NOT NULL, width INTEGER NOT NULL, height INTEGER NOT NULL, " +
                    "text_organized INTEGER NOT NULL DEFAULT 0, recognized_at INTEGER)"
            )
            createBlockReviews(db)
            createBoardLinks(db)
            createLibrary(db)
            createBlockLayouts(db)
            createFileCleanup(db)
            createLessons(db)
            createMaterials(db)
            createCatalog(db)
            createFrameworks(db)
            createReadingMarks(db)
            createStudyAttempts(db)
            createImportedDocuments(db)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 4) createBoardLinks(db)
            if (oldVersion < 2) {
                createBlockReviews(db)
            }
            if (oldVersion < 3) db.execSQL("ALTER TABLE notes ADD COLUMN text_organized INTEGER NOT NULL DEFAULT 0")
            if (oldVersion < 5) createLibrary(db)
            if (oldVersion < 6) createBlockLayouts(db)
            if (oldVersion < 7) db.execSQL("ALTER TABLE notes ADD COLUMN recognized_at INTEGER")
            if (oldVersion < 8) createFileCleanup(db)
            if (oldVersion < 9) createLessons(db)
            if (oldVersion < 10) createMaterials(db)
            if (oldVersion < 11) mergeLessons(db)
            if (oldVersion < 12) createCatalog(db)
            if (oldVersion < 13) createFrameworks(db)
            if (oldVersion < 14) createReadingMarks(db)
            if (oldVersion < 15) createStudyAttempts(db)
            if (oldVersion < 16) createImportedDocuments(db)
        }

        private fun createImportedDocuments(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS imported_documents(note_id TEXT PRIMARY KEY REFERENCES notes(id) ON DELETE CASCADE, document TEXT NOT NULL, manual INTEGER NOT NULL, ai TEXT)")
        }

        private fun createStudyAttempts(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS study_attempts(id TEXT PRIMARY KEY, recorded INTEGER NOT NULL, payload TEXT NOT NULL)")
        }

        private fun createReadingMarks(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS reading_marks(note_id TEXT NOT NULL REFERENCES notes(id) ON DELETE CASCADE, id TEXT NOT NULL, payload TEXT NOT NULL, PRIMARY KEY(note_id,id))")
        }

        private fun createFrameworks(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS frameworks(course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE, scope_id INTEGER NOT NULL, chapter_id INTEGER REFERENCES chapters(id) ON DELETE CASCADE, payload TEXT NOT NULL, PRIMARY KEY(course_id,scope_id))")
        }

        private fun createCatalog(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE IF NOT EXISTS chapters(id INTEGER PRIMARY KEY AUTOINCREMENT, course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE, name TEXT NOT NULL COLLATE NOCASE, position INTEGER NOT NULL, UNIQUE(course_id,name))")
            for (table in listOf("notes", "materials")) {
                val hasChapter = db.rawQuery("SELECT * FROM $table LIMIT 0", null).use { "chapter_id" in it.columnNames }
                if (!hasChapter) db.execSQL("ALTER TABLE $table ADD COLUMN chapter_id INTEGER REFERENCES chapters(id) ON DELETE SET NULL")
            }
            db.execSQL("CREATE TABLE IF NOT EXISTS favorite_folders(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL COLLATE NOCASE UNIQUE)")
            db.execSQL("CREATE TABLE IF NOT EXISTS favorite_members(note_id TEXT NOT NULL REFERENCES notes(id) ON DELETE CASCADE, folder_id INTEGER NOT NULL REFERENCES favorite_folders(id) ON DELETE CASCADE, PRIMARY KEY(note_id,folder_id))")
            db.execSQL("CREATE INDEX IF NOT EXISTS favorite_members_folder ON favorite_members(folder_id)")
        }

        private fun mergeLessons(db: SQLiteDatabase) {
            val courses = db.rawQuery("SELECT id FROM courses ORDER BY id", null).use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0)) }
            }
            for (course in courses) {
                val ids = db.rawQuery("SELECT id FROM lessons WHERE course_id=? ORDER BY id", arrayOf(course.toString())).use { c ->
                    buildList { while (c.moveToNext()) add(c.getLong(0)) }
                }
                val target = ids.firstOrNull() ?: db.insertOrThrow("lessons", null, ContentValues().apply {
                    put("course_id", course)
                    put("name", "课程资料")
                })
                var offset = 0
                for (id in ids) {
                    val notes = db.rawQuery("SELECT id FROM notes WHERE lesson_id=? ORDER BY lesson_order,id", arrayOf(id.toString())).use { c ->
                        buildList { while (c.moveToNext()) add(c.getString(0)) }
                    }
                    for (note in notes) {
                        db.execSQL("UPDATE notes SET lesson_id=?,lesson_order=? WHERE id=?", arrayOf(target, offset++, note))
                    }
                    if (id != target) {
                        db.execSQL("UPDATE materials SET lesson_id=? WHERE lesson_id=?", arrayOf(target, id))
                        db.delete("lessons", "id=?", arrayOf(id.toString()))
                    }
                }
            }
        }

        private fun createMaterials(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE materials(id TEXT PRIMARY KEY, lesson_id INTEGER NOT NULL REFERENCES lessons(id) ON DELETE CASCADE, name TEXT NOT NULL, kind TEXT NOT NULL, pages TEXT NOT NULL)")
            db.execSQL("CREATE TABLE material_cleanup(id TEXT PRIMARY KEY, kind TEXT NOT NULL)")
            db.execSQL("CREATE TRIGGER material_deleted AFTER DELETE ON materials BEGIN INSERT OR IGNORE INTO material_cleanup VALUES (OLD.id,OLD.kind); END")
        }

        private fun createLessons(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE lessons(id INTEGER PRIMARY KEY, course_id INTEGER NOT NULL REFERENCES courses(id) ON DELETE CASCADE, name TEXT NOT NULL)")
            db.execSQL("ALTER TABLE notes ADD COLUMN lesson_id INTEGER REFERENCES lessons(id) ON DELETE SET NULL")
            db.execSQL("ALTER TABLE notes ADD COLUMN lesson_order INTEGER")
        }

        private fun createFileCleanup(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE file_cleanup(note_id TEXT PRIMARY KEY, image_path TEXT NOT NULL)")
        }

        private fun createBlockLayouts(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE block_layouts(note_id TEXT PRIMARY KEY REFERENCES notes(id) ON DELETE CASCADE, layout TEXT NOT NULL)")
        }

        private fun createLibrary(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE courses(id INTEGER PRIMARY KEY, name TEXT NOT NULL COLLATE NOCASE UNIQUE)")
            db.execSQL("ALTER TABLE notes ADD COLUMN title TEXT")
            db.execSQL("ALTER TABLE notes ADD COLUMN course_id INTEGER REFERENCES courses(id) ON DELETE SET NULL")
            db.execSQL("ALTER TABLE notes ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE notes ADD COLUMN created INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE notes ADD COLUMN trashed_at INTEGER")
            db.execSQL("UPDATE notes SET created = modified")
        }

        private fun createBoardLinks(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE board_links(note_id TEXT PRIMARY KEY REFERENCES notes(id) ON DELETE CASCADE, links TEXT NOT NULL)")
        }

        private fun createBlockReviews(db: SQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE block_reviews(" +
                    "note_id TEXT NOT NULL REFERENCES notes(id) ON DELETE CASCADE, " +
                    "block_id TEXT NOT NULL, human_texts TEXT, PRIMARY KEY(note_id, block_id))"
            )
        }
    }

    private fun defaultQuad(w: Int, h: Int) = listOf(
        w * .06f, h * .05f,
        w * .94f, h * .05f,
        w * .94f, h * .95f,
        w * .06f, h * .95f
    )
}


