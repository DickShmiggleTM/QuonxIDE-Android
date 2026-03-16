package com.quonx.ide.ui.chat

import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.RoutingStrategy
import kotlinx.coroutines.flow.StateFlow

/**
 * Interface implemented by both QuonxViewModel and QuonxUltraViewModel so that
 * SettingsScreen can accept either without a hard class dependency.
 */
interface SettingsHost {
    val settings: StateFlow<QuonxSettings>
    fun saveApiKey(provider: ModelProviderType, key: String)
    fun updateRoutingStrategy(strategy: RoutingStrategy)
    fun updateOllamaUrl(url: String)
    fun updateOllamaModel(model: String)
    fun updateLlamaModelPath(path: String)
    fun updateRollingContext(enabled: Boolean)
    fun updateIncludeTree(enabled: Boolean)
}

/**
 * Snapshot of all user-configurable settings, held in ViewModel state.
 * Persisted via DataStore or Room (SessionEntity.providerConfigJson).
 */
data class QuonxSettings(
    val openRouterKey: String = "",
    val geminiKey: String = "",
    val mistralKey: String = "",
    val cohereKey: String = "",
    val ollamaUrl: String = "http://localhost:11434",
    val ollamaModel: String = "codellama",
    val llamaModelPath: String = "",
    val routingStrategy: RoutingStrategy = RoutingStrategy.CLOUD_FIRST,
    val rollingContextEnabled: Boolean = true,
    val includeTreeInContext: Boolean = true,
)
