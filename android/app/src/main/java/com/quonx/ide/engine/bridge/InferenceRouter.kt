package com.quonx.ide.engine.bridge

import com.quonx.ide.engine.router.CloudModelProvider
import com.quonx.ide.engine.router.LocalModelProvider
import com.quonx.ide.engine.router.ModelRouter
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.shell.TermuxEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * InferenceRouter – hot-swappable model backend dispatcher.
 *
 * Replaces [MultiAgentRouter] as the primary [ModelRouter] implementation.
 * Priority probe order for LOCAL strategies:
 *   1. [TermuxSocketBridge] (llama.cpp HTTP server in Termux) – highest perf
 *   2. [LocalModelProvider]  (Ollama HTTP or JNI llama.cpp)
 *   3. [CloudModelProvider]  (OpenRouter / Gemini / Mistral / Cohere)
 *
 * For CLOUD strategies:
 *   1. [CloudModelProvider]
 *   2. Falls back to local if cloud key is missing / request fails
 *
 * Shell commands are always routed to [TermuxEngine] (intent-based).
 *
 * Usage: set [strategy] at runtime to change routing without restart.
 */
class InferenceRouter(
    private val cloudProvider: CloudModelProvider,
    private val localProvider: LocalModelProvider,
    private val socketBridge: TermuxSocketBridge,
    private val termuxEngine: TermuxEngine,
    override var strategy: RoutingStrategy = RoutingStrategy.CLOUD_FIRST,
) : ModelRouter {

    // ── ModelRouter implementation ────────────────────────────────────────────

    override suspend fun routeTask(
        prompt: String,
        complexity: TaskComplexity,
    ): String = withContext(Dispatchers.IO) {
        when (complexity) {
            TaskComplexity.SHELL_COMMAND -> termuxEngine.execute(prompt)
            TaskComplexity.LOCAL_ONLY    -> bestLocal(prompt)
            else -> when (strategy) {
                RoutingStrategy.CLOUD_FIRST  -> cloudFirst(prompt)
                RoutingStrategy.LOCAL_FIRST  -> localFirst(prompt)
                RoutingStrategy.CLOUD_ONLY   -> cloudProvider.generateResponse(prompt)
                RoutingStrategy.LOCAL_ONLY   -> bestLocal(prompt)
            }
        }
    }

    override suspend fun streamTask(
        prompt: String,
        complexity: TaskComplexity,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        when (complexity) {
            TaskComplexity.SHELL_COMMAND -> onChunk(termuxEngine.execute(prompt))
            TaskComplexity.LOCAL_ONLY    -> bestLocalStream(prompt, onChunk)
            else -> when (strategy) {
                RoutingStrategy.CLOUD_FIRST, RoutingStrategy.CLOUD_ONLY ->
                    cloudStreamWithFallback(prompt, onChunk)
                RoutingStrategy.LOCAL_FIRST, RoutingStrategy.LOCAL_ONLY ->
                    localFirstStream(prompt, onChunk)
            }
        }
    }

    // ── Active provider description (for UI badge) ────────────────────────────

    /** Human-readable label for the currently active inference backend. */
    suspend fun activeBackendLabel(): String {
        return when {
            strategy == RoutingStrategy.CLOUD_ONLY   -> "Cloud"
            strategy == RoutingStrategy.LOCAL_ONLY   -> localLabel()
            strategy == RoutingStrategy.LOCAL_FIRST  -> "Local → Cloud"
            socketBridge.isAlive()                   -> "llama.cpp (Termux)"
            localProvider.isAvailable()              -> "Local (Ollama)"
            else                                     -> "Cloud"
        }
    }

    // ── Private routing helpers ───────────────────────────────────────────────

    private suspend fun cloudFirst(prompt: String): String {
        val result = cloudProvider.generateResponse(prompt)
        // Check for "no key" sentinel emitted by CloudModelProviderImpl
        return if (result.startsWith("[") && result.contains("No API key")) {
            bestLocal(prompt)
        } else {
            result
        }
    }

    private suspend fun localFirst(prompt: String): String =
        try { bestLocal(prompt) } catch (e: Exception) { cloudProvider.generateResponse(prompt) }

    /** Best available local inference, in priority order. */
    private suspend fun bestLocal(prompt: String): String =
        when {
            socketBridge.isAlive()       -> socketBridge.generate(prompt)
            localProvider.isAvailable()  -> localProvider.generateResponse(prompt)
            else                         -> cloudProvider.generateResponse(prompt) // last resort
        }

    private suspend fun cloudStreamWithFallback(prompt: String, onChunk: (String) -> Unit) {
        try {
            cloudProvider.streamResponse(prompt, onChunk = onChunk)
        } catch (e: Exception) {
            bestLocalStream(prompt, onChunk)
        }
    }

    private suspend fun localFirstStream(prompt: String, onChunk: (String) -> Unit) {
        when {
            socketBridge.isAlive()       -> socketBridge.stream(prompt, onChunk)
            localProvider.isAvailable()  -> localProvider.streamResponse(prompt, onChunk = onChunk)
            else                         -> cloudProvider.streamResponse(prompt, onChunk = onChunk)
        }
    }

    private suspend fun bestLocalStream(prompt: String, onChunk: (String) -> Unit) =
        localFirstStream(prompt, onChunk)

    private suspend fun localLabel(): String = when {
        socketBridge.isAlive()      -> "llama.cpp (Termux)"
        localProvider.isAvailable() -> "Local (Ollama)"
        else                        -> "Cloud (fallback)"
    }
}
