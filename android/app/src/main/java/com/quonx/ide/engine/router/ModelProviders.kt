package com.quonx.ide.engine.router

import com.google.gson.Gson
import com.quonx.ide.engine.local.LlamaEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

// ── Retrofit DTOs ─────────────────────────────────────────────────────────────

data class ChatRequestDto(
    val model: String,
    val messages: List<Map<String, String>>,
    val stream: Boolean = false,
    val max_tokens: Int = 4096,
)

data class ChatResponseDto(val choices: List<ChoiceDto>)
data class ChoiceDto(val message: MessageDto)
data class MessageDto(val content: String)

interface OpenRouterApi {
    @POST("api/v1/chat/completions")
    suspend fun complete(
        @Header("Authorization") auth: String,
        @Header("HTTP-Referer") referer: String = "https://quonx.ide",
        @Header("X-Title") title: String = "Quonx IDE",
        @Body request: ChatRequestDto
    ): ChatResponseDto
}

interface GeminiApi {
    @POST("v1beta/models/{model}:generateContent")
    suspend fun complete(
        @retrofit2.http.Path("model") model: String,
        @retrofit2.http.Query("key") apiKey: String,
        @Body body: Map<String, Any>
    ): Map<String, Any>
}

interface MistralApi {
    @POST("v1/chat/completions")
    suspend fun complete(
        @Header("Authorization") auth: String,
        @Body request: ChatRequestDto
    ): ChatResponseDto
}

interface CohereApi {
    @POST("v1/chat")
    suspend fun chat(
        @Header("Authorization") auth: String,
        @Body body: Map<String, Any>
    ): Map<String, Any>
}

private fun buildClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()

// ── Cloud Provider ─────────────────────────────────────────────────────────────

/**
 * Universal cloud model provider.
 * Routes to the correct backend based on [activeProvider].
 */
class CloudModelProviderImpl(
    private var configs: Map<ModelProviderType, ProviderConfig> = emptyMap(),
    private var activeProvider: ModelProviderType = ModelProviderType.OPENROUTER,
) : CloudModelProvider {

    private val client = buildClient()
    private val gson   = Gson()

    fun updateConfig(type: ModelProviderType, config: ProviderConfig) {
        configs = configs + (type to config)
    }

    fun setActiveProvider(type: ModelProviderType) {
        activeProvider = type
    }

    private fun cfg(type: ModelProviderType = activeProvider): ProviderConfig =
        configs[type] ?: ProviderConfig(type)

    override suspend fun generateResponse(prompt: String, model: String?): String =
        withContext(Dispatchers.IO) {
            when (activeProvider) {
                ModelProviderType.OPENROUTER -> openRouterComplete(prompt, model)
                ModelProviderType.GEMINI     -> geminiComplete(prompt, model)
                ModelProviderType.MISTRAL    -> mistralComplete(prompt, model)
                ModelProviderType.COHERE     -> cohereComplete(prompt, model)
                else                         -> openRouterComplete(prompt, model)
            }
        }

    override suspend fun streamResponse(
        prompt: String,
        model: String?,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val full = generateResponse(prompt, model)
        full.chunked(64).forEach { onChunk(it) }
    }

    private suspend fun openRouterComplete(prompt: String, model: String?): String {
        val c = cfg(ModelProviderType.OPENROUTER)
        if (c.apiKey.isBlank()) return errorNoKey("OpenRouter")

        val retrofit = Retrofit.Builder()
            .baseUrl("https://openrouter.ai/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        val api = retrofit.create(OpenRouterApi::class.java)

        return try {
            val resp = api.complete(
                auth    = "Bearer ${c.apiKey}",
                request = ChatRequestDto(
                    model    = model ?: c.defaultModel.ifBlank { "google/gemini-pro" },
                    messages = listOf(mapOf("role" to "user", "content" to prompt)),
                )
            )
            resp.choices.firstOrNull()?.message?.content ?: "Empty response from OpenRouter"
        } catch (e: Exception) {
            "OpenRouter error: ${e.message}"
        }
    }

    private suspend fun geminiComplete(prompt: String, model: String?): String {
        val c = cfg(ModelProviderType.GEMINI)
        if (c.apiKey.isBlank()) return errorNoKey("Gemini")

        val retrofit = Retrofit.Builder()
            .baseUrl("https://generativelanguage.googleapis.com/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        val api = retrofit.create(GeminiApi::class.java)
        val selectedModel = model ?: c.defaultModel.ifBlank { "gemini-pro" }

        return try {
            @Suppress("UNCHECKED_CAST")
            val resp = api.complete(
                model  = selectedModel,
                apiKey = c.apiKey,
                body   = mapOf(
                    "contents" to listOf(
                        mapOf("parts" to listOf(mapOf("text" to prompt)))
                    )
                )
            )
            val candidates = resp["candidates"] as? List<*> ?: return "No candidates from Gemini"
            val first      = candidates.firstOrNull() as? Map<*, *> ?: return "Malformed Gemini response"
            val content    = first["content"] as? Map<*, *> ?: return "Malformed Gemini content"
            val parts      = content["parts"] as? List<*> ?: return "No parts in Gemini response"
            (parts.firstOrNull() as? Map<*, *>)?.get("text") as? String ?: "Empty Gemini response"
        } catch (e: Exception) {
            "Gemini error: ${e.message}"
        }
    }

    private suspend fun mistralComplete(prompt: String, model: String?): String {
        val c = cfg(ModelProviderType.MISTRAL)
        if (c.apiKey.isBlank()) return errorNoKey("Mistral")

        val retrofit = Retrofit.Builder()
            .baseUrl("https://api.mistral.ai/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        val api = retrofit.create(MistralApi::class.java)

        return try {
            val resp = api.complete(
                auth    = "Bearer ${c.apiKey}",
                request = ChatRequestDto(
                    model    = model ?: c.defaultModel.ifBlank { "mistral-medium" },
                    messages = listOf(mapOf("role" to "user", "content" to prompt)),
                )
            )
            resp.choices.firstOrNull()?.message?.content ?: "Empty response from Mistral"
        } catch (e: Exception) {
            "Mistral error: ${e.message}"
        }
    }

    private suspend fun cohereComplete(prompt: String, model: String?): String {
        val c = cfg(ModelProviderType.COHERE)
        if (c.apiKey.isBlank()) return errorNoKey("Cohere")

        val retrofit = Retrofit.Builder()
            .baseUrl("https://api.cohere.ai/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        val api = retrofit.create(CohereApi::class.java)

        return try {
            @Suppress("UNCHECKED_CAST")
            val resp = api.chat(
                auth = "Bearer ${c.apiKey}",
                body = mapOf(
                    "model"   to (model ?: c.defaultModel.ifBlank { "command-r-plus" }),
                    "message" to prompt,
                )
            )
            resp["text"] as? String ?: "Empty response from Cohere"
        } catch (e: Exception) {
            "Cohere error: ${e.message}"
        }
    }

    private fun errorNoKey(provider: String) =
        "[$provider] No API key configured. Please add it in Settings."
}

// ── Local Provider ─────────────────────────────────────────────────────────────

/**
 * Local model provider: routes to llama.cpp (JNI) or Ollama (HTTP).
 */
class LocalModelProviderImpl(
    private val baseUrl: String = "http://localhost:11434",
    private val defaultModel: String = "codellama",
    modelPath: String? = null,
) : LocalModelProvider {

    private val client      = buildClient()
    private val gson        = Gson()
    private val llamaEngine = if (modelPath != null) LlamaEngine().also { it.initModel(modelPath) } else null

    override fun isAvailable(): Boolean {
        if (llamaEngine != null) return true
        return try {
            val req = Request.Builder().url("$baseUrl/api/tags").get().build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (e: Exception) {
            false
        }
    }

    override suspend fun generateResponse(prompt: String, model: String?): String =
        withContext(Dispatchers.IO) {
            llamaEngine?.generate(prompt) ?: ollamaGenerate(prompt, model)
        }

    override suspend fun streamResponse(
        prompt: String,
        model: String?,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val full = generateResponse(prompt, model)
        full.chunked(64).forEach { onChunk(it) }
    }

    private fun ollamaGenerate(prompt: String, model: String?): String {
        val body = mapOf(
            "model"  to (model ?: defaultModel),
            "prompt" to prompt,
            "stream" to false,
        )
        val req = Request.Builder()
            .url("$baseUrl/api/generate")
            .post(gson.toJson(body).toRequestBody("application/json".toMediaType()))
            .build()
        return try {
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return "Ollama HTTP ${resp.code}"
                val text = resp.body?.string() ?: return "Empty Ollama response"
                @Suppress("UNCHECKED_CAST")
                (gson.fromJson(text, Map::class.java)["response"] as? String)
                    ?: "No 'response' field in Ollama output"
            }
        } catch (e: Exception) {
            "Ollama unavailable: ${e.message}"
        }
    }
}
