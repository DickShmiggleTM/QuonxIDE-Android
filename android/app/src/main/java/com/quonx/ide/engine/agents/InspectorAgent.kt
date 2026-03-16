package com.quonx.ide.engine.agents

import android.net.Uri
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.CodeSymbol
import com.quonx.ide.engine.indexer.TreeSitterEngine
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext

/**
 * InspectorAgent  –  Architex Phase 0 (Background)
 *
 * Runs continuously in the background after every [FileDiff] application to:
 *
 *  1. Syntax validation  – Parses changed files with [TreeSitterEngine]
 *     and flags unbalanced braces, duplicate symbols, etc.
 *
 *  2. Project health     – Checks for common issues:
 *     • Unused imports (heuristic)
 *     • Missing null-checks on nullable returns
 *     • TODO/FIXME annotations count
 *     • Files that are too large (> MAX_FILE_LINES)
 *
 *  3. Smart context hints – Emits the symbols defined in each changed file
 *     so the Planner can include them in the next turn's context window.
 *
 *  4. AI review (optional) – If [enableAiReview] is true, sends a short
 *     code review prompt to the router and emits the findings as a
 *     diagnostic message.
 *
 * Results are emitted as a [Flow<InspectionResult>] so the ViewModel can
 * collect and display them in the chat as a passive "Inspector" badge.
 */
class InspectorAgent(
    private val indexer: CodebaseIndexer,
    private val router: MultiAgentRouter,
    private val enableAiReview: Boolean = false,
) {

    companion object {
        private const val MAX_FILE_LINES   = 800
        private const val AI_REVIEW_LIMIT  = 300  // lines; skip AI review for larger files
    }

    private val treeSitter = TreeSitterEngine()

    /**
     * Inspect a set of [paths] in the workspace at [rootUri].
     * Emits one [InspectionResult] per file as soon as it is ready.
     */
    fun inspectFiles(
        rootUri: Uri,
        paths: List<String>,
    ): Flow<InspectionResult> = flow {
        coroutineScope {
            val jobs = paths.map { path ->
                async(Dispatchers.IO) { inspectSingleFile(rootUri, path) }
            }
            jobs.awaitAll().filterNotNull().forEach { emit(it) }
        }
    }

    /**
     * Run a full project health scan.  Returns a [ProjectHealthReport]
     * with aggregated findings across all indexed files.
     */
    suspend fun scanProjectHealth(rootUri: Uri): ProjectHealthReport =
        withContext(Dispatchers.IO) {
            val rootNode = indexer.indexProject(rootUri)
                ?: return@withContext ProjectHealthReport(emptyList(), emptyList(), 0, 0)

            val allFiles = mutableListOf<String>()
            fun flatten(node: com.quonx.ide.engine.indexer.FileNode) {
                if (node.isDirectory) node.children.forEach { flatten(it) }
                else allFiles.add(node.path)
            }
            flatten(rootNode)

            val findings = mutableListOf<HealthFinding>()
            var todoCount   = 0
            var largeCount  = 0

            coroutineScope {
                allFiles.chunked(8).forEach { chunk ->
                    val jobs = chunk.map { path ->
                        async {
                            val content = indexer.readFileContent(rootUri, path) ?: return@async
                            val lines   = content.lines()

                            // Large file check
                            if (lines.size > MAX_FILE_LINES) {
                                largeCount++
                                findings.add(HealthFinding(
                                    path     = path,
                                    severity = Severity.WARNING,
                                    message  = "${lines.size} lines — consider splitting this file",
                                ))
                            }

                            // TODO/FIXME count
                            val todos = lines.count { it.contains("TODO") || it.contains("FIXME") }
                            todoCount += todos

                            // Syntax heuristics
                            findings.addAll(runSyntaxHeuristics(path, content))
                        }
                    }
                    jobs.awaitAll()
                }
            }

            ProjectHealthReport(
                findings        = findings.sortedByDescending { it.severity.ordinal },
                largeFiles      = allFiles.filter { p ->
                    findings.any { f -> f.path == p && f.message.contains("lines") }
                },
                todoCount       = todoCount,
                totalFilesScanned = allFiles.size,
            )
        }

    // ── Private helpers ───────────────────────────────────────────────────────

    private suspend fun inspectSingleFile(
        rootUri: Uri,
        path: String,
    ): InspectionResult? {
        val content = indexer.readFileContent(rootUri, path) ?: return null
        val ext     = path.substringAfterLast('.', "").lowercase()
        val lang    = extensionToLanguage(ext)

        val symbols       = treeSitter.parseSymbols(content, lang)
        val heuristics    = runSyntaxHeuristics(path, content)
        val duplicates    = findDuplicateSymbols(symbols)

        val aiFindings = if (enableAiReview && content.lines().size <= AI_REVIEW_LIMIT) {
            reviewWithAi(path, content)
        } else emptyList()

        return InspectionResult(
            filePath    = path,
            symbols     = symbols,
            findings    = heuristics + duplicates + aiFindings,
            lineCount   = content.lines().size,
        )
    }

    private fun runSyntaxHeuristics(path: String, content: String): List<HealthFinding> {
        val findings = mutableListOf<HealthFinding>()
        val ext      = path.substringAfterLast('.', "").lowercase()

        // Brace balance check (Kotlin/Java/JS/TS)
        if (ext in setOf("kt", "java", "js", "ts", "tsx")) {
            val opens  = content.count { it == '{' }
            val closes = content.count { it == '}' }
            if (opens != closes) {
                findings.add(HealthFinding(
                    path     = path,
                    severity = Severity.ERROR,
                    message  = "Unbalanced braces: $opens '{' vs $closes '}'",
                ))
            }
        }

        // Kotlin: detect force-unwrapped nullable returns (!! operator)
        if (ext == "kt") {
            val forceUnwraps = Regex("""!!\.""").findAll(content).count()
            if (forceUnwraps > 3) {
                findings.add(HealthFinding(
                    path     = path,
                    severity = Severity.WARNING,
                    message  = "$forceUnwraps force-unwrap (!!) operators — consider safer alternatives",
                ))
            }

            // Detect unused imports (simple: import X where X doesn't appear after the imports block)
            val importBlock = content.lines().filter { it.startsWith("import ") }
            val bodyStart   = content.indexOf("\n\n")
            val body        = if (bodyStart > 0) content.substring(bodyStart) else content
            importBlock.forEach { imp ->
                val simpleName = imp.removePrefix("import ").substringAfterLast('.')
                if (simpleName.isNotBlank() && !simpleName.contains('*') &&
                    !body.contains(simpleName)) {
                    findings.add(HealthFinding(
                        path     = path,
                        severity = Severity.INFO,
                        message  = "Possibly unused import: $imp",
                    ))
                }
            }
        }

        // XML: unclosed tags
        if (ext == "xml") {
            val openTags  = Regex("""<(\w[\w:]+)[^/]""").findAll(content).count()
            val closeTags = Regex("""</\w""").findAll(content).count()
            val selfClose = Regex("""/>""").findAll(content).count()
            if (openTags - selfClose > closeTags + 2) {
                findings.add(HealthFinding(
                    path     = path,
                    severity = Severity.WARNING,
                    message  = "Possible unclosed XML tags",
                ))
            }
        }

        return findings
    }

    private fun findDuplicateSymbols(symbols: List<CodeSymbol>): List<HealthFinding> {
        val seen = mutableSetOf<String>()
        return symbols.filter { !seen.add("${it.type}:${it.name}") }.map { sym ->
            HealthFinding(
                path     = "",
                severity = Severity.WARNING,
                message  = "Duplicate symbol: ${sym.type} '${sym.name}'",
            )
        }
    }

    private suspend fun reviewWithAi(path: String, content: String): List<HealthFinding> {
        val prompt = """
            |Review this ${path.substringAfterLast('.')} file for critical bugs only.
            |Reply with at most 3 bullet points (• issue) or 'OK' if no issues.
            |Do not suggest style changes.
            |
            |```
            |${content.take(2000)}
            |```
        """.trimMargin()

        return try {
            val response = router.routeTask(prompt, TaskComplexity.SIMPLE)
            if (response.trim().equals("OK", ignoreCase = true)) {
                emptyList()
            } else {
                response.lines()
                    .filter { it.trimStart().startsWith("•") || it.trimStart().startsWith("-") }
                    .map { line ->
                        HealthFinding(
                            path     = path,
                            severity = Severity.INFO,
                            message  = "[AI] ${line.trimStart { c -> c == '•' || c == '-' || c == ' ' }}",
                        )
                    }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extensionToLanguage(ext: String): String = when (ext) {
        "kt", "kts"        -> "kotlin"
        "java"             -> "java"
        "py"               -> "python"
        "js"               -> "javascript"
        "ts", "tsx"        -> "typescript"
        "xml"              -> "xml"
        "json"             -> "json"
        "gradle"           -> "groovy"
        else               -> ext
    }
}

// ── Result types ───────────────────────────────────────────────────────────────

data class InspectionResult(
    val filePath: String,
    val symbols: List<CodeSymbol>,
    val findings: List<HealthFinding>,
    val lineCount: Int,
) {
    val hasErrors: Boolean   get() = findings.any { it.severity == Severity.ERROR }
    val hasWarnings: Boolean get() = findings.any { it.severity == Severity.WARNING }
    val summary: String      get() = when {
        hasErrors   -> "✗ ${findings.count { it.severity == Severity.ERROR }} error(s)"
        hasWarnings -> "⚠ ${findings.count { it.severity == Severity.WARNING }} warning(s)"
        else        -> "✓ OK"
    }
}

data class HealthFinding(
    val path: String,
    val severity: Severity,
    val message: String,
)

data class ProjectHealthReport(
    val findings: List<HealthFinding>,
    val largeFiles: List<String>,
    val todoCount: Int,
    val totalFilesScanned: Int,
) {
    val errorCount: Int   get() = findings.count { it.severity == Severity.ERROR }
    val warningCount: Int get() = findings.count { it.severity == Severity.WARNING }
    val isHealthy: Boolean get() = errorCount == 0
    fun summary(): String = buildString {
        appendLine("Scanned $totalFilesScanned files.")
        if (errorCount > 0)   appendLine("  ✗ $errorCount error(s)")
        if (warningCount > 0) appendLine("  ⚠ $warningCount warning(s)")
        if (todoCount > 0)    appendLine("  📝 $todoCount TODO/FIXME comment(s)")
        if (isHealthy && warningCount == 0) appendLine("  ✓ Project looks healthy!")
    }
}

enum class Severity { INFO, WARNING, ERROR }
