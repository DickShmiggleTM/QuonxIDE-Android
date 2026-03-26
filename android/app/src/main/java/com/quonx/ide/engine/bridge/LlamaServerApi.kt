package com.quonx.ide.engine.bridge

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Streaming

// ── Request / Response DTOs ───────────────────────────────────────────────────

data class LlamaHealthResponse(val status: String = "")

data class LlamaChatMessage(val role: String, val content: String)

data class LlamaChatRequest(
    val model: String = "local",
    val messages: List<LlamaChatMessage>,
    val stream: Boolean = false,
    val temperature: Double = 0.7,
    val max_tokens: Int = 2048,
)

data class LlamaStreamRequest(
    val model: String = "local",
    val messages: List<LlamaChatMessage>,
    val stream: Boolean = true,
    val temperature: Double = 0.7,
    val max_tokens: Int = 2048,
)

data class LlamaChoice(
    val message: LlamaChatMessage? = null,
    val delta: LlamaChatDelta? = null,
    val finish_reason: String? = null,
)

data class LlamaChatDelta(val content: String? = null)

data class LlamaChatResponse(
    val choices: List<LlamaChoice> = emptyList(),
)

// ── Retrofit Service ──────────────────────────────────────────────────────────

/**
 * Retrofit interface for llama.cpp's built-in OpenAI-compatible HTTP server.
 *
 * Start the server in Termux with:
 *   ./llama-server -m model.gguf --host 127.0.0.1 --port 8080
 *
 * The server exposes the standard OpenAI Chat Completions API which this
 * interface targets.
 */
interface LlamaServerApi {

    /** Health probe – returns {"status":"ok"} when the server is ready. */
    @GET("health")
    suspend fun health(): Response<LlamaHealthResponse>

    /** Non-streaming chat completion. */
    @POST("v1/chat/completions")
    suspend fun chatCompletion(@Body request: LlamaChatRequest): LlamaChatResponse

    /**
     * Streaming chat completion.
     * The response body contains newline-delimited SSE events:
     *   data: {"choices":[{"delta":{"content":"..."}}]}
     *   data: [DONE]
     */
    @Streaming
    @POST("v1/chat/completions")
    suspend fun chatCompletionStream(@Body request: LlamaStreamRequest): Response<ResponseBody>
}
