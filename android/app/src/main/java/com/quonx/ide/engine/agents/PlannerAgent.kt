package com.quonx.ide.engine.agents

import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.TaskComplexity

/**
 * Planner Agent – Architex Phase 1
 *
 * Receives the raw user prompt + current project context and emits a
 * structured, step-by-step blueprint that the CoderAgent can execute.
 */
class PlannerAgent(private val router: MultiAgentRouter) {

    companion object {
        private val SYSTEM_PROMPT = """
            You are the Planner Agent in the Quonx IDE Architex pipeline.
            Your sole responsibility is to analyse the user's request together
            with the supplied project context and produce a precise, numbered
            blueprint of every file-level action required.

            Rules:
            1. Output ONLY the plan – no code, no prose beyond the plan.
            2. Each step must be on its own line prefixed with a number.
            3. For each step, state:   [ACTION] <file-path> – <why>
               Actions: CREATE | UPDATE | DELETE | RUN_SHELL | EXPLAIN
            4. If no file changes are needed, output: EXPLAIN – <answer>

            Example:
            1. UPDATE src/main/kotlin/App.kt – Add Composable navigation host
            2. CREATE src/main/kotlin/screens/HomeScreen.kt – New home screen
            3. RUN_SHELL ./gradlew build – Verify compilation
        """.trimIndent()
    }

    suspend fun plan(userPrompt: String, projectContext: String): String {
        val fullPrompt = """
            $SYSTEM_PROMPT

            === USER REQUEST ===
            $userPrompt

            === PROJECT CONTEXT ===
            $projectContext
        """.trimIndent()

        return router.routeTask(fullPrompt, TaskComplexity.ARCHITECTURAL)
    }

    /**
     * Parse the planner output into a list of [PlanStep] objects.
     */
    fun parsePlan(planText: String): List<PlanStep> {
        return planText.lines()
            .mapNotNull { line ->
                val trimmed = line.trim()
                val match = Regex("""^\d+\.\s+(CREATE|UPDATE|DELETE|RUN_SHELL|EXPLAIN)\s+(.+?)\s*–\s*(.+)$""")
                    .find(trimmed)
                if (match != null) {
                    PlanStep(
                        action      = PlanAction.valueOf(match.groupValues[1]),
                        target      = match.groupValues[2].trim(),
                        description = match.groupValues[3].trim(),
                    )
                } else if (trimmed.startsWith("EXPLAIN")) {
                    PlanStep(
                        action      = PlanAction.EXPLAIN,
                        target      = "",
                        description = trimmed.removePrefix("EXPLAIN –").trim(),
                    )
                } else null
            }
    }
}

enum class PlanAction { CREATE, UPDATE, DELETE, RUN_SHELL, EXPLAIN }

data class PlanStep(
    val action: PlanAction,
    val target: String,
    val description: String,
)
