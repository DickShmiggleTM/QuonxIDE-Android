package com.quonx.ide.ui.chat

import com.quonx.ide.engine.router.RoutingStrategy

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
