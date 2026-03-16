package com.quonx.ide.engine.agents

import android.net.Uri
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.file.Operation

/**
 * PatchEngine
 *
 * Applies token-efficient Search-and-Replace patches to source files.
 *
 * Instead of rewriting entire files (2000 lines for a 1-line change), the
 * Executor Agent outputs one or more `<search_replace>` blocks:
 *
 * ```
 * <search_replace path="app/src/main/kotlin/Foo.kt">
 * <search>
 * fun oldMethod() {
 *     return 42
 * }
 * </search>
 * <replace>
 * fun newMethod(): Int {
 *     return 100
 * }
 * </replace>
 * </search_replace>
 * ```
 *
 * For new files the Executor Agent still uses `<file_edit>` (full content).
 * For deleted files it uses `<file_delete>`.
 *
 * This schema ensures the AI never loses context and minimises token usage
 * for large codebases.
 */
object PatchEngine {

    // ── Parse ──────────────────────────────────────────────────────────────────

    data class SrPatch(
        val path: String,
        val search: String,
        val replace: String,
    )

    data class ParsedPatch(
        val srPatches: List<SrPatch>,
        val fileEdits: List<FileDiff>,    // full-file rewrites / creates
        val deletes:   List<String>,       // paths to delete
        val shellCmds: List<String>,
    )

    /**
     * Parse all patch blocks from a raw agent response string.
     */
    fun parse(raw: String): ParsedPatch {
        val srPatches  = mutableListOf<SrPatch>()
        val fileEdits  = mutableListOf<FileDiff>()
        val deletes    = mutableListOf<String>()
        val shellCmds  = mutableListOf<String>()

        // <search_replace path="..."> ... </search_replace>
        val srRegex = Regex(
            """<search_replace\s+path="([^"]+)">(.*?)</search_replace>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        srRegex.findAll(raw).forEach { m ->
            val path   = m.groupValues[1].trim()
            val body   = m.groupValues[2]
            val search  = Regex("""<search>(.*?)</search>""", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.trim() ?: return@forEach
            val replace = Regex("""<replace>(.*?)</replace>""", RegexOption.DOT_MATCHES_ALL)
                .find(body)?.groupValues?.get(1)?.trim() ?: ""
            srPatches.add(SrPatch(path, search, replace))
        }

        // <file_edit path="..."> full content </file_edit>
        val editRegex = Regex(
            """<file_edit\s+path="([^"]+)">(.*?)</file_edit>""",
            setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
        )
        editRegex.findAll(raw).forEach { m ->
            fileEdits.add(FileDiff(Operation.UPDATE, m.groupValues[1].trim(), m.groupValues[2].trim()))
        }

        // <file_delete path="..."/>
        Regex("""<file_delete\s+path="([^"]+)"\s*/?>""", RegexOption.IGNORE_CASE)
            .findAll(raw).forEach { deletes.add(it.groupValues[1].trim()) }

        // <shell_run>...</shell_run>
        Regex("""<shell_run>(.*?)</shell_run>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(raw).forEach { shellCmds.add(it.groupValues[1].trim()) }

        return ParsedPatch(srPatches, fileEdits, deletes, shellCmds)
    }

    // ── Apply ──────────────────────────────────────────────────────────────────

    /**
     * Apply a [SrPatch] to [original] content.
     * Returns the patched string or throws [PatchApplyException] on failure.
     */
    fun applyPatch(original: String, patch: SrPatch): String {
        if (!original.contains(patch.search)) {
            // Try normalised whitespace match
            val normOrig   = original.normaliseWhitespace()
            val normSearch = patch.search.normaliseWhitespace()
            if (!normOrig.contains(normSearch)) {
                throw PatchApplyException(
                    "Search string not found in '${patch.path}'.\n" +
                    "Expected:\n${patch.search.take(200)}"
                )
            }
            // Apply on normalised form – rare fallback
            return normOrig.replace(normSearch, patch.replace.normaliseWhitespace(), ignoreCase = false)
        }
        return original.replace(patch.search, patch.replace, ignoreCase = false)
    }

    /**
     * Helper for [ManifestEditor.applyAgentPatch] – applies a single S/R patch
     * from an inline `<search>…</search><replace>…</replace>` block.
     */
    fun applySingleSrPatch(content: String, patchBlock: String): String {
        val srPatch = SrPatch(
            path    = "",
            search  = Regex("""<search>(.*?)</search>""", RegexOption.DOT_MATCHES_ALL)
                .find(patchBlock)?.groupValues?.get(1)?.trim() ?: return content,
            replace = Regex("""<replace>(.*?)</replace>""", RegexOption.DOT_MATCHES_ALL)
                .find(patchBlock)?.groupValues?.get(1)?.trim() ?: "",
        )
        return try { applyPatch(content, srPatch) } catch (_: Exception) { content }
    }

    // ── SAF execution ──────────────────────────────────────────────────────────

    /**
     * Execute all patches in [parsed] against the workspace at [rootUri].
     * Returns a list of [PatchResult] describing outcomes.
     */
    suspend fun execute(
        rootUri: Uri,
        parsed: ParsedPatch,
        fileEngine: FileManagementEngine,
    ): List<PatchResult> {
        val results = mutableListOf<PatchResult>()

        // Search-and-replace patches
        parsed.srPatches.forEach { patch ->
            val existing = fileEngine.readFile(rootUri, patch.path)
            if (existing == null) {
                results.add(PatchResult(patch.path, false, "File not found: ${patch.path}"))
                return@forEach
            }
            try {
                val patched = applyPatch(existing, patch)
                fileEngine.applyDiff(rootUri, FileDiff(Operation.UPDATE, patch.path, patched))
                results.add(PatchResult(patch.path, true, "Patched (S/R)"))
            } catch (e: PatchApplyException) {
                results.add(PatchResult(patch.path, false, e.message ?: "Patch failed"))
            }
        }

        // Full file edits
        parsed.fileEdits.forEach { diff ->
            try {
                fileEngine.applyDiff(rootUri, diff)
                results.add(PatchResult(diff.path, true, "Written (full edit)"))
            } catch (e: Exception) {
                results.add(PatchResult(diff.path, false, e.message ?: "Write failed"))
            }
        }

        // Deletes
        parsed.deletes.forEach { path ->
            try {
                fileEngine.applyDiff(rootUri, FileDiff(Operation.DELETE, path, ""))
                results.add(PatchResult(path, true, "Deleted"))
            } catch (e: Exception) {
                results.add(PatchResult(path, false, e.message ?: "Delete failed"))
            }
        }

        return results
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private fun String.normaliseWhitespace(): String =
        replace(Regex("[ \\t]+"), " ").replace(Regex("\\r\\n"), "\n").trim()
}

data class PatchResult(val path: String, val success: Boolean, val message: String)
class PatchApplyException(msg: String) : Exception(msg)
