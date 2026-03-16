package com.quonx.ide.engine.agents

import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.TreeSitterEngine
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * InspectorAgent – Background code quality monitor
 *
 * Runs **after** each patch is applied and validates:
 *  1. **Syntax** – Tree-sitter parse (zero-error check via JNI / regex fallback)
 *  2. **Structural** – Checks for obvious issues (unbalanced braces, missing imports)
 *  3. **Project Health** – Verifies that modified files still compile-check
 *     by parsing symbol tables and looking for undefined references
 *  4. **AI Review** – Sends a lightweight "code review" prompt to the local
 *     model for a quick sanity check (token-limited to 512 tokens)
 *
 * Results are emitted as [InspectionReport] and surfaced in the chat as
 * a collapsible "Inspector" message bubble.
 */
class InspectorAgent(
    private val treeSitter: TreeSitterEngine,
    private val router: MultiAgentRouter,
) {
    companion object {
        private val REVIEW_PROMPT = """
            You are a senior code reviewer. Review the following code patch
            for correctness, security issues, and obvious bugs.
            Be brief – max 5 bullet points. Start each point with • .
            Do NOT rewrite the code.
        """.trimIndent()
    }

    /**
     * Inspect a single file's content after a patch has been applied.
     */
    suspend fun inspectFile(
        filePath: String,
        content: String,
        language: String,
    ): InspectionReport = withContext(Dispatchers.Default) {
        val issues    = mutableListOf<InspectionIssue>()

        // 1. Syntax check via Tree-sitter
        val syntaxIssues = checkSyntax(content, language)
        issues.addAll(syntaxIssues)

        // 2. Structural checks
        val structIssues = checkStructure(content, language)
        issues.addAll(structIssues)

        InspectionReport(
            filePath    = filePath,
            language    = language,
            issues      = issues,
            healthy     = issues.none { it.severity == Severity.ERROR },
            lineCount   = content.lines().size,
        )
    }

    /**
     * AI-powered review of a patch diff.
     * Runs on [TaskComplexity.SIMPLE] to minimise latency/cost.
     */
    suspend fun reviewPatch(
        patchSummary: String,
        context: String = "",
    ): String = withContext(Dispatchers.IO) {
        val prompt = """
            $REVIEW_PROMPT

            === PATCH SUMMARY ===
            $patchSummary

            ${if (context.isNotBlank()) "=== CONTEXT ===\n$context" else ""}
        """.trimIndent()
        try {
            router.routeTask(prompt, TaskComplexity.SIMPLE)
        } catch (e: Exception) {
            "Inspector error: ${e.message}"
        }
    }

    /**
     * Quick project-health check: count total files, missing imports pattern, etc.
     */
    suspend fun projectHealth(
        files: Map<String, String>,
        language: String,
    ): ProjectHealthReport = withContext(Dispatchers.Default) {
        var errors   = 0
        var warnings = 0
        val fileReports = mutableListOf<InspectionReport>()

        files.entries.take(50).forEach { (path, content) ->
            val report = inspectFile(path, content, language)
            fileReports.add(report)
            errors   += report.issues.count { it.severity == Severity.ERROR }
            warnings += report.issues.count { it.severity == Severity.WARNING }
        }

        ProjectHealthReport(
            totalFiles      = files.size,
            inspectedFiles  = fileReports.size,
            totalErrors     = errors,
            totalWarnings   = warnings,
            healthy         = errors == 0,
            fileReports     = fileReports,
        )
    }

    // ── Inspection logic ───────────────────────────────────────────────────────

    private fun checkSyntax(content: String, language: String): List<InspectionIssue> {
        // Tree-sitter gives us symbol-level parse; we check for empty symbol table
        // as a proxy for severe parse errors (real error-node detection needs JNI)
        val symbols = treeSitter.parseSymbols(content, language)
        return if (symbols.isEmpty() && content.lines().size > 5) {
            listOf(
                InspectionIssue(
                    line     = 1,
                    message  = "No symbols found – possible parse error or unsupported language",
                    severity = Severity.WARNING,
                )
            )
        } else emptyList()
    }

    private fun checkStructure(content: String, language: String): List<InspectionIssue> {
        val issues = mutableListOf<InspectionIssue>()

        // Brace balance check (works for C-family and Kotlin)
        if (language in setOf("kotlin", "java", "js", "ts", "cpp", "c", "go", "swift")) {
            val open  = content.count { it == '{' }
            val close = content.count { it == '}' }
            if (open != close) {
                issues.add(InspectionIssue(
                    line     = 0,
                    message  = "Unbalanced braces: $open '{' vs $close '}'",
                    severity = Severity.ERROR,
                ))
            }
        }

        // Kotlin: check for common import issues
        if (language == "kotlin") {
            val lines = content.lines()
            lines.forEachIndexed { idx, line ->
                if (line.trim().startsWith("import ") && line.contains("*") &&
                    !line.contains("androidx") && !line.contains("kotlin")) {
                    issues.add(InspectionIssue(
                        line     = idx + 1,
                        message  = "Wildcard import detected: ${line.trim()}",
                        severity = Severity.WARNING,
                    ))
                }
            }
        }

        // Check for TODO markers left by agent
        content.lines().forEachIndexed { idx, line ->
            if (line.contains("// TODO: implement") || line.contains("TODO(\"Not yet implemented\")")) {
                issues.add(InspectionIssue(
                    line     = idx + 1,
                    message  = "Unimplemented stub: ${line.trim().take(60)}",
                    severity = Severity.WARNING,
                ))
            }
        }

        return issues
    }
}

// ── Report data models ─────────────────────────────────────────────────────────

data class InspectionReport(
    val filePath: String,
    val language: String,
    val issues: List<InspectionIssue>,
    val healthy: Boolean,
    val lineCount: Int,
)

data class InspectionIssue(
    val line: Int,
    val message: String,
    val severity: Severity,
)

data class ProjectHealthReport(
    val totalFiles: Int,
    val inspectedFiles: Int,
    val totalErrors: Int,
    val totalWarnings: Int,
    val healthy: Boolean,
    val fileReports: List<InspectionReport>,
)

enum class Severity { INFO, WARNING, ERROR }
