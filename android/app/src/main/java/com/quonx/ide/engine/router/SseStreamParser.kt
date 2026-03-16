package com.quonx.ide.engine.router

import com.google.gson.Gson
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * SseStreamParser
 *
 * Provides real Server-Sent Events (SSE) streaming for OpenAI-compatible
 * `/v1/chat/completions` endpoints used by OpenRouter, Mistral, and the
 * local llama.cpp server.
 *
 * Protocol:
 *   POST with `"stream": true` → chunked response where each line is
 *   `data: {...}` JSON or `data: [DONE]` to signal end of stream.
 *
 * Each delta's `choices[0].delta.content` fragment is forwarded to
 * [onChunk] so the caller accumulates the full response.
 *
 * Gemini uses a different streaming format (see [streamGemini]).
 */
object SseStreamParser {

    private val gson = Gson()

    /**
     * Stream an OpenAI-compatible SSE endpoint.
     *
     * @param client     OkHttpClient (should have long read timeout: 120s+)
     * @param url        Full endpoint URL
     * @param headers    Map of header name → value (must include Authorization)
     * @param requestBody  Pre-serialised JSON request body with `"stream": true`
     * @param onChunk    Called for every non-empty content fragment
     * @return           Full accumulated response string
     */
    fun streamOpenAiCompat(
        client: OkHttpClient,
        url: String,
        headers: Map<String, String>,
        requestBody: String,
        onChunk: (String) -> Unit,
    ): String {
        val body = requestBody.toRequestBody("application/json".toMediaType())
        val reqBuilder = Request.Builder().url(url).post(body)
        headers.forEach { (k, v) -> reqBuilder.addHeader(k, v) }

        val accumulated = StringBuilder()

        try {
            client.newCall(reqBuilder.build()).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = "[SSE HTTP ${response.code}] ${response.message}"
                    onChunk(err)
                    return err
                }

                val reader = response.body?.charStream()?.buffered()
                    ?: run {
                        val err = "[SSE] Empty response body"
                        onChunk(err)
                        return err
                    }

                reader.lineSequence().forEach { line ->
                    when {
                        line == "data: [DONE]" -> return@forEach
                        line.startsWith("data: ") -> {
                            val json = line.removePrefix("data: ").trim()
                            if (json.isBlank()) return@forEach
                            runCatching {
                                @Suppress("UNCHECKED_CAST")
                                val map     = gson.fromJson(json, Map::class.java)
                                val choices = map["choices"] as? List<*> ?: return@runCatching
                                val delta   = (choices.firstOrNull() as? Map<*, *>)
                                    ?.get("delta") as? Map<*, *> ?: return@runCatching
                                val content = delta["content"] as? String ?: return@runCatching
                                if (content.isNotEmpty()) {
                                    accumulated.append(content)
                                    onChunk(content)
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            val err = "[SSE IOException] ${e.message}"
            onChunk(err)
            return accumulated.toString().ifEmpty { err }
        }

        return accumulated.toString()
    }

    /**
     * Stream Gemini's `streamGenerateContent` SSE endpoint.
     *
     * Gemini wraps each chunk in `candidates[0].content.parts[0].text`.
     * The endpoint is:
     *   POST .../v1beta/models/{model}:streamGenerateContent?alt=sse&key={apiKey}
     */
    fun streamGemini(
        client: OkHttpClient,
        baseUrl: String,
        model: String,
        apiKey: String,
        requestBody: String,
        onChunk: (String) -> Unit,
    ): String {
        val url = "${baseUrl}v1beta/models/$model:streamGenerateContent?alt=sse&key=$apiKey"
        val body = requestBody.toRequestBody("application/json".toMediaType())
        val req  = Request.Builder().url(url).post(body).build()

        val accumulated = StringBuilder()

        try {
            client.newCall(req).execute().use { response ->
                if (!response.isSuccessful) {
                    val err = "[Gemini SSE HTTP ${response.code}]"
                    onChunk(err); return err
                }
                val reader = response.body?.charStream()?.buffered() ?: return ""
                reader.lineSequence().forEach { line ->
                    if (!line.startsWith("data: ")) return@forEach
                    val json = line.removePrefix("data: ").trim()
                    if (json.isBlank()) return@forEach
                    runCatching {
                        @Suppress("UNCHECKED_CAST")
                        val map        = gson.fromJson(json, Map::class.java)
                        val candidates = map["candidates"] as? List<*> ?: return@runCatching
                        val content    = (candidates.firstOrNull() as? Map<*, *>)
                            ?.get("content") as? Map<*, *> ?: return@runCatching
                        val parts      = content["parts"] as? List<*> ?: return@runCatching
                        val text       = (parts.firstOrNull() as? Map<*, *>)
                            ?.get("text") as? String ?: return@runCatching
                        if (text.isNotEmpty()) {
                            accumulated.append(text)
                            onChunk(text)
                        }
                    }
                }
            }
        } catch (e: IOException) {
            val err = "[Gemini SSE IOException] ${e.message}"
            onChunk(err)
            return accumulated.toString().ifEmpty { err }
        }

        return accumulated.toString()
    }

    /**
     * Build a streaming OkHttpClient with appropriate timeouts.
     * Separate from the standard client to allow an unlimited read timeout
     * needed for long streaming responses.
     */
    fun buildStreamingClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)   // 0 = no timeout for SSE
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}
