package com.quonx.ide.engine.router

import com.google.gson.Gson
import com.quonx.ide.engine.local.LlamaEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.POST

data class ChatRequest(val model: String, val messages: List<Map<String, String>>)
data class ChatResponse(val choices: List<Choice>)
data class Choice(val message: Message)
data class Message(val content: String)

interface OpenRouterApi {
    @POST("api/v1/chat/completions")
    suspend fun generateCompletion(@Body request: ChatRequest): ChatResponse
}

/**
 * Cloud Model Provider
 * Implementation for Gemini/OpenRouter/Mistral using Retrofit.
 */
class CloudModelProviderImpl(private val apiKey: String) : CloudModelProvider {
    
    private val authInterceptor = Interceptor { chain ->
        val request = chain.request().newBuilder()
            .addHeader("Authorization", "Bearer $apiKey")
            .build()
        chain.proceed(request)
    }

    private val client = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl("https://openrouter.ai/")
        .client(client)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    private val api = retrofit.create(OpenRouterApi::class.java)

    override suspend fun generateResponse(prompt: String): String = withContext(Dispatchers.IO) {
        try {
            val request = ChatRequest(
                model = "google/gemini-pro", // Or mistral, cohere, etc. based on routing
                messages = listOf(mapOf("role" to "user", "content" to prompt))
            )
            val response = api.generateCompletion(request)
            response.choices.firstOrNull()?.message?.content ?: "Simulated Cloud Response for: $prompt"
        } catch (e: Exception) {
            "API Error: ${e.message}"
        }
    }
}

/**
 * Local Model Provider
 * Bridge to llama.cpp or Ollama.
 */
class LocalModelProviderImpl(
    private val baseUrl: String = "http://localhost:11434",
    private val defaultModel: String = "codellama",
    private val modelPath: String? = null // If provided, use native llama.cpp
) : LocalModelProvider {
    private val client = OkHttpClient()
    private val gson = Gson()
    private val llamaEngine = if (modelPath != null) LlamaEngine() else null

    init {
        modelPath?.let { llamaEngine?.initModel(it) }
    }

    override suspend fun generateResponse(prompt: String, model: String?): String = withContext(Dispatchers.IO) {
        if (llamaEngine != null) {
            return@withContext llamaEngine.generate(prompt)
        }
        
        // Ollama /api/generate endpoint
        val requestBody = mapOf(
            "model" to (model ?: defaultModel),
            "prompt" to prompt,
            "stream" to false
        )
        
        val request = Request.Builder()
            .url("$baseUrl/api/generate")
            .post(gson.toJson(requestBody).toRequestBody("application/json".toMediaType()))
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw Exception("Ollama Error: ${response.code}")
                
                val bodyString = response.body?.string() ?: throw Exception("Empty response from Ollama")
                val jsonResponse = gson.fromJson(bodyString, Map::class.java)
                jsonResponse["response"] as? String ?: "No response field in Ollama output"
            }
        } catch (e: Exception) {
            "Local Inference Error: ${e.message}. Ensure Ollama is running at $baseUrl"
        }
    }
}
