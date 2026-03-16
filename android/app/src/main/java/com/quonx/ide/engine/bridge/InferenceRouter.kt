package com.quonx.ide.engine.bridge

import android.content.Context
import com.quonx.ide.engine.local.LlamaEngine
import com.quonx.ide.engine.router.CloudModelProvider
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.shell.TermuxEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * InferenceRouter  –  Module 1: The Bridge
 *
 * A hot-swappable model router that orchestrates inference across all available
 * backends without the caller needing to know which one is active.
 *
 * Detection priority (evaluated once, then cached):
 *   1. llama.cpp JNI   – fastest; no network; requires native .so + GGUF model
 *   2. Termux REST     – llama.cpp server running inside Termux on localhost
 *   3. Cloud provider  – OpenRouter / Gemini / Mistral / Cohere (hot-swappable)
 *
 * At any point the user (or the Planner agent) can call [switchProvider] to
 * override the auto-detected backend for a specific task, then revert.
 *
 * Usage:
 * ```
 * val router = InferenceRouter.create(context, cloudProvider, llamaEngine)
 * router.initialize()   // runs async probe; updates [activeBackend]
 * val text = router.generate("Write a Kotlin data class for a User")
 * ```
 */
class InferenceRouter(
    private val context: Context,
    private val cloudProvider: CloudModelProvider,
    private val llamaEngine: LlamaEngine,
    private val termuxBridge: TermuxSocketBridge,
    private val termuxEngine: TermuxEngine,
    var strategy: RoutingStrategy = RoutingStrategy.CLOUD_FIRST,
    private var localPort: Int = 8080,
) {

    // ── Observed backend state ─────────────────────────────────────────────────

    private val _activeBackend = MutableStateFlow<InferenceBackend>(InferenceBackend.UNINITIALIZED)
    val activeBackend: StateFlow<InferenceBackend> = _activeBackend.asStateFlow()

    private val _bridgeMode = MutableStateFlow<BridgeMode>(BridgeMode.UNAVAILABLE)
    val bridgeMode: StateFlow<BridgeMode> = _bridgeMode.asStateFlow()

    // ── Initialisation ────────────────────────────────────────────────────────

    /**
     * Probe all local backends and update [activeBackend] accordingly.
     * Should be called once from a coroutine scope (e.g. ViewModel init).
     */
    suspend fun initialize() = withContext(Dispatchers.IO) {
        val detected = detectBestBackend()
        _activeBackend.value = detected
    }

    private suspend fun detectBestBackend(): InferenceBackend {
        // 1. JNI llama.cpp
        if (llamaEngine.isLoaded()) {
            return InferenceBackend.LLAMA_JNI
        }

        // 2. Termux localhost REST
        val mode = termuxBridge.detectMode(localPort)
        _bridgeMode.value = mode
        if (mode.isAvailable) {
            return InferenceBackend.TERMUX_REST
        }

        // 3. Cloud (availability depends on API key, not probed here)
        return InferenceBackend.CLOUD
    }

    // ── Core inference API ─────────────────────────────────────────────────────

    /**
     * Route [prompt] to the best available backend.
     * Respects [strategy] and [complexity] overrides.
     */
    suspend fun generate(
        prompt: String,
        complexity: TaskComplexity = TaskComplexity.SIMPLE,
        model: String? = null,
    ): String = withContext(Dispatchers.IO) {
        when (complexity) {
            TaskComplexity.SHELL_COMMAND -> termuxEngine.execute(prompt)
            TaskComplexity.LOCAL_ONLY    -> generateLocal(prompt, model)
            else                         -> routeByStrategy(prompt, model)
        }
    }

    /**
     * Stream [prompt] tokens; invokes [onChunk] per received fragment.
     */
    suspend fun stream(
        prompt: String,
        complexity: TaskComplexity = TaskComplexity.SIMPLE,
        model: String? = null,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        when (complexity) {
            TaskComplexity.SHELL_COMMAND -> onChunk(termuxEngine.execute(prompt))
            TaskComplexity.LOCAL_ONLY    -> streamLocal(prompt, model, onChunk)
            else                         -> streamByStrategy(prompt, model, onChunk)
        }
    }

    // ── Dynamic provider switching ─────────────────────────────────────────────

    /**
     * Temporarily override the active backend for the current task.
     * Pass null to revert to auto-detected backend.
     */
    fun switchProvider(backend: InferenceBackend?) {
        _activeBackend.value = backend ?: InferenceBackend.CLOUD
    }

    /**
     * Update the local llama.cpp server port and re-probe.
     */
    suspend fun updateLocalPort(port: Int) {
        localPort = port
        initialize()
    }

    // ── Backend info ──────────────────────────────────────────────────────────

    val isLocalAvailable: Boolean
        get() = activeBackend.value != InferenceBackend.CLOUD
                && activeBackend.value != InferenceBackend.UNINITIALIZED

    val backendLabel: String
        get() = when (activeBackend.value) {
            InferenceBackend.LLAMA_JNI     -> "llama.cpp (JNI)"
            InferenceBackend.TERMUX_REST   -> "Termux REST :$localPort"
            InferenceBackend.CLOUD         -> "Cloud"
            InferenceBackend.UNINITIALIZED -> "Initializing…"
        }

    // ── Private routing ───────────────────────────────────────────────────────

    private suspend fun routeByStrategy(prompt: String, model: String?): String =
        when (strategy) {
            RoutingStrategy.CLOUD_FIRST  -> cloudFirst(prompt, model)
            RoutingStrategy.LOCAL_FIRST  -> localFirst(prompt, model)
            RoutingStrategy.CLOUD_ONLY   -> cloudProvider.generateResponse(prompt, model)
            RoutingStrategy.LOCAL_ONLY   -> generateLocal(prompt, model)
        }

    private suspend fun streamByStrategy(
        prompt: String,
        model: String?,
        onChunk: (String) -> Unit,
    ) = when (strategy) {
        RoutingStrategy.CLOUD_FIRST, RoutingStrategy.CLOUD_ONLY ->
            cloudProvider.streamResponse(prompt, model, onChunk)
        RoutingStrategy.LOCAL_FIRST, RoutingStrategy.LOCAL_ONLY ->
            streamLocal(prompt, model, onChunk)
    }

    private suspend fun cloudFirst(prompt: String, model: String?): String {
        val result = runCatching { cloudProvider.generateResponse(prompt, model) }.getOrNull()
        if (result == null || result.startsWith("[") && result.contains("No API key")) {
            return if (isLocalAvailable) generateLocal(prompt, model)
            else result ?: "[Cloud error] No response"
        }
        return result
    }

    private suspend fun localFirst(prompt: String, model: String?): String {
        return if (isLocalAvailable) {
            generateLocal(prompt, model)
        } else {
            cloudProvider.generateResponse(prompt, model)
        }
    }

    private suspend fun generateLocal(prompt: String, model: String?): String =
        when (activeBackend.value) {
            InferenceBackend.LLAMA_JNI   -> llamaEngine.generate(prompt)
            InferenceBackend.TERMUX_REST -> termuxBridge.generate(
                prompt, localPort, model ?: ""
            )
            else -> cloudProvider.generateResponse(prompt, model)
        }

    private suspend fun streamLocal(
        prompt: String,
        model: String?,
        onChunk: (String) -> Unit,
    ) = when (activeBackend.value) {
        InferenceBackend.LLAMA_JNI   -> onChunk(llamaEngine.generate(prompt))
        InferenceBackend.TERMUX_REST -> termuxBridge.streamGenerate(
            prompt, localPort, model ?: "", onChunk = onChunk
        )
        else -> cloudProvider.streamResponse(prompt, model, onChunk)
    }
}

// ── Inference backend enum ─────────────────────────────────────────────────────

enum class InferenceBackend {
    /** llama.cpp loaded via JNI (fastest, fully offline) */
    LLAMA_JNI,
    /** llama.cpp HTTP server running inside Termux at localhost:port */
    TERMUX_REST,
    /** Remote cloud provider (OpenRouter / Gemini / Mistral / Cohere) */
    CLOUD,
    /** Not yet probed */
    UNINITIALIZED,
}
