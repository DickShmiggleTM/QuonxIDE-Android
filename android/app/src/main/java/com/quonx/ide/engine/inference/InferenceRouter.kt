package com.quonx.ide.engine.inference

import com.quonx.ide.engine.router.CloudModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * InferenceRouter – Module 1: The Bridge
 *
 * Hot-swappable inference backend with automatic fallback chain:
 *
 *   Termux UDS  →  Local REST (llama.cpp/Ollama)  →  Cloud (Gemini/OpenRouter/…)
 *
 * Priority is determined by [InferenceMode], which the user or the Agent
 * can change mid-task via [setMode].
 *
 * Detection is lazy and cached with a TTL so the app doesn't hammer the
 * socket on every request.
 */
class InferenceRouter(
    private val socketBridge: TermuxSocketBridge,
    private val restBridge:   LocalRestBridge,
    private val cloudProvider: CloudModelProvider,
) {
    enum class InferenceMode {
        /** Try UDS → REST → Cloud in order */
        AUTO,
        /** Force UDS only – error if unavailable */
        LOCAL_SOCKET_ONLY,
        /** Force REST only (llama.cpp/Ollama) */
        LOCAL_REST_ONLY,
        /** Skip local entirely */
        CLOUD_ONLY,
    }

    @Volatile var mode: InferenceMode = InferenceMode.AUTO

    /** Cached availability – refreshed every [CACHE_TTL_MS] */
    private var socketAvailableCache: Boolean = false
    private var restAvailableCache: Boolean   = false
    private var lastProbeTime: Long           = 0L
    private val CACHE_TTL_MS                  = 15_000L

    // ── Public API ─────────────────────────────────────────────────────────────

    /** Generate a response, routing to the best available backend. */
    suspend fun generate(prompt: String, model: String? = null): String =
        withContext(Dispatchers.IO) {
            refreshAvailabilityCache()
            when (mode) {
                InferenceMode.AUTO              -> autoGenerate(prompt, model)
                InferenceMode.LOCAL_SOCKET_ONLY -> socketGenerate(prompt)
                InferenceMode.LOCAL_REST_ONLY   -> restGenerate(prompt, model)
                InferenceMode.CLOUD_ONLY        -> cloudProvider.generateResponse(prompt, model)
            }
        }

    /** Stream tokens to [onChunk], routing to the best available backend. */
    suspend fun stream(
        prompt: String,
        model: String? = null,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        refreshAvailabilityCache()
        when (mode) {
            InferenceMode.AUTO -> {
                when {
                    socketAvailableCache -> socketBridge.streamComplete(prompt, onChunk = onChunk)
                    restAvailableCache   -> restBridge.streamComplete(prompt, model ?: "default", onChunk = onChunk)
                    else                 -> cloudProvider.streamResponse(prompt, model, onChunk)
                }
            }
            InferenceMode.LOCAL_SOCKET_ONLY ->
                socketBridge.streamComplete(prompt, onChunk = onChunk)
            InferenceMode.LOCAL_REST_ONLY   ->
                restBridge.streamComplete(prompt, model ?: "default", onChunk = onChunk)
            InferenceMode.CLOUD_ONLY        ->
                cloudProvider.streamResponse(prompt, model, onChunk)
        }
    }

    /** Returns a human-readable label for the currently active backend. */
    fun activeBackendLabel(): String {
        refreshAvailabilityCache()
        return when {
            mode == InferenceMode.CLOUD_ONLY    -> "Cloud"
            mode == InferenceMode.LOCAL_REST_ONLY && restAvailableCache -> "Local REST"
            mode == InferenceMode.LOCAL_SOCKET_ONLY && socketAvailableCache -> "UDS Socket"
            socketAvailableCache -> "Termux UDS"
            restAvailableCache   -> "Local REST"
            else                 -> "Cloud"
        }
    }

    fun isLocalAvailable(): Boolean {
        refreshAvailabilityCache()
        return socketAvailableCache || restAvailableCache
    }

    // ── Internals ──────────────────────────────────────────────────────────────

    private fun refreshAvailabilityCache() {
        val now = System.currentTimeMillis()
        if (now - lastProbeTime < CACHE_TTL_MS) return
        socketAvailableCache = socketBridge.isAvailable()
        restAvailableCache   = restBridge.isAvailable()
        lastProbeTime        = now
    }

    private suspend fun autoGenerate(prompt: String, model: String?): String {
        if (socketAvailableCache) {
            return try { socketBridge.complete(prompt) }
            catch (e: InferenceUnavailableException) {
                socketAvailableCache = false
                fallbackGenerate(prompt, model)
            }
        }
        return fallbackGenerate(prompt, model)
    }

    private suspend fun fallbackGenerate(prompt: String, model: String?): String {
        if (restAvailableCache) {
            return try { restBridge.complete(prompt, model ?: "default") }
            catch (e: InferenceUnavailableException) {
                restAvailableCache = false
                cloudProvider.generateResponse(prompt, model)
            }
        }
        return cloudProvider.generateResponse(prompt, model)
    }

    private suspend fun socketGenerate(prompt: String): String {
        if (!socketAvailableCache) throw InferenceUnavailableException(
            "Termux UDS unavailable. Ensure llama-server is running at ${socketBridge}")
        return socketBridge.complete(prompt)
    }

    private suspend fun restGenerate(prompt: String, model: String?): String {
        if (!restAvailableCache) throw InferenceUnavailableException(
            "Local REST server unavailable. Ensure llama-server or Ollama is running.")
        return restBridge.complete(prompt, model ?: "default")
    }
}
