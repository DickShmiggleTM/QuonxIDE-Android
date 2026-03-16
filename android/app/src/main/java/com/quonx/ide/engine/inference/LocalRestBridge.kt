package com.quonx.ide.engine.inference

import com.google.gson.Gson
import com.google.gson.stream.JsonReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * LocalRestBridge
 *
 * Communicates with a locally-running inference server over localhost HTTP.
 * Supports both:
 *  1. **llama.cpp server** (--port 8080) at `/completion` or `/v1/chat/completions`
 *  2. **Ollama** (default port 11434) at `/api/generate`
 *
 * The bridge also handles the **Server-Sent Events** (SSE) streaming protocol
 * used by llama.cpp server's streaming endpoint.
 *
 * To run in Termux with localhost:
 *   llama-server -m ~/models/codellama.gguf --port 8080 --host 0.0.0.0
 */
class LocalRestBridge(
    private val baseUrl: String = "http://127.0.0.1:8080",
    private val serverType: ServerType = ServerType.LLAMA_CPP,
) {
    enum class ServerType { LLAMA_CPP, OLLAMA }

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()
    private val gson = Gson()

    /** Probe the server to check if it's responding. */
    fun isAvailable(): Boolean = try {
        val url = when (serverType) {
            ServerType.LLAMA_CPP -> "$baseUrl/health"
            ServerType.OLLAMA    -> "$baseUrl/api/tags"
        }
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { it.isSuccessful || it.code == 404 }
    } catch (_: Exception) { false }

    /** Blocking (non-streaming) completion. */
    suspend fun complete(
        prompt: String,
        model: String = "default",
        maxTokens: Int = 2048,
    ): String = withContext(Dispatchers.IO) {
        when (serverType) {
            ServerType.LLAMA_CPP -> llamaCppComplete(prompt, maxTokens)
            ServerType.OLLAMA    -> ollamaComplete(prompt, model, maxTokens)
        }
    }

    /** Streaming completion via SSE. */
    suspend fun streamComplete(
        prompt: String,
        model: String = "default",
        maxTokens: Int = 2048,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        when (serverType) {
            ServerType.LLAMA_CPP -> llamaCppStream(prompt, maxTokens, onChunk)
            ServerType.OLLAMA    -> ollamaStream(prompt, model, maxTokens, onChunk)
        }
    }

    // ── llama.cpp server ───────────────────────────────────────────────────────

    private fun llamaCppComplete(prompt: String, maxTokens: Int): String {
        val body = gson.toJson(
            mapOf("prompt" to prompt, "n_predict" to maxTokens, "stream" to false)
        )
        val req = Request.Builder()
            .url("$baseUrl/completion")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw InferenceUnavailableException("llama.cpp HTTP ${resp.code}")
            val text = resp.body?.string() ?: throw InferenceUnavailableException("Empty llama.cpp body")
            @Suppress("UNCHECKED_CAST")
            (gson.fromJson(text, Map::class.java)["content"] as? String)
                ?: throw InferenceUnavailableException("No 'content' in llama.cpp response")
        }
    }

    private fun llamaCppStream(prompt: String, maxTokens: Int, onChunk: (String) -> Unit) {
        val body = gson.toJson(
            mapOf("prompt" to prompt, "n_predict" to maxTokens, "stream" to true)
        )
        val req = Request.Builder()
            .url("$baseUrl/completion")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw InferenceUnavailableException("llama.cpp stream HTTP ${resp.code}")
            BufferedReader(InputStreamReader(resp.body!!.byteStream())).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    if (line.startsWith("data: ")) {
                        val json = line.removePrefix("data: ").trim()
                        if (json == "[DONE]") return
                        try {
                            @Suppress("UNCHECKED_CAST")
                            val ev = gson.fromJson(json, Map::class.java)
                            val chunk = ev["content"] as? String ?: ""
                            if (chunk.isNotEmpty()) onChunk(chunk)
                            if (ev["stop"] == true) return
                        } catch (_: Exception) {}
                    }
                    line = reader.readLine()
                }
            }
        }
    }

    // ── Ollama ─────────────────────────────────────────────────────────────────

    private fun ollamaComplete(prompt: String, model: String, maxTokens: Int): String {
        val body = gson.toJson(
            mapOf("model" to model, "prompt" to prompt, "stream" to false,
                "options" to mapOf("num_predict" to maxTokens))
        )
        val req = Request.Builder()
            .url("$baseUrl/api/generate")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw InferenceUnavailableException("Ollama HTTP ${resp.code}")
            val text = resp.body?.string() ?: throw InferenceUnavailableException("Empty Ollama body")
            @Suppress("UNCHECKED_CAST")
            (gson.fromJson(text, Map::class.java)["response"] as? String)
                ?: throw InferenceUnavailableException("No 'response' in Ollama output")
        }
    }

    private fun ollamaStream(prompt: String, model: String, maxTokens: Int, onChunk: (String) -> Unit) {
        val body = gson.toJson(
            mapOf("model" to model, "prompt" to prompt, "stream" to true,
                "options" to mapOf("num_predict" to maxTokens))
        )
        val req = Request.Builder()
            .url("$baseUrl/api/generate")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw InferenceUnavailableException("Ollama stream HTTP ${resp.code}")
            BufferedReader(InputStreamReader(resp.body!!.byteStream())).use { reader ->
                var line = reader.readLine()
                while (line != null) {
                    try {
                        @Suppress("UNCHECKED_CAST")
                        val ev = gson.fromJson(line, Map::class.java)
                        val chunk = ev["response"] as? String ?: ""
                        if (chunk.isNotEmpty()) onChunk(chunk)
                        if (ev["done"] == true) return
                    } catch (_: Exception) {}
                    line = reader.readLine()
                }
            }
        }
    }
}
