package com.quonx.ide.ui.chat

import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.RoutingStrategy

/**
 * Snapshot of all user-configurable settings, held in ViewModel state
 * and persisted to DataStore via [SettingsRepository].
 */
data class QuonxSettings(
    // ── API keys ──────────────────────────────────────────────────────────────
    val openRouterKey: String = "",
    val geminiKey: String = "",
    val mistralKey: String = "",
    val cohereKey: String = "",

    // ── Local inference ───────────────────────────────────────────────────────
    val ollamaUrl: String = "http://localhost:11434",
    val ollamaModel: String = "codellama",
    val llamaModelPath: String = "",
    val localLlamaPort: Int = 8080,

    // ── Model overrides (per-provider) ────────────────────────────────────────
    val openRouterModel: String = "",
    val geminiModel: String = "",
    val mistralModel: String = "",

    // ── Routing ───────────────────────────────────────────────────────────────
    val routingStrategy: RoutingStrategy = RoutingStrategy.CLOUD_FIRST,
    val activeProvider: ModelProviderType = ModelProviderType.OPENROUTER,

    // ── Context management ────────────────────────────────────────────────────
    val rollingContextEnabled: Boolean = true,
    val includeTreeInContext: Boolean = true,

    // ── Streaming ─────────────────────────────────────────────────────────────
    val streamEnabled: Boolean = true,
)
