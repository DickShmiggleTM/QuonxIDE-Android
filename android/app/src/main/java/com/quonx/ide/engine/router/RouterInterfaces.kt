package com.quonx.ide.engine.router

/** Complexity tier used to route tasks to the appropriate agent/model. */
enum class TaskComplexity {
    /** Simple read-only reasoning, lookups, quick summaries. */
    SIMPLE,
    /** Multi-step planning requiring broader context. */
    ARCHITECTURAL,
    /** Direct shell/Termux command execution. */
    SHELL_COMMAND,
    /** Privacy-sensitive work that must stay on-device. */
    LOCAL_ONLY,
}

/** Provider for remote cloud models (Gemini, OpenRouter, Mistral, Cohere). */
interface CloudModelProvider {
    suspend fun generateResponse(prompt: String, model: String? = null): String
    suspend fun streamResponse(prompt: String, model: String? = null, onChunk: (String) -> Unit)
}

/** Provider for on-device / locally-hosted models (Ollama, llama.cpp). */
interface LocalModelProvider {
    suspend fun generateResponse(prompt: String, model: String? = null): String
    suspend fun streamResponse(prompt: String, model: String? = null, onChunk: (String) -> Unit)
    fun isAvailable(): Boolean
}

/** Active routing strategy to use for a given session. */
enum class RoutingStrategy {
    CLOUD_FIRST,
    LOCAL_FIRST,
    CLOUD_ONLY,
    LOCAL_ONLY,
}

/** Per-provider configuration stored in settings. */
data class ProviderConfig(
    val provider: ModelProviderType,
    val apiKey: String = "",
    val baseUrl: String = "",
    val defaultModel: String = "",
    val enabled: Boolean = true,
)

enum class ModelProviderType {
    OPENROUTER,
    GEMINI,
    MISTRAL,
    COHERE,
    OLLAMA,
    LLAMA_CPP,
}

/**
 * Common interface for both [MultiAgentRouter] and [InferenceRouter].
 * Agents depend on this interface rather than concrete routers.
 */
interface ModelRouter {
    var strategy: RoutingStrategy
    suspend fun routeTask(prompt: String, complexity: TaskComplexity): String
    suspend fun streamTask(prompt: String, complexity: TaskComplexity, onChunk: (String) -> Unit)
}
