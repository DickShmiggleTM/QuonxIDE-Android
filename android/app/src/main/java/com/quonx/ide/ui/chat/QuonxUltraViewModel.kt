package com.quonx.ide.ui.chat

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quonx.ide.engine.agents.ExecutorAgent
import com.quonx.ide.engine.agents.IndexerAgent
import com.quonx.ide.engine.agents.InspectorAgent
import com.quonx.ide.engine.agents.PatchEngine
import com.quonx.ide.engine.agents.PlannerAgent
import com.quonx.ide.engine.apk.ApkEngine
import com.quonx.ide.engine.apk.ApkStage
import com.quonx.ide.engine.apk.ApkWorkspace
import com.quonx.ide.engine.apk.ManifestEditor
import com.quonx.ide.engine.context.RollingContextBuffer
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.inference.InferenceRouter
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.storage.MessageDao
import com.quonx.ide.engine.storage.MessageEntity
import com.quonx.ide.engine.storage.ProjectEntity
import com.quonx.ide.ui.chat.components.AgentPhase
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

// ── APK state ──────────────────────────────────────────────────────────────────

data class ApkUiState(
    val apkName: String?       = null,
    val apkUri: Uri?           = null,
    val entries: List<String>  = emptyList(),
    val manifestSummary: String? = null,
    val stage: ApkStage?       = null,
    val error: String?         = null,
    val workspace: ApkWorkspace? = null,
)

/**
 * QuonxUltraViewModel
 *
 * Orchestrates the complete Quonx Ultra pipeline:
 *  - Multi-agent Planner → Executor → Inspector
 *  - InferenceRouter (UDS → REST → Cloud)
 *  - ProjectManager + RAG VectorStore
 *  - APK Lab integration
 *  - Search-and-Replace patch execution
 */
class QuonxUltraViewModel(
    private val router: MultiAgentRouter,
    private val inferenceRouter: InferenceRouter,
    private val fileEngine: FileManagementEngine,
    private val indexer: CodebaseIndexer,
    private val messageDao: MessageDao,
    private val projectManager: ProjectManager,
    private val apkEngine: ApkEngine,
    private val appContext: android.content.Context,
) : ViewModel(), SettingsHost {

    private val gson      = Gson()
    private val planner   = PlannerAgent(router)
    private val executor  = ExecutorAgent(router)
    private val inspector = InspectorAgent(
        com.quonx.ide.engine.indexer.TreeSitterEngine(),
        router,
    )
    private val ctxBuf    = RollingContextBuffer()

    // ── State ──────────────────────────────────────────────────────────────────

    private val _messages     = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _agentPhase   = MutableStateFlow(AgentPhase.IDLE)
    val agentPhase: StateFlow<AgentPhase> = _agentPhase.asStateFlow()

    private val _streamBuffer = MutableStateFlow("")
    val streamBuffer: StateFlow<String> = _streamBuffer.asStateFlow()

    private val _settings     = MutableStateFlow(QuonxSettings())
    val settings: StateFlow<QuonxSettings> = _settings.asStateFlow()

    private val _apkState     = MutableStateFlow(ApkUiState())
    val apkState: StateFlow<ApkUiState> = _apkState.asStateFlow()

    private val _backendLabel = MutableStateFlow(inferenceRouter.activeBackendLabel())
    val backendLabel: StateFlow<String> = _backendLabel.asStateFlow()

    val activeProject = projectManager.activeProject

    val projects: StateFlow<List<ProjectEntity>> = projectManager.projects
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _indexingProgress = MutableStateFlow(0f)
    val indexingProgress: StateFlow<Float> = _indexingProgress.asStateFlow()

    init {
        viewModelScope.launch {
            messageDao.getAllMessages().collect { entities ->
                val type = object : TypeToken<List<FileDiff>>() {}.type
                _messages.value = entities.map { it.toMessage(gson, type) }
            }
        }
    }

    // ── Project management ─────────────────────────────────────────────────────

    fun openProject(uri: Uri) {
        viewModelScope.launch {
            val ctx = projectManager.openProject(uri)
            addMessage(Message(
                text   = "Opened project: **${ctx.name}**",
                isUser = false,
                agentPhase = "INFO",
            ))
            // Background index
            indexProject(ctx.id)
        }
    }

    fun switchProject(projectId: String) {
        projectManager.switchProject(projectId)
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch { projectManager.deleteProject(projectId) }
    }

    private fun indexProject(projectId: String) {
        viewModelScope.launch {
            _agentPhase.value = AgentPhase.INDEXING
            addMessage(Message(text = "Indexing project for RAG…", isUser = false))
            var lastPct = 0
            projectManager.indexProject(projectId) { indexed, total ->
                val pct = if (total > 0) (indexed * 100 / total) else 0
                _indexingProgress.value = indexed.toFloat() / total.coerceAtLeast(1)
                if (pct - lastPct >= 20) {
                    lastPct = pct
                    // UI update happens via StateFlow – no addMessage spam
                }
            }
            _agentPhase.value = AgentPhase.IDLE
            val project = projects.value.find { it.id == projectId }
            addMessage(Message(
                text   = "Indexed ${project?.chunkCount ?: 0} code chunks.",
                isUser = false,
            ))
        }
    }

    // ── Core pipeline ──────────────────────────────────────────────────────────

    fun processQuonx(userPrompt: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            _streamBuffer.value = ""
            _backendLabel.value = inferenceRouter.activeBackendLabel()

            addMessage(Message(text = userPrompt, isUser = true))

            try {
                // Shell shortcut
                if (userPrompt.startsWith("!") || userPrompt.startsWith("shell:")) {
                    val cmd    = userPrompt.removePrefix("!").removePrefix("shell:").trim()
                    val result = router.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "```\n$result\n```", isUser = false))
                    return@launch
                }

                val rootUri = activeProject.value?.rootUri

                // ── Phase 1: Planner ──────────────────────────────────────────
                _agentPhase.value = AgentPhase.PLANNING
                val treeContext  = buildTreeContext(rootUri)
                val ragContext   = projectManager.queryContext(userPrompt, topK = 8)
                val fullContext  = buildString {
                    if (treeContext.isNotBlank()) appendLine(treeContext)
                    if (ragContext.isNotBlank()) { appendLine("## Relevant Code\n$ragContext") }
                }

                val planText  = planner.plan(userPrompt, fullContext)
                val planSteps = planner.parsePlan(planText)

                addMessage(Message(
                    text       = "**Plan**\n\n$planText",
                    isUser     = false,
                    agentPhase = "PLANNING",
                ))

                if (planSteps.all { it.action == com.quonx.ide.engine.agents.PlanAction.EXPLAIN }) {
                    val explanation = router.routeTask(userPrompt, TaskComplexity.SIMPLE)
                    addMessage(Message(text = explanation, isUser = false))
                    return@launch
                }

                // ── Phase 2: Indexer (targeted files) ─────────────────────────
                _agentPhase.value = AgentPhase.INDEXING
                val indexAgent   = IndexerAgent(appContext, indexer, router)
                val targetCtx    = if (rootUri != null) indexAgent.buildContext(rootUri, planSteps) else ""
                val execContext  = ctxBuf.buildContext(
                    messages = _messages.value,
                    summary  = "$fullContext\n$targetCtx",
                )

                // ── Phase 3: Executor (S/R patches) ───────────────────────────
                _agentPhase.value = AgentPhase.CODING
                val rawOutput = buildString {
                    executor.executeStream(
                        plan       = planText,
                        context    = execContext,
                        userPrompt = userPrompt,
                    ) { chunk ->
                        append(chunk)
                        _streamBuffer.update { it + chunk }
                    }
                }
                _streamBuffer.value = ""

                val parsed = PatchEngine.parse(rawOutput)

                if (parsed.srPatches.isEmpty() && parsed.fileEdits.isEmpty()
                    && parsed.deletes.isEmpty() && parsed.shellCmds.isEmpty()) {
                    addMessage(Message(
                        text   = rawOutput.ifBlank { "No output from Executor." },
                        isUser = false,
                    ))
                    return@launch
                }

                // Build combined FileDiff list for the DiffViewer
                val allDiffs = parsed.srPatches.map {
                    com.quonx.ide.engine.file.FileDiff(
                        com.quonx.ide.engine.file.Operation.UPDATE, it.path,
                        "[S/R] ${it.search.take(80).replace('\n', '↵')} → ${it.replace.take(80).replace('\n', '↵')}"
                    )
                } + parsed.fileEdits + parsed.deletes.map {
                    com.quonx.ide.engine.file.FileDiff(
                        com.quonx.ide.engine.file.Operation.DELETE, it, "")
                }

                if (allDiffs.isNotEmpty()) {
                    addMessage(Message(
                        text      = "Executor prepared ${allDiffs.size} change(s). Review below:",
                        isUser    = false,
                        fileDiffs = allDiffs,
                        status    = MessageStatus.PENDING,
                        agentPhase = "CODING",
                        // Store raw parsed output for apply step
                        diff      = rawOutput,
                    ))
                }

                // Shell commands run immediately without approval
                parsed.shellCmds.forEach { cmd ->
                    _agentPhase.value = AgentPhase.APPLYING
                    val result = router.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "```shell\n$ $cmd\n$result\n```", isUser = false))
                }

            } catch (e: Exception) {
                addMessage(Message(text = "Error: ${e.message}", isUser = false))
                _agentPhase.value = AgentPhase.ERROR
            } finally {
                _isProcessing.value = false
                _agentPhase.value   = AgentPhase.IDLE
            }
        }
    }

    // ── Patch application ──────────────────────────────────────────────────────

    fun applyChanges(messageId: String) {
        val rootUri = activeProject.value?.rootUri ?: run {
            viewModelScope.launch {
                addMessage(Message(text = "No project open. Use the folder icon to open one.", isUser = false))
            }
            return
        }
        val message = _messages.value.find { it.id == messageId } ?: return
        val rawOutput = message.diff ?: return

        viewModelScope.launch {
            _agentPhase.value = AgentPhase.APPLYING
            try {
                val parsed  = PatchEngine.parse(rawOutput)
                val results = PatchEngine.execute(rootUri, parsed, fileEngine)

                val summary = results.joinToString("\n") { r ->
                    val status = if (r.success) "✓" else "✗"
                    "$status ${r.path}: ${r.message}"
                }
                updateMessageStatus(messageId, MessageStatus.APPROVED)
                addMessage(Message(text = "Applied patches:\n```\n$summary\n```", isUser = false))

                // ── Inspector pass ────────────────────────────────────────────
                _agentPhase.value = AgentPhase.INDEXING
                results.filter { it.success }.take(3).forEach { result ->
                    val content = fileEngine.readFile(rootUri, result.path) ?: return@forEach
                    val lang    = com.quonx.ide.engine.rag.CodeChunker.inferLanguage(result.path)
                    val report  = inspector.inspectFile(result.path, content, lang)
                    if (report.issues.isNotEmpty()) {
                        val issueText = report.issues.joinToString("\n") {
                            "L${it.line} [${it.severity}] ${it.message}"
                        }
                        addMessage(Message(
                            text   = "Inspector · ${result.path}:\n```\n$issueText\n```",
                            isUser = false,
                            agentPhase = "INDEXING",
                        ))
                    }
                    // Re-index the modified file
                    activeProject.value?.id?.let { pid ->
                        projectManager.reindexFile(pid, result.path, content)
                    }
                }

            } catch (e: Exception) {
                addMessage(Message(text = "Apply error: ${e.message}", isUser = false))
            } finally {
                _agentPhase.value = AgentPhase.IDLE
            }
        }
    }

    fun rejectChanges(messageId: String) {
        updateMessageStatus(messageId, MessageStatus.REJECTED)
    }

    // ── APK Lab ────────────────────────────────────────────────────────────────

    fun loadApk(uri: Uri) {
        viewModelScope.launch {
            _apkState.update { it.copy(stage = ApkStage.UNPACKING, error = null) }
            try {
                val workspace = apkEngine.unpack(uri)
                val manifest  = apkEngine.readEntry(workspace, "AndroidManifest.xml")
                val summary   = manifest?.let { ManifestEditor().summarise(it) }

                _apkState.update {
                    it.copy(
                        apkName         = workspace.apkName,
                        apkUri          = uri,
                        entries         = workspace.entries,
                        manifestSummary = summary,
                        stage           = null,
                        workspace       = workspace,
                    )
                }
            } catch (e: Exception) {
                _apkState.update { it.copy(stage = ApkStage.ERROR, error = e.message) }
            }
        }
    }

    fun analyseApkWithAgent() {
        val state = _apkState.value
        val summary = state.manifestSummary ?: return
        val entries = state.entries.take(30).joinToString("\n")
        viewModelScope.launch {
            addMessage(Message(text = "Analysing APK: ${state.apkName}", isUser = true))
            processQuonx("Analyse this APK manifest and entry list. Suggest what can be patched:\n$summary\n\nKey entries:\n$entries")
        }
    }

    fun repackAndInstall() {
        val workspace = _apkState.value.workspace ?: return
        viewModelScope.launch {
            try {
                _apkState.update { it.copy(stage = ApkStage.REPACKING) }
                val unsigned = apkEngine.repack(workspace)
                _apkState.update { it.copy(stage = ApkStage.SIGNING) }
                val signed   = apkEngine.sign(unsigned)
                _apkState.update { it.copy(stage = ApkStage.INSTALLING) }
                apkEngine.install(signed)
                _apkState.update { it.copy(stage = ApkStage.DONE) }
                addMessage(Message(text = "APK signed and install dialog launched.", isUser = false))
            } catch (e: Exception) {
                _apkState.update { it.copy(stage = ApkStage.ERROR, error = e.message) }
            }
        }
    }

    // ── Settings ───────────────────────────────────────────────────────────────

    fun saveApiKey(provider: ModelProviderType, key: String) {
        _settings.update { s ->
            when (provider) {
                ModelProviderType.OPENROUTER -> s.copy(openRouterKey = key)
                ModelProviderType.GEMINI     -> s.copy(geminiKey = key)
                ModelProviderType.MISTRAL    -> s.copy(mistralKey = key)
                ModelProviderType.COHERE     -> s.copy(cohereKey = key)
                else                         -> s
            }
        }
    }

    fun updateRoutingStrategy(strategy: RoutingStrategy) {
        _settings.update { it.copy(routingStrategy = strategy) }
        router.strategy = strategy
    }

    fun setInferenceMode(mode: InferenceRouter.InferenceMode) {
        inferenceRouter.mode = mode
        _backendLabel.value = inferenceRouter.activeBackendLabel()
    }

    fun updateOllamaUrl(url: String)           { _settings.update { it.copy(ollamaUrl = url) } }
    fun updateOllamaModel(model: String)       { _settings.update { it.copy(ollamaModel = model) } }
    fun updateLlamaModelPath(path: String)     { _settings.update { it.copy(llamaModelPath = path) } }
    fun updateRollingContext(enabled: Boolean) { _settings.update { it.copy(rollingContextEnabled = enabled) } }
    fun updateIncludeTree(enabled: Boolean)    { _settings.update { it.copy(includeTreeInContext = enabled) } }

    fun clearHistory() {
        viewModelScope.launch {
            messageDao.clearAll()
            _messages.value = emptyList()
            ctxBuf.clear()
        }
    }

    // ── Helpers ────────────────────────────────────────────────────────────────

    private suspend fun buildTreeContext(rootUri: Uri?): String {
        if (rootUri == null) return ""
        val root = indexer.indexProject(rootUri) ?: return ""
        return "## Project Tree\n${indexer.getTreeStructure(root)}"
    }

    private suspend fun addMessage(message: Message) {
        _messages.update { it + message }
        messageDao.insertMessage(message.toEntity(gson))
    }

    private fun updateMessageStatus(id: String, status: MessageStatus) {
        viewModelScope.launch {
            _messages.update { list ->
                list.map { msg ->
                    if (msg.id == id) {
                        val updated = msg.copy(status = status)
                        messageDao.updateMessage(updated.toEntity(gson))
                        updated
                    } else msg
                }
            }
        }
    }

    private fun Message.toEntity(gson: Gson) = MessageEntity(
        id            = id,
        sessionId     = activeProject.value?.activeSessionId ?: "default",
        text          = text,
        isUser        = isUser,
        diff          = diff,
        fileDiffsJson = fileDiffs?.let { gson.toJson(it) },
        status        = status.name,
        timestamp     = timestamp,
    )

    private fun MessageEntity.toMessage(gson: Gson, type: java.lang.reflect.Type): Message =
        Message(
            id        = id,
            text      = text,
            isUser    = isUser,
            diff      = diff,
            fileDiffs = fileDiffsJson?.let { gson.fromJson(it, type) },
            status    = MessageStatus.valueOf(status),
            timestamp = timestamp,
        )
}
