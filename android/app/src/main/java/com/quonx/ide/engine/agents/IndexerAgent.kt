package com.quonx.ide.engine.agents

import android.content.Context
import android.net.Uri
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * Indexer Agent – Architex Phase 2
 *
 * Traverses the workspace using [CodebaseIndexer] (SAF) and constructs a
 * targeted context window for the CoderAgent.  Only files that are
 * mentioned in the Planner's [PlanStep] list are fully loaded into context;
 * the rest appear as directory-tree entries only.
 */
class IndexerAgent(
    private val context: Context,
    private val indexer: CodebaseIndexer,
    private val router: MultiAgentRouter,
) {

    /**
     * Build context for a given [plan] against the workspace at [rootUri].
     * Returns a single string ready to be injected into the CoderAgent prompt.
     */
    suspend fun buildContext(rootUri: Uri, plan: List<PlanStep>): String {
        val root = indexer.indexProject(rootUri) ?: return "(no project indexed)"

        // 1. Directory tree (always included)
        val tree = indexer.getTreeStructure(root)

        // 2. Identify targeted files from the plan
        val targetPaths = plan
            .filter { it.action != PlanAction.EXPLAIN && it.action != PlanAction.RUN_SHELL }
            .map { it.target }

        // 3. Load file contents for targeted paths only
        val fileContents = buildString {
            targetPaths.forEach { path ->
                val content = indexer.readFileContent(rootUri, path)
                if (content != null) {
                    appendLine("=== FILE: $path ===")
                    appendLine(content)
                    appendLine("=== END: $path ===")
                    appendLine()
                }
            }
        }

        return buildString {
            appendLine("## Directory Tree")
            appendLine(tree)
            if (fileContents.isNotBlank()) {
                appendLine()
                appendLine("## Targeted File Contents")
                appendLine(fileContents)
            }
        }
    }

    /**
     * Summarise the project for an initial prompt (no specific plan yet).
     */
    suspend fun summariseProject(rootUri: Uri): String {
        val root = indexer.indexProject(rootUri) ?: return "(project not accessible)"
        val tree = indexer.getTreeStructure(root)
        val summaryPrompt = """
            Summarise the following Android project structure in 3-5 sentences,
            focusing on the main packages, key entry points, and apparent purpose.

            $tree
        """.trimIndent()
        return router.routeTask(summaryPrompt, TaskComplexity.SIMPLE)
    }
}
