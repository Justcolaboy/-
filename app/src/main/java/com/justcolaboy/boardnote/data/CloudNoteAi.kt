package com.justcolaboy.boardnote.data

import android.content.Context
import android.util.AtomicFile
import com.justcolaboy.boardnote.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class AiError(
    val hint: String,
    val httpStatus: Int? = null,
    val recovery: AiRecovery? = null
) : Exception(hint)
internal data class NoteReading(val original: TextNote, val organized: TextNote? = null)

@Serializable
internal data class CloudAiSettings(val server: String, val token: String, val trial: Boolean = false, val modelId: String? = null) {
    fun validEndpoint(allowLoopback: Boolean = BuildConfig.DEBUG): URI {
        if (!validToken(token)) throw AiError("请输入有效的访问令牌")
        return endpoint(server, "/api/notes/organize", allowLoopback && !trial)
    }
}

private fun validToken(token: String) = token.length in 16..512 && token.all { it.code in 33..126 }

private fun endpoint(server: String, path: String, allowLoopback: Boolean): URI {
    val uri = runCatching { URI(server.trim().trimEnd('/')) }.getOrNull()
        ?: throw AiError("请输入完整的 HTTPS 服务地址")
    val loopback = allowLoopback && uri.scheme.equals("http", true) && uri.host in setOf("127.0.0.1", "localhost")
    if ((!uri.scheme.equals("https", true) && !loopback) || uri.host.isNullOrBlank() ||
        uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
        throw AiError("请输入完整的 HTTPS 服务地址")
    }
    return URI(uri.toASCIIString() + path)
}


private val json = Json { ignoreUnknownKeys = true }
private val cloudSettingsLock = Any()
private val generation = Mutex()

private fun cloudSettingsFile(context: Context) = AtomicFile(File(context.noBackupFilesDir, "cloud-note-service.json"))

internal fun loadCloudAiSettings(context: Context): CloudAiSettings? = synchronized(cloudSettingsLock) {
    runCatching { json.decodeFromString<CloudAiSettings>(cloudSettingsFile(context).readFully().decodeToString()) }.getOrNull()
}

internal fun saveCloudAiSettings(context: Context, settings: CloudAiSettings?) = synchronized(cloudSettingsLock) {
    val file = cloudSettingsFile(context)
    if (settings == null) {
        file.delete()
    } else {
        settings.validEndpoint()
        writeAtomic(file, json.encodeToString(settings))
    }
}

@Serializable
private data class TrialAccess(
    val installId: String,
    val server: String = "",
    val token: String = "",
    val expiresAt: Long = 0,
    val inviteCode: String? = null
)

@Serializable
private data class TrialEnrollment(val installId: String, val inviteCode: String? = null)

@Serializable
private data class TrialSession(val token: String, val expiresIn: Long)

internal fun cloudAiConfigured(context: Context): Boolean =
    if (useCustomAi(context)) loadCustomAiSettings(context) != null
    else BuildConfig.PUBLIC_AI_URL.isNotEmpty() || loadCloudAiSettings(context) != null

internal fun cloudAiCanSearch(context: Context): Boolean =
    if (useCustomAi(context)) loadCustomAiSettings(context)?.supportsWeb() == true else cloudAiConfigured(context)

private suspend fun selectedSettings(context: Context, inviteCode: String? = null): CloudAiSettings {
    if (useCustomAi(context)) {
        val custom = loadCustomAiSettings(context) ?: throw AiError("请先配置自定义模型")
        return CloudAiSettings(custom.baseUrl, custom.apiKey, modelId = custom.modelId)
    }
    return if (BuildConfig.PUBLIC_AI_URL.isNotEmpty()) publicSettings(context, inviteCode = inviteCode)
        else loadCloudAiSettings(context) ?: throw AiError("请先在设置中配置联网整理服务")
}

private suspend fun publicSettings(
    context: Context, inviteCode: String? = null
): CloudAiSettings {
    val server = BuildConfig.PUBLIC_AI_URL
    val file = AtomicFile(File(context.noBackupFilesDir, "cloud-note-trial.json"))
    val saved = runCatching { json.decodeFromString<TrialAccess>(file.readFully().decodeToString()) }.getOrNull()
    val access = saved ?: TrialAccess(UUID.randomUUID().toString()).also {
        writeAtomic(file, json.encodeToString(it))
    }
    if (inviteCode == null && access.server == server &&
        access.expiresAt > System.currentTimeMillis() + 5_000) {
        return CloudAiSettings(server, access.token, trial = true)
    }

    val invitation = inviteCode ?: access.inviteCode?.takeIf { access.server == server }
    val body = json.encodeToString(TrialEnrollment(access.installId, invitation)).encodeToByteArray()
    val response = postJson(endpoint(server, "/api/session", false), null, body, 12_000)
    val session = try { json.decodeFromString<TrialSession>(response) }
    catch (_: IllegalArgumentException) { throw AiError("暂时无法连接整理服务，可重试。") }
    if (session.expiresIn !in 1..86_400 || !validToken(session.token)) {
        throw AiError("整理服务返回了无效凭证，可重试。")
    }
    val updated = access.copy(server = server, token = session.token, inviteCode = invitation,
        expiresAt = System.currentTimeMillis() + session.expiresIn * 1_000)
    writeAtomic(file, json.encodeToString(updated))
    return CloudAiSettings(server, session.token, trial = true)
}

private fun writeAtomic(file: AtomicFile, value: String) {
    val stream = file.startWrite()
    try {
        stream.write(value.encodeToByteArray())
        file.finishWrite(stream)
    } catch (e: Exception) {
        file.failWrite(stream)
        throw e
    }
}


private fun cacheFor(context: Context, id: String, raw: TextNote): NoteOutputCache {
    val content = json.encodeToString(raw.cloudBlocks())
    val review = raw.body.joinToString("|") { "${it.source.id}:${it.locked}:${it.needsReview}" }
    val key = MessageDigest.getInstance("SHA-256").digest("cloud-v1\n$content\n$review".encodeToByteArray())
        .joinToString("") { "%02x".format(it) }
    return NoteOutputCache(context.noBackupFilesDir, id, key)
}

internal suspend fun readNote(context: Context, repository: NoteRepository, id: String): NoteReading =
    withContext(Dispatchers.IO) {
        val record = requireNotNull(repository.get(id))
        val raw = textNoteFor(requireNotNull(repository.result(record)))
        if (!record.textOrganized) return@withContext NoteReading(raw)
        val organized = try {
            loadCloudResult(context, repository, record, raw)?.let { applyCloudResult(raw, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) { null }
        NoteReading(raw, organized)
    }

private suspend fun loadCloudResult(context: Context, repository: NoteRepository, record: NoteRecord, raw: TextNote): CloudNoteResult? {
    val stored = cacheFor(context, record.id, raw).read()?.let { json.decodeFromString<CloudNoteResult>(it) }
        ?: repository.importedAi(record.id) ?: return null
    return stored.copy(course = repository.currentCourseSources(record, stored.course))
}

internal suspend fun archivedAi(context: Context, repository: NoteRepository, record: NoteRecord, raw: TextNote): CloudNoteResult? =
    if (record.textOrganized) loadCloudResult(context, repository, record, raw) else null

internal suspend fun localNote(context: Context, repository: NoteRepository, id: String): TextNote {
    val reading = readNote(context, repository, id)
    return reading.organized ?: reading.original
}

internal suspend fun organizeNote(
    context: Context, repository: NoteRepository, id: String,
    inviteCode: String? = null, onSummary: (String) -> Unit = {}
): TextNote = withContext(Dispatchers.IO) {
    generation.withLock {
        val record = requireNotNull(repository.get(id))
        val raw = textNoteFor(requireNotNull(repository.result(record)))
        val blocks = raw.cloudBlocks()
        if (blocks.sumOf { it.text.count(Char::isLetterOrDigit) } < 12) throw AiError("可用文字太少，请先核对或补充正文")
        if (blocks.size > 300 || blocks.sumOf { it.text.length } > 24_000) throw AiError("这页内容太长，请分开整理")

        val settings = selectedSettings(context, inviteCode)
        val course = repository.courseSources(record, raw)
        val request = if (course.isEmpty()) CloudRequest("outline", blocks)
            else CloudRequest("course", blocks, course.map { it.input })
        val outline = cloudRequest<CloudOutline>(settings, request, onSummary)
        val cache = cacheFor(context, id, raw)
        val previous = runCatching { cache.read()?.let { json.decodeFromString<CloudNoteResult>(it) } }.getOrNull()
        val result = CloudNoteResult(outline, previous?.proofread, course, previous?.supplements.orEmpty())
        val draft = try { applyCloudResult(raw, result) }
        catch (_: IllegalArgumentException) {
            throw AiError("生成内容没有可核对的笔记来源，已保留正文。可重试。")
        }
        currentCoroutineContext().ensureActive()
        repository.saveAiOutput(id, cache, json.encodeToString(result), markOrganized = true)

        draft
    }
}

internal suspend fun proofreadNote(context: Context, repository: NoteRepository, id: String, inviteCode: String? = null): TextNote =
    withContext(Dispatchers.IO) {
        generation.withLock {
            val record = requireNotNull(repository.get(id))
            val raw = textNoteFor(requireNotNull(repository.result(record)))
            val result = loadCloudResult(context, repository, record, raw) ?: throw AiError("请先完成笔记整理")
            val eligible = raw.proofreadBlocks()
            if (eligible.isEmpty()) return@withLock applyCloudResult(raw, result)
            val settings = selectedSettings(context, inviteCode)
            val corrections = cloudRequest<CloudProofread>(settings, CloudRequest("proofread", eligible))
            val accepted = applyCloudResult(raw, result.copy(proofread = corrections)).body
            val retained = result.proofread?.corrections.orEmpty().associateBy { it.ref }
            val additions = corrections.corrections.take(8).filter {
                val block = accepted.getOrNull(it.ref - 1)
                block?.repaired == true && block.text == it.text.trim()
            }.associateBy { it.ref }
            val updated = result.copy(proofread = CloudProofread((retained + additions).values.toList()))
            val note = applyCloudResult(raw, updated)
            currentCoroutineContext().ensureActive()
            repository.saveAiOutput(id, cacheFor(context, id, raw), json.encodeToString(updated))
            note
        }
    }

internal suspend fun searchNoteSupplement(
    context: Context, repository: NoteRepository, id: String, topic: String, inviteCode: String? = null
): TextNote =
    withContext(Dispatchers.IO) {
        generation.withLock {
            val record = requireNotNull(repository.get(id))
            val raw = textNoteFor(requireNotNull(repository.result(record)))
            val result = loadCloudResult(context, repository, record, raw) ?: throw AiError("请先完成笔记整理")
            val query = topic.trim()
            if (query.isBlank() || query.length > 80 || query.any { it == '\n' || it == '\r' }) throw AiError("请输入 1 到 80 个字的检索主题")
            val settings = selectedSettings(context, inviteCode)
            val request = CloudRequest("web", listOf(CloudBlock(1, query)))
            val found = try {
                cloudRequest<WebSupplements>(settings, request)
            } catch (error: AiError) {
                if (settings.modelId == null && error.httpStatus == 400) {
                    throw AiError("当前网关尚未提供网页搜索，请联系团队管理员", 400)
                }
                throw error
            }
            val updated = result.copy(supplements = found.supplements)
            val note = applyCloudResult(raw, updated)
            if (note.supplements.isEmpty()) throw AiError("没有找到可核对的网页出处，请换个主题重试")
            currentCoroutineContext().ensureActive()
            repository.saveAiOutput(id, cacheFor(context, id, raw), json.encodeToString(updated))
            note
        }
    }

private suspend inline fun <reified T> cloudRequest(
    settings: CloudAiSettings, request: CloudRequest, noinline onSummary: ((String) -> Unit)? = null
): T {
    if (settings.modelId != null) {
        val response = customRequest(settings, request)
        return try { json.decodeFromJsonElement<T>(response) }
        catch (_: IllegalArgumentException) { throw AiError("模型返回了不完整的整理结果，可重试。") }
    }
    val data = json.encodeToString(request).encodeToByteArray()
    if (data.size > 128 * 1024) throw AiError("这页内容太长，请分开整理")
    val response = postNote(settings, data, if (request.kind == "proofread") 25_000 else 55_000, onSummary)
    return try { json.decodeFromString<T>(response) }
    catch (_: IllegalArgumentException) { throw AiError("服务返回了不完整的整理结果，可重试。") }
}

internal suspend fun requestStudyExplanation(context: Context, request: CloudRequest, invite: String?): StudyExplanation =
    withContext(Dispatchers.IO) { cloudRequest(selectedSettings(context, invite), request) }

internal suspend fun requestStudyQuiz(context: Context, request: CloudRequest, invite: String?): StudyQuiz =
    withContext(Dispatchers.IO) { cloudRequest(selectedSettings(context, invite), request) }

internal suspend fun requestExamSources(context: Context, query: String, invite: String?): List<WebSupplement> =
    withContext(Dispatchers.IO) {
        val found: WebSupplements = cloudRequest(selectedSettings(context, invite), CloudRequest("exam", listOf(CloudBlock(1, query))))
        found.supplements.mapNotNull { item ->
            val sources = item.sources.filter(WebSource::valid)
            item.copy(sources = sources).takeIf { item.text.isNotBlank() && sources.isNotEmpty() }
        }
    }

internal suspend fun requestFramework(context: Context, request: CloudRequest, invite: String?): FrameworkResponse =
    withContext(Dispatchers.IO) { cloudRequest(selectedSettings(context, invite), request) }

internal suspend fun postNote(
    settings: CloudAiSettings, data: ByteArray, readTimeout: Int, onSummary: ((String) -> Unit)? = null
): String {
    val authorization = if (settings.trial) "X-BoardNote-Trial-Token" to settings.token
        else "Authorization" to "Bearer ${settings.token}"
    return postJson(settings.validEndpoint(), authorization, data, readTimeout, settings.trial, onSummary)
}

private const val ORGANIZE_STREAM = "application/vnd.boardnote.organize+ndjson"

internal suspend fun postJson(
    endpoint: URI, authorization: Pair<String, String>?, data: ByteArray, readTimeout: Int, trial: Boolean = true,
    onSummary: ((String) -> Unit)? = null
): String =
    suspendCancellableCoroutine { continuation ->
        val connection = endpoint.toURL().openConnection() as HttpURLConnection
        continuation.invokeOnCancellation { connection.disconnect() }
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = 8_000
            connection.readTimeout = readTimeout
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("Accept", if (onSummary == null) "application/json" else ORGANIZE_STREAM)
            authorization?.let { connection.setRequestProperty(it.first, it.second) }
            connection.setFixedLengthStreamingMode(data.size)
            if (continuation.isActive) {
                connection.outputStream.use { it.write(data) }
                val code = connection.responseCode
                if (code != HttpURLConnection.HTTP_OK) {
                    val error = runCatching {
                        val bytes = connection.errorStream?.use { it.readAtMost(4096) }
                        bytes?.decodeToString()?.let {
                            json.parseToJsonElement(it).let { element ->
                                (element as? kotlinx.serialization.json.JsonObject)?.get("error")
                                    ?.let { value -> (value as? kotlinx.serialization.json.JsonPrimitive)?.content }
                            }
                        }
                    }.getOrNull()
                    throw classifyAiFailure(code, error, trial)
                }
                if (onSummary != null && connection.contentType?.substringBefore(';') == ORGANIZE_STREAM) {
                    val result = connection.inputStream.buffered().use {
                        readOrganizationStream(it, trial) { text ->
                            if (continuation.isActive) onSummary(text)
                        }
                    }
                    continuation.resume(result)
                    return@suspendCancellableCoroutine
                }
                val bytes = connection.inputStream.use { stream ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(4096)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > 64 * 1024) throw AiError("云端结果过长，请重试")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                continuation.resume(bytes.decodeToString())
            }
        } catch (e: Exception) {
            val failure = when (e) {
                is AiError -> e
                is SocketTimeoutException -> AiError(recoveryHint(AiRecovery.Timeout), recovery = AiRecovery.Timeout)
                is IOException -> AiError(recoveryHint(AiRecovery.Network), recovery = AiRecovery.Network)
                else -> e
            }
            continuation.resumeWithException(failure)
        } finally {
            connection.disconnect()
        }
    }

internal fun readOrganizationStream(input: java.io.InputStream, trial: Boolean, onSummary: (String) -> Unit): String {
    val line = ByteArrayOutputStream()
    var seenSummary = false
    while (true) {
        val byte = input.read()
        if (byte < 0 || line.size() > 96 * 1024) throw AiError("云端整理未完整返回，可重试")
        if (byte != 10) {
            line.write(byte)
            continue
        }
        val event = try { json.parseToJsonElement(line.toByteArray().decodeToString()) as? JsonObject }
        catch (_: IllegalArgumentException) { null }
        if (event == null) throw AiError("云端整理格式有误，可重试")
        fun field(key: String) = event[key] as? JsonPrimitive
        line.reset()
        when (field("event")?.content) {
            "summary" -> {
                if (seenSummary) throw AiError("云端整理格式有误，可重试")
                seenSummary = true
                field("text")?.takeIf { it.isString }?.content?.takeIf { it.length in 8..580 }?.let(onSummary)
            }
            "result" -> return (event["result"] as? JsonObject)?.toString()
                ?: throw AiError("云端整理未完整返回，可重试")
            "error" -> throw classifyAiFailure(field("status")?.intOrNull ?: 502, field("error")?.content, trial)
            else -> throw AiError("云端整理格式有误，可重试")
        }
    }
}

private fun java.io.InputStream.readAtMost(limit: Int): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(512)
    while (output.size() < limit) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size()))
        if (count < 0) break
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
