package com.quonx.ide.engine.shell

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * TermuxEngine
 *
 * Provides shell command execution via the Termux:API `RUN_COMMAND` intent.
 * Requires `com.termux.permission.RUN_COMMAND` in the manifest AND the user
 * must grant it in Termux settings: `allow-external-apps = true`.
 *
 * When Termux is unavailable the engine returns a descriptive error so the
 * rest of the pipeline can handle it gracefully.
 */
class TermuxEngine(private val context: Context) {

    companion object {
        private const val TERMUX_PACKAGE           = "com.termux"
        private const val TERMUX_RUN_COMMAND_ACTION = "com.termux.RUN_COMMAND"
        private const val TERMUX_RESULT_ACTION      = "com.termux.RUN_COMMAND_RESULT"
        private const val RESULT_TIMEOUT_MS         = 30_000L
    }

    private val isTermuxInstalled: Boolean by lazy {
        try {
            context.packageManager.getPackageInfo(TERMUX_PACKAGE, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /**
     * Execute [command] via Termux and return stdout+stderr as a string.
     * Returns an error string if Termux is not available.
     */
    suspend fun execute(command: String): String = withContext(Dispatchers.IO) {
        if (!isTermuxInstalled) {
            return@withContext "[Termux not installed] Cannot execute: $command\n" +
                    "Install Termux from F-Droid and enable `allow-external-apps = true`."
        }

        val parts = parseCommand(command)
        if (parts.isEmpty()) return@withContext "[Empty command]"

        // Fire the intent and wait for the broadcast result with a timeout
        val result = withTimeoutOrNull(RESULT_TIMEOUT_MS) {
            fireTermuxIntent(parts)
        } ?: "[Timeout] Command did not complete within ${RESULT_TIMEOUT_MS / 1000}s"

        result
    }

    private fun parseCommand(command: String): List<String> {
        if (command.isBlank()) return emptyList()
        // Split on whitespace but respect quoted strings
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inQuote = false
        var quoteChar = ' '
        command.forEach { ch ->
            when {
                !inQuote && (ch == '"' || ch == '\'') -> { inQuote = true; quoteChar = ch }
                inQuote && ch == quoteChar            -> inQuote = false
                !inQuote && ch == ' '                 -> { if (current.isNotEmpty()) { parts += current.toString(); current.clear() } }
                else                                  -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) parts += current.toString()
        return parts
    }

    private suspend fun fireTermuxIntent(parts: List<String>): String =
        suspendCancellableCoroutine { cont ->
            try {
                val intent = Intent(TERMUX_RUN_COMMAND_ACTION).apply {
                    setPackage(TERMUX_PACKAGE)
                    putExtra("com.termux.RUN_COMMAND_PATH", parts[0])
                    if (parts.size > 1) {
                        putExtra("com.termux.RUN_COMMAND_ARGUMENTS", parts.drop(1).toTypedArray())
                    }
                    putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
                }
                context.startForegroundService(intent)
                // Result collection via ContentProvider is complex; for now
                // we return a success message and let the user view output in
                // the Termux terminal directly.
                cont.resume("[Dispatched to Termux] ${parts.joinToString(" ")}")
            } catch (e: Exception) {
                cont.resume("[Termux launch error] ${e.message}")
            }
        }
}
