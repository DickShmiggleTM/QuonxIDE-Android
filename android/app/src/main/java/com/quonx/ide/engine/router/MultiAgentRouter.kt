package com.quonx.ide.engine.router

import com.quonx.ide.engine.shell.TermuxEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * MultiAgentRouter
 *
 * Central dispatcher that selects the right model backend and routing
 * strategy for each task based on [TaskComplexity] and availability.
 *
 * Strategy priority:
 *   CLOUD_FIRST  → try cloud, fall back to local on failure
 *   LOCAL_FIRST  → try local, fall back to cloud on failure
 *   CLOUD_ONLY   → always use cloud, return error if down
 *   LOCAL_ONLY   → always use local, return error if unavailable
 */
class MultiAgentRouter(
    private val cloudProvider: CloudModelProvider,
    private val localProvider: LocalModelProvider,
    private val termuxEngine: TermuxEngine,
    override var strategy: RoutingStrategy = RoutingStrategy.CLOUD_FIRST,
) : ModelRouter {

    /**
     * Route a task to the appropriate provider.
     * Returns the raw response string.
     */
    suspend fun routeTask(prompt: String, complexity: TaskComplexity): String =
        withContext(Dispatchers.IO) {
            when (complexity) {
                TaskComplexity.SHELL_COMMAND -> termuxEngine.execute(prompt)
                TaskComplexity.LOCAL_ONLY   -> localProvider.generateResponse(prompt)
                else -> when (strategy) {
                    RoutingStrategy.CLOUD_FIRST -> cloudFirst(prompt)
                    RoutingStrategy.LOCAL_FIRST -> localFirst(prompt)
                    RoutingStrategy.CLOUD_ONLY  -> cloudProvider.generateResponse(prompt)
                    RoutingStrategy.LOCAL_ONLY  -> localProvider.generateResponse(prompt)
                }
            }
        }

    /**
     * Stream-enabled task routing.
     * [onChunk] is invoked on every streamed token/chunk from the model.
     */
    suspend fun streamTask(
        prompt: String,
        complexity: TaskComplexity,
        onChunk: (String) -> Unit,
    ) = withContext(Dispatchers.IO) {
        when (complexity) {
            TaskComplexity.SHELL_COMMAND -> onChunk(termuxEngine.execute(prompt))
            TaskComplexity.LOCAL_ONLY   -> localProvider.streamResponse(prompt, onChunk = onChunk)
            else -> when (strategy) {
                RoutingStrategy.CLOUD_FIRST, RoutingStrategy.CLOUD_ONLY ->
                    cloudProvider.streamResponse(prompt, onChunk = onChunk)
                RoutingStrategy.LOCAL_FIRST, RoutingStrategy.LOCAL_ONLY ->
                    localProvider.streamResponse(prompt, onChunk = onChunk)
            }
        }
    }

    private suspend fun cloudFirst(prompt: String): String {
        val result = cloudProvider.generateResponse(prompt)
        if (result.startsWith("[") && result.contains("No API key")) {
            // Cloud not configured – transparently fall back
            return if (localProvider.isAvailable()) {
                localProvider.generateResponse(prompt)
            } else {
                result
            }
        }
        return result
    }

    private suspend fun localFirst(prompt: String): String {
        return if (localProvider.isAvailable()) {
            localProvider.generateResponse(prompt)
        } else {
            cloudProvider.generateResponse(prompt)
        }
    }
}
