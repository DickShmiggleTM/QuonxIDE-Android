package com.quonx.ide.engine.inference

import android.net.LocalSocket
import android.net.LocalSocketAddress
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit

/**
 * TermuxSocketBridge
 *
 * Communicates with a llama.cpp server running inside Termux via a
 * Unix Domain Socket (UDS).  This bypasses Android's restriction on
 * launching external processes while still using the full Linux environment
 * that Termux provides.
 *
 * Setup (user runs once in Termux):
 *   pkg install llama.cpp
 *   llama-server --model ~/models/codellama.gguf \
 *                --host unix:/data/data/com.termux/files/home/quonx.sock \
 *                --port 0
 *
 * The socket path is world-readable if Termux's HOME is accessible, but we
 * also support the fallback path via Termux's shared directory.
 */
class TermuxSocketBridge(
    private val socketPath: String = DEFAULT_SOCKET_PATH,
) {
    companion object {
        const val DEFAULT_SOCKET_PATH = "/data/data/com.termux/files/home/quonx.sock"
        const val ALT_SOCKET_PATH     = "/data/local/tmp/quonx_llama.sock"
        private const val CONNECT_TIMEOUT_MS = 3_000L
        private const val READ_TIMEOUT_MS    = 120_000L
    }

    private val gson = Gson()

    /** Returns true if the UDS exists and accepts connections. */
    fun isAvailable(): Boolean {
        return try {
            LocalSocket().use { socket ->
                socket.connect(LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM))
                true
            }
        } catch (_: Exception) { false }
    }

    /**
     * Send a completion request to the llama.cpp Unix socket server.
     * The server must expose an HTTP-over-UDS endpoint compatible with
     * the OpenAI-style `/completion` path.
     */
    suspend fun complete(prompt: String, maxTokens: Int = 2048): String =
        withContext(Dispatchers.IO) {
            try {
                LocalSocket().use { socket ->
                    socket.connect(
                        LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM)
                    )

                    val body = gson.toJson(
                        mapOf(
                            "prompt"      to prompt,
                            "n_predict"   to maxTokens,
                            "temperature" to 0.1,
                            "stop"        to listOf("</s>", "User:", "\n\n\n"),
                        )
                    )

                    // Write raw HTTP/1.1 request over the socket
                    val http = buildString {
                        appendLine("POST /completion HTTP/1.1")
                        appendLine("Host: localhost")
                        appendLine("Content-Type: application/json")
                        appendLine("Content-Length: ${body.toByteArray().size}")
                        appendLine("Connection: close")
                        appendLine()
                        append(body)
                    }

                    OutputStreamWriter(socket.outputStream).use { writer ->
                        writer.write(http)
                        writer.flush()
                    }

                    // Read response
                    val response = BufferedReader(InputStreamReader(socket.inputStream)).use { reader ->
                        val sb = StringBuilder()
                        var line = reader.readLine()
                        var bodyStarted = false
                        while (line != null) {
                            if (bodyStarted) sb.appendLine(line)
                            if (line.isEmpty()) bodyStarted = true
                            line = reader.readLine()
                        }
                        sb.toString()
                    }

                    @Suppress("UNCHECKED_CAST")
                    val json = gson.fromJson(response.trim(), Map::class.java)
                    json["content"] as? String ?: "No content field in llama.cpp response"
                }
            } catch (e: Exception) {
                throw InferenceUnavailableException("UDS bridge error: ${e.message}", e)
            }
        }

    /**
     * Stream tokens from the UDS server.
     * llama.cpp server-sent-events format: `data: {"content":"tok","stop":false}`
     */
    suspend fun streamComplete(
        prompt: String,
        maxTokens: Int = 2048,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        try {
            LocalSocket().use { socket ->
                socket.connect(
                    LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM)
                )

                val body = gson.toJson(
                    mapOf(
                        "prompt"      to prompt,
                        "n_predict"   to maxTokens,
                        "temperature" to 0.1,
                        "stream"      to true,
                        "stop"        to listOf("</s>", "User:", "\n\n\n"),
                    )
                )

                val http = buildString {
                    appendLine("POST /completion HTTP/1.1")
                    appendLine("Host: localhost")
                    appendLine("Content-Type: application/json")
                    appendLine("Content-Length: ${body.toByteArray().size}")
                    appendLine("Connection: close")
                    appendLine()
                    append(body)
                }

                OutputStreamWriter(socket.outputStream).use { w -> w.write(http); w.flush() }

                BufferedReader(InputStreamReader(socket.inputStream)).use { reader ->
                    var bodyStarted = false
                    var line = reader.readLine()
                    while (line != null) {
                        if (!bodyStarted) {
                            if (line.isEmpty()) bodyStarted = true
                        } else if (line.startsWith("data: ")) {
                            val jsonPart = line.removePrefix("data: ").trim()
                            if (jsonPart == "[DONE]") return@use
                            try {
                                @Suppress("UNCHECKED_CAST")
                                val ev = gson.fromJson(jsonPart, Map::class.java)
                                val chunk = ev["content"] as? String ?: ""
                                if (chunk.isNotEmpty()) onChunk(chunk)
                                if (ev["stop"] == true) return@use
                            } catch (_: Exception) {}
                        }
                        line = reader.readLine()
                    }
                }
            }
        } catch (e: Exception) {
            throw InferenceUnavailableException("UDS stream error: ${e.message}", e)
        }
    }
}

class InferenceUnavailableException(msg: String, cause: Throwable? = null) : Exception(msg, cause)
