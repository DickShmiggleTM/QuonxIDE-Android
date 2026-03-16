package com.quonx.ide.engine.context

import com.quonx.ide.ui.chat.Message

/**
 * RollingContextBuffer
 *
 * Intelligent token-management for the Architex pipeline context window.
 *
 * Responsibilities:
 *  1. Cap the conversation history included in each prompt to [maxHistoryMessages].
 *  2. Summarise older conversation when the buffer would exceed [softTokenLimit].
 *  3. Keep a persistent directory tree map updated after every file change.
 *  4. Only surface full file contents for files targeted by the active plan.
 *
 * Token counting is approximate (characters / 4) since no native tokenizer
 * is bundled.  Replace [estimateTokens] with a proper BPE counter if needed.
 */
class RollingContextBuffer(
    private val maxHistoryMessages: Int = 20,
    private val softTokenLimit: Int = 8_000,
) {

    private var directoryTreeSnapshot: String = ""
    private val summaryCache = mutableListOf<String>()

    /** Update the cached directory tree (call after every file operation). */
    fun updateDirectoryTree(tree: String) {
        directoryTreeSnapshot = tree
    }

    /**
     * Build the context string to inject before the CoderAgent prompt.
     *
     * @param messages    Full chat history (oldest first)
     * @param fileContents Map of relative-path → file content for targeted files
     * @param summary     Optional additional project summary
     */
    fun buildContext(
        messages: List<Message>,
        fileContents: Map<String, String> = emptyMap(),
        summary: String = "",
    ): String {
        val sb = StringBuilder()

        // 1. Directory tree (always short)
        if (directoryTreeSnapshot.isNotBlank()) {
            sb.appendLine("## Project Structure")
            sb.appendLine(directoryTreeSnapshot)
            sb.appendLine()
        }

        // 2. Rolling summaries of old conversations
        if (summaryCache.isNotEmpty()) {
            sb.appendLine("## Prior Conversation Summary")
            summaryCache.takeLast(3).forEach { sb.appendLine(it) }
            sb.appendLine()
        }

        // 3. Recent messages (capped)
        val recent = messages.takeLast(maxHistoryMessages)
        if (recent.isNotEmpty()) {
            sb.appendLine("## Recent Conversation")
            recent.forEach { msg ->
                val role = if (msg.isUser) "User" else "Agent"
                sb.appendLine("[$role]: ${msg.text.take(500)}")
            }
            sb.appendLine()
        }

        // 4. Targeted file contents
        fileContents.entries.take(5).forEach { (path, content) ->
            val truncated = content.take(3000)
            sb.appendLine("## File: $path")
            sb.appendLine("```")
            sb.appendLine(truncated)
            if (content.length > 3000) sb.appendLine("… (truncated)")
            sb.appendLine("```")
            sb.appendLine()
        }

        // 5. Optional project summary
        if (summary.isNotBlank()) {
            sb.appendLine("## Project Summary")
            sb.appendLine(summary)
            sb.appendLine()
        }

        val result = sb.toString()

        // Warn if over soft limit (caller can decide to trim further)
        if (estimateTokens(result) > softTokenLimit) {
            return trimToTokenLimit(result, softTokenLimit)
        }

        return result
    }

    /**
     * Add a compacted summary of an older conversation window.
     * Call this when [messages] would exceed [maxHistoryMessages].
     */
    fun addSummary(summary: String) {
        summaryCache.add(summary)
        if (summaryCache.size > 5) summaryCache.removeAt(0)
    }

    fun clear() {
        summaryCache.clear()
        directoryTreeSnapshot = ""
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private fun estimateTokens(text: String): Int = text.length / 4

    private fun trimToTokenLimit(text: String, limit: Int): String {
        val charLimit = limit * 4
        return if (text.length <= charLimit) text
        else text.take(charLimit) + "\n… [context trimmed to fit token limit]"
    }
}
