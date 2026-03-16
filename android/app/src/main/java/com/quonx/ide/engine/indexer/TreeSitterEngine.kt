package com.quonx.ide.engine.indexer

/**
 * TreeSitterEngine
 *
 * Kotlin-side JNI bridge to the native quonx-treesitter library.
 * Falls back to regex-based heuristic parsing when the native library
 * is unavailable (e.g. during unit tests or when the .so is not built).
 */
class TreeSitterEngine {

    private val nativeAvailable: Boolean by lazy {
        try {
            System.loadLibrary("quonx-treesitter")
            true
        } catch (e: UnsatisfiedLinkError) {
            false
        }
    }

    /**
     * Parse [code] for the given [language] and return a list of top-level symbols.
     * Delegates to native Tree-sitter parsing when available; otherwise uses
     * the built-in regex fallback.
     */
    fun parseSymbols(code: String, language: String): List<CodeSymbol> {
        return if (nativeAvailable) {
            try {
                nativeParseSymbols(code, language)
            } catch (e: Exception) {
                regexFallback(code, language)
            }
        } else {
            regexFallback(code, language)
        }
    }

    // ── JNI declaration ────────────────────────────────────────────────────────

    data class Symbol(val name: String, val type: String, val startLine: Int, val endLine: Int)

    private external fun nativeParseSymbols(code: String, language: String): List<CodeSymbol>

    // ── Regex fallback ─────────────────────────────────────────────────────────

    private fun regexFallback(code: String, language: String): List<CodeSymbol> {
        val symbols = mutableListOf<CodeSymbol>()
        val lines   = code.lines()

        val patterns: List<Pair<Regex, String>> = when (language.lowercase()) {
            "kotlin", "kt" -> listOf(
                Regex("""^\s*(fun\s+)(\w+)\s*[(<]""") to "function",
                Regex("""^\s*(class|object|interface|data class|sealed class|enum class)\s+(\w+)""") to "class",
                Regex("""^\s*(val|var)\s+(\w+)\s*[:=]""") to "property",
            )
            "java" -> listOf(
                Regex("""^\s*(public|private|protected)?\s*(static)?\s*\w+\s+(\w+)\s*\(""") to "function",
                Regex("""^\s*(public|private|protected)?\s*(class|interface|enum)\s+(\w+)""") to "class",
            )
            "python", "py" -> listOf(
                Regex("""^\s*def\s+(\w+)\s*\(""") to "function",
                Regex("""^\s*class\s+(\w+)""") to "class",
            )
            "javascript", "typescript", "js", "ts", "tsx" -> listOf(
                Regex("""^\s*(function\s+(\w+)|const\s+(\w+)\s*=\s*(async\s+)?(\(|function))""") to "function",
                Regex("""^\s*(export\s+)?(default\s+)?(class|interface|type)\s+(\w+)""") to "class",
            )
            else -> listOf(
                Regex("""^\s*\w[\w\s]*\s+(\w+)\s*\(""") to "function",
            )
        }

        lines.forEachIndexed { lineNumber, line ->
            patterns.forEach { (regex, typeName) ->
                val match = regex.find(line) ?: return@forEach
                // Extract the last non-empty capture group as the name
                val name = match.groupValues.drop(1).lastOrNull { it.isNotEmpty() } ?: return@forEach
                if (name.isNotBlank()) {
                    symbols.add(CodeSymbol(name, typeName, lineNumber + 1, lineNumber + 1))
                }
            }
        }
        return symbols
    }
}
