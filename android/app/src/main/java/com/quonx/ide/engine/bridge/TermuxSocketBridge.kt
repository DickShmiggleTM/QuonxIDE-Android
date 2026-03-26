package com.quonx.ide.engine.bridge

import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

/**
 * TermuxSocketBridge
 *
 * Connects to a llama.cpp HTTP inference server running inside Termux on the
 * same device.  The user starts the server manually in Termux:
 *
 *   ./llama-server -m ~/models/phi-3-mini.gguf --host 127.0.0.1 --port 8080
 *
 * The server exposes an OpenAI-compatible REST API at localhost.
 * This bridge provides:
 *   • [isAlive]  – fast health probe (2-second timeout)
 *   • [generate] – blocking non-streaming completion
 *   • [stream]   – real SSE streaming completion via [onChunk] callback
 *
 * If the server is unreachable the methods return graceful error strings
 * instead of throwing, so the [InferenceRouter] can fall back to cloud.
 */
class TermuxSocketBridge(private val port: Int = 8080) {

    private val gson = Gson()

    private val probeClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    private val inferenceClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val baseUrl get() = "http://127.0.0.1:$port/"

    private val probeApi: LlamaServerApi by lazy {
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(probeClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(LlamaServerApi::class.java)
    }

    private val api: LlamaServerApi by lazy {
        Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(inferenceClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(LlamaServerApi::class.java)
    }

    // ── Public API ────────────────────────────────────────────────────────────

    /**
     * Returns true if the llama.cpp server is running and healthy.
     * Uses a 2-second timeout so router probing stays fast.
     */
    suspend fun isAlive(): Boolean = withContext(Dispatchers.IO) {
        try {
            val resp = probeApi.health()
            resp.isSuccessful
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Non-streaming text generation.  Returns the complete response string.
     */
    suspend fun generate(prompt: String): String = withContext(Dispatchers.IO) {
        try {
            val response = api.chatCompletion(
                LlamaChatRequest(
                    messages = listOf(LlamaChatMessage("user", prompt)),
                    stream   = false,
                )
            )
            response.choices.firstOrNull()?.message?.content
                ?: "[llama.cpp] Empty response from server."
        } catch (e: Exception) {
            "[llama.cpp error] ${e.message}"
        }
    }

    /**
     * Streaming generation.  Reads SSE events line-by-line and calls [onChunk]
     * with each content delta.
     *
     * SSE event format (OpenAI-compatible):
     *   data: {"choices":[{"delta":{"content":"hello "}}]}
     *   data: [DONE]
     */
    suspend fun stream(prompt: String, onChunk: (String) -> Unit) =
        withContext(Dispatchers.IO) {
            try {
                val response = api.chatCompletionStream(
                    LlamaStreamRequest(
                        messages = listOf(LlamaChatMessage("user", prompt)),
                        stream   = true,
                    )
                )

                val body = response.body()
                    ?: run { onChunk("[llama.cpp] No response body."); return@withContext }

                body.byteStream().bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!line.startsWith("data:")) continue
                        val payload = line.removePrefix("data:").trim()
                        if (payload == "[DONE]") break

                        try {
                            val chunk = gson.fromJson(payload, LlamaChatResponse::class.java)
                            val delta = chunk.choices.firstOrNull()?.delta?.content
                            if (!delta.isNullOrEmpty()) onChunk(delta)
                        } catch (_: Exception) {
                            // Malformed SSE chunk – skip silently
                        }
                    }
                }
            } catch (e: Exception) {
                onChunk("[llama.cpp stream error] ${e.message}")
            }
        }
}
