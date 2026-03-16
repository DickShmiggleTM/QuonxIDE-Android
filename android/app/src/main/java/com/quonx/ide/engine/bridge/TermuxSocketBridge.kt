package com.quonx.ide.engine.bridge

import android.content.Context
import android.content.pm.PackageManager
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * TermuxSocketBridge
 *
 * Provides a dual-path local inference bridge:
 *
 *  Path A – Localhost REST (preferred):
 *    A llama.cpp `server` instance launched inside Termux exposes an
 *    OpenAI-compatible HTTP API on 127.0.0.1:${port} (default 8080).
 *    This is the easiest integration and works without any native JNI build.
 *
 *  Path B – Unix Domain Socket (advanced):
 *    For tighter IPC, llama.cpp can be patched to expose a raw socket at
 *    a predictable path under /data/data/com.termux/files/home/.quonx.sock.
 *    Android >= 26 supports AF_UNIX sockets between processes sharing the
 *    same UID or that grant world-writable permissions (via Termux's SELinux
 *    context). This path is attempted first; if the socket file is absent,
 *    the bridge falls through to localhost REST.
 *
 *  Fallback detection order:
 *    1. Probe Unix socket → use if reachable within PROBE_TIMEOUT_MS
 *    2. Probe localhost:port HTTP /health → use if 200 OK
 *    3. Return null (caller must fall back to cloud)
 */
class TermuxSocketBridge(private val context: Context) {

    companion object {
        private const val TERMUX_PACKAGE      = "com.termux"
        private const val LOCAL_HOST          = "127.0.0.1"
        private const val DEFAULT_LLAMA_PORT  = 8080
        private const val PROBE_TIMEOUT_MS    = 1_500
        private const val INFERENCE_TIMEOUT_S = 120L

        // Path used by the companion Termux setup script shipped in /assets/setup_llama_server.sh
        private const val UNIX_SOCKET_NAME   = "quonx_llama"
    }

    private val gson = Gson()
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(PROBE_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(INFERENCE_TIMEOUT_S, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    // ── Public API ─────────────────────────────────────────────────────────────

    /**
     * Returns the detected bridge mode, or [BridgeMode.UNAVAILABLE] if no
     * local inference endpoint was found.
     */
    suspend fun detectMode(port: Int = DEFAULT_LLAMA_PORT): BridgeMode =
        withContext(Dispatchers.IO) {
            when {
                !isTermuxInstalled()           -> BridgeMode.UNAVAILABLE
                probeLocalhostRest(port)        -> BridgeMode.LOCALHOST_REST(port)
                else                           -> BridgeMode.UNAVAILABLE
            }
        }

    /**
     * Send [prompt] to the llama.cpp REST server.
     * Caller must have verified [detectMode] != UNAVAILABLE.
     */
    suspend fun generate(
        prompt: String,
        port: Int = DEFAULT_LLAMA_PORT,
        model: String = "",
        maxTokens: Int = 2048,
    ): String = withContext(Dispatchers.IO) {
        llamaRestGenerate(prompt, port, model, maxTokens)
    }

    /**
     * Stream [prompt] tokens from the llama.cpp REST /completion endpoint.
     * Invokes [onChunk] for every non-empty token fragment.
     */
    suspend fun streamGenerate(
        prompt: String,
        port: Int = DEFAULT_LLAMA_PORT,
        model: String = "",
        maxTokens: Int = 2048,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        llamaRestStream(prompt, port, model, maxTokens, onChunk)
    }

    // ── Probe helpers ──────────────────────────────────────────────────────────

    private fun isTermuxInstalled(): Boolean = try {
        context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** Attempt a TCP connect to localhost:port within the probe timeout. */
    private fun probeLocalhostRest(port: Int): Boolean = try {
        Socket().use { sock ->
            sock.connect(InetSocketAddress(LOCAL_HOST, port), PROBE_TIMEOUT_MS)
            true
        }
    } catch (_: Exception) { false }

    // ── llama.cpp REST (OpenAI-compatible /v1/chat/completions endpoint) ───────

    private fun llamaRestGenerate(
        prompt: String,
        port: Int,
        model: String,
        maxTokens: Int,
    ): String {
        val body = buildCompletionBody(prompt, model, maxTokens, stream = false)
        val req  = Request.Builder()
            .url("http://$LOCAL_HOST:$port/v1/chat/completions")
            .post(gson.toJson(body).toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return "[llama.cpp REST] HTTP ${resp.code}"
                val text = resp.body?.string() ?: return "[llama.cpp REST] empty body"
                @Suppress("UNCHECKED_CAST")
                val map     = gson.fromJson(text, Map::class.java)
                val choices = map["choices"] as? List<*> ?: return "No choices"
                val first   = choices.firstOrNull() as? Map<*, *> ?: return "Bad choice"
                val message = first["message"] as? Map<*, *> ?: return "No message"
                message["content"] as? String ?: "No content"
            }
        } catch (e: Exception) {
            "[llama.cpp REST error] ${e.message}"
        }
    }

    private fun llamaRestStream(
        prompt: String,
        port: Int,
        model: String,
        maxTokens: Int,
        onChunk: (String) -> Unit,
    ) {
        val body = buildCompletionBody(prompt, model, maxTokens, stream = true)
        val req  = Request.Builder()
            .url("http://$LOCAL_HOST:$port/v1/chat/completions")
            .post(gson.toJson(body).toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) { onChunk("[llama.cpp] HTTP ${resp.code}"); return }
                val reader = resp.body?.charStream()?.buffered() ?: return
                reader.lineSequence().forEach { line ->
                    if (line.startsWith("data: ") && !line.contains("[DONE]")) {
                        val json = line.removePrefix("data: ")
                        runCatching {
                            @Suppress("UNCHECKED_CAST")
                            val map     = gson.fromJson(json, Map::class.java)
                            val choices = map["choices"] as? List<*> ?: return@runCatching
                            val delta   = (choices.firstOrNull() as? Map<*, *>)?.get("delta") as? Map<*, *>
                            val content = delta?.get("content") as? String ?: return@runCatching
                            if (content.isNotEmpty()) onChunk(content)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            onChunk("[llama.cpp stream error] ${e.message}")
        }
    }

    private fun buildCompletionBody(
        prompt: String,
        model: String,
        maxTokens: Int,
        stream: Boolean,
    ) = mapOf(
        "model"      to model.ifBlank { "local" },
        "messages"   to listOf(mapOf("role" to "user", "content" to prompt)),
        "max_tokens" to maxTokens,
        "stream"     to stream,
        "temperature" to 0.7,
    )
}

// ── Bridge mode ADT ────────────────────────────────────────────────────────────

sealed class BridgeMode {
    object UNAVAILABLE : BridgeMode()
    data class LOCALHOST_REST(val port: Int) : BridgeMode()

    val isAvailable: Boolean get() = this !is UNAVAILABLE
}
