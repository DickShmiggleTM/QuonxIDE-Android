package com.quonx.ide.engine.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.ui.chat.QuonxSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

// ── DataStore singleton ────────────────────────────────────────────────────────

private val Context.settingsDataStore: DataStore<Preferences>
        by preferencesDataStore(name = "quonx_settings")

/**
 * SettingsRepository
 *
 * Persists [QuonxSettings] to DataStore<Preferences> so all API keys,
 * routing strategy, and model preferences survive app restarts.
 *
 * Usage:
 *   val repo = SettingsRepository(context)
 *   repo.settings.collect { settings -> ... }
 *   repo.saveSettings(updatedSettings)
 *
 * Key mapping is explicit (not reflective) to allow renaming fields safely.
 */
class SettingsRepository(private val context: Context) {

    // ── Preference keys ────────────────────────────────────────────────────────

    private object Keys {
        val OPENROUTER_KEY      = stringPreferencesKey("openrouter_key")
        val GEMINI_KEY          = stringPreferencesKey("gemini_key")
        val MISTRAL_KEY         = stringPreferencesKey("mistral_key")
        val COHERE_KEY          = stringPreferencesKey("cohere_key")
        val OLLAMA_URL          = stringPreferencesKey("ollama_url")
        val OLLAMA_MODEL        = stringPreferencesKey("ollama_model")
        val LLAMA_MODEL_PATH    = stringPreferencesKey("llama_model_path")
        val ROUTING_STRATEGY    = stringPreferencesKey("routing_strategy")
        val ROLLING_CONTEXT     = booleanPreferencesKey("rolling_context_enabled")
        val INCLUDE_TREE        = booleanPreferencesKey("include_tree_in_context")
        val ACTIVE_PROVIDER     = stringPreferencesKey("active_provider")
        val LOCAL_LLAMA_PORT    = stringPreferencesKey("local_llama_port")
        val OPENROUTER_MODEL    = stringPreferencesKey("openrouter_model")
        val GEMINI_MODEL        = stringPreferencesKey("gemini_model")
        val MISTRAL_MODEL       = stringPreferencesKey("mistral_model")
        val STREAM_ENABLED      = booleanPreferencesKey("stream_enabled")
    }

    // ── Observable flow ────────────────────────────────────────────────────────

    val settings: Flow<QuonxSettings> = context.settingsDataStore.data.map { prefs ->
        QuonxSettings(
            openRouterKey    = prefs[Keys.OPENROUTER_KEY]   ?: "",
            geminiKey        = prefs[Keys.GEMINI_KEY]       ?: "",
            mistralKey       = prefs[Keys.MISTRAL_KEY]      ?: "",
            cohereKey        = prefs[Keys.COHERE_KEY]       ?: "",
            ollamaUrl        = prefs[Keys.OLLAMA_URL]       ?: "http://localhost:11434",
            ollamaModel      = prefs[Keys.OLLAMA_MODEL]     ?: "codellama",
            llamaModelPath   = prefs[Keys.LLAMA_MODEL_PATH] ?: "",
            routingStrategy  = prefs[Keys.ROUTING_STRATEGY]
                ?.let { runCatching { RoutingStrategy.valueOf(it) }.getOrNull() }
                ?: RoutingStrategy.CLOUD_FIRST,
            rollingContextEnabled = prefs[Keys.ROLLING_CONTEXT] ?: true,
            includeTreeInContext  = prefs[Keys.INCLUDE_TREE]     ?: true,
            activeProvider   = prefs[Keys.ACTIVE_PROVIDER]
                ?.let { runCatching { ModelProviderType.valueOf(it) }.getOrNull() }
                ?: ModelProviderType.OPENROUTER,
            localLlamaPort   = prefs[Keys.LOCAL_LLAMA_PORT]?.toIntOrNull() ?: 8080,
            openRouterModel  = prefs[Keys.OPENROUTER_MODEL] ?: "",
            geminiModel      = prefs[Keys.GEMINI_MODEL]     ?: "",
            mistralModel     = prefs[Keys.MISTRAL_MODEL]    ?: "",
            streamEnabled    = prefs[Keys.STREAM_ENABLED]   ?: true,
        )
    }

    // ── Write operations ───────────────────────────────────────────────────────

    suspend fun saveSettings(s: QuonxSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.OPENROUTER_KEY]   = s.openRouterKey
            prefs[Keys.GEMINI_KEY]       = s.geminiKey
            prefs[Keys.MISTRAL_KEY]      = s.mistralKey
            prefs[Keys.COHERE_KEY]       = s.cohereKey
            prefs[Keys.OLLAMA_URL]       = s.ollamaUrl
            prefs[Keys.OLLAMA_MODEL]     = s.ollamaModel
            prefs[Keys.LLAMA_MODEL_PATH] = s.llamaModelPath
            prefs[Keys.ROUTING_STRATEGY] = s.routingStrategy.name
            prefs[Keys.ROLLING_CONTEXT]  = s.rollingContextEnabled
            prefs[Keys.INCLUDE_TREE]     = s.includeTreeInContext
            prefs[Keys.ACTIVE_PROVIDER]  = s.activeProvider.name
            prefs[Keys.LOCAL_LLAMA_PORT] = s.localLlamaPort.toString()
            prefs[Keys.OPENROUTER_MODEL] = s.openRouterModel
            prefs[Keys.GEMINI_MODEL]     = s.geminiModel
            prefs[Keys.MISTRAL_MODEL]    = s.mistralModel
            prefs[Keys.STREAM_ENABLED]   = s.streamEnabled
        }
    }

    /** Convenience: update a single API key without loading full settings. */
    suspend fun saveApiKey(provider: ModelProviderType, key: String) {
        context.settingsDataStore.edit { prefs ->
            when (provider) {
                ModelProviderType.OPENROUTER -> prefs[Keys.OPENROUTER_KEY] = key
                ModelProviderType.GEMINI     -> prefs[Keys.GEMINI_KEY]     = key
                ModelProviderType.MISTRAL    -> prefs[Keys.MISTRAL_KEY]    = key
                ModelProviderType.COHERE     -> prefs[Keys.COHERE_KEY]     = key
                else                         -> Unit
            }
        }
    }

    /** Convenience: update routing strategy only. */
    suspend fun saveRoutingStrategy(strategy: RoutingStrategy) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.ROUTING_STRATEGY] = strategy.name
        }
    }
}
