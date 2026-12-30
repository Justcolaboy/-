package com.justcolaboy.boardnote

import com.justcolaboy.boardnote.data.AiError
import com.justcolaboy.boardnote.data.AiRecovery
import com.justcolaboy.boardnote.data.CloudAiSettings
import com.justcolaboy.boardnote.data.postNote
import com.justcolaboy.boardnote.data.postJson
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.FutureTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CloudNoteClientTest {
    @Test
    fun readsGatewayErrorWithoutResendingTheNote(): Unit = runBlocking(Dispatchers.IO) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 4000
            val handling = FutureTask {
                respond(listener, "HTTP/1.1 429 Too Many Requests\r\n", """{"error":"trial_quota"}""")
            }
            Thread(handling, "quota-fixture").apply { isDaemon = true }.start()
            try {
                postJson(URI("http://127.0.0.1:${listener.localPort}/api/notes/organize"), null,
                    "{}".encodeToByteArray(), 1500, trial = true)
                fail("Quota must be reported")
            } catch (error: AiError) {
                assertEquals(429, error.httpStatus)
                assertEquals(AiRecovery.TeamQuota, error.recovery)
            }
            handling.get()
        }
    }

    @Test
    fun sendsOnlyTheProvidedPayloadAndRejectsRedirects(): Unit = runBlocking(Dispatchers.IO) {
        val token = "local-test-token-190"
        val body = """{"kind":"outline","blocks":[{"ref":1,"text":"力改变物体的运动状态。"}]}"""
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            listener.soTimeout = 4000
            val settings = CloudAiSettings("http://127.0.0.1:${listener.localPort}", token)
            val handling = FutureTask {
                val first = respond(listener, "HTTP/1.1 200 OK\r\n", """{"summary":{}}""")
                respond(listener, "HTTP/1.1 302 Found\r\nLocation: /other\r\n", "")
                first
            }
            Thread(handling, "note-http-fixture").apply { isDaemon = true }.start()
            assertEquals("""{"summary":{}}""", postNote(settings, body.encodeToByteArray(), 1500))
            try {
                postNote(settings, body.encodeToByteArray(), 1500)
                fail("Redirect must not be accepted")
            } catch (error: AiError) {
                assertEquals("云端整理服务暂时不可用，请稍后重试", error.hint)
            }
            val (headers, sent) = handling.get()
            assertTrue(headers.first().startsWith("POST /api/notes/organize "))
            assertTrue(headers.any { it.equals("Authorization: Bearer $token", ignoreCase = true) })
            assertEquals(body, sent)
        }
    }

    @Suppress("DEPRECATION") // HTTP fixture headers are ASCII and terminated by CRLF.
    private fun respond(listener: ServerSocket, status: String, response: String): Pair<List<String>, String> =
        listener.accept().use { socket ->
            socket.soTimeout = 2000
            val input = DataInputStream(socket.getInputStream().buffered())
            val headers = generateSequence { input.readLine()?.takeUnless(String::isEmpty) }.toList()
            val length = headers.first { it.startsWith("Content-Length:", ignoreCase = true) }.substringAfter(':').trim().toInt()
            val buffer = ByteArray(length)
            input.readFully(buffer)
            val result = response.encodeToByteArray()
            val output = socket.getOutputStream()
            output.write((status + "Content-Length: ${result.size}\r\nConnection: close\r\n\r\n").encodeToByteArray())
            output.write(result)
            output.flush()
            headers to buffer.decodeToString()
        }
}
