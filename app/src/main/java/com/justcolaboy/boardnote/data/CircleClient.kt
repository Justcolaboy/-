package com.justcolaboy.boardnote.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal class CircleClient(context: Context, private val base: String) {
    private val storage = android.util.AtomicFile(java.io.File(context.noBackupFilesDir, "circle-token"))
    private fun token() = runCatching { storage.readFully().toString(Charsets.UTF_8) }.getOrNull()
    fun forgetSession() { storage.delete() }
    val signedIn get() = !token().isNullOrBlank()
    private suspend fun request(path: String, method: String, data: JSONObject? = null): ByteArray =
        withContext(Dispatchers.IO) {
            val root = URL(base)
            require(root.protocol == "https" && root.host.isNotBlank() && root.userInfo == null && root.query == null && root.ref == null)
            val url = URL(base.trimEnd('/') + "/api/circles" + path)
            val c = url.openConnection() as HttpURLConnection
            try {
                c.requestMethod = method
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 30000
                token()?.let { c.setRequestProperty("Authorization", "Bearer " + it) }
                if (data != null) {
                    c.doOutput = true
                    c.setRequestProperty("Content-Type", "application/json")
                    c.outputStream.use { it.write(data.toString().toByteArray()) }
                }
                check(c.responseCode in 200..299) { "请求失败，HTTP " + c.responseCode }
                c.inputStream.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        require(out.size() + n <= 12 * 1024 * 1024)
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
            } finally { c.disconnect() }
        }
    suspend fun json(path: String = "", method: String = "GET", data: JSONObject? = null) =
        JSONObject(request(path, method, data).toString(Charsets.UTF_8))
    suspend fun image(circle: String, post: String) = request("/$circle/posts/$post/image", "GET")
    suspend fun register(name: String) {
        val token = json("/session", "POST", JSONObject().put("nickname", name)).getString("token")
        val stream = storage.startWrite()
        try { stream.write(token.toByteArray()); storage.finishWrite(stream) }
        catch (e: Exception) { storage.failWrite(stream); throw e }
    }
}
