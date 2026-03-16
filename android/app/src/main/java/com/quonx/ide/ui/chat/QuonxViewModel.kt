package com.quonx.ide.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.quonx.ide.engine.agents.CoderAgent
import com.quonx.ide.engine.agents.IndexerAgent
import com.quonx.ide.engine.agents.InspectorAgent
import com.quonx.ide.engine.agents.PlanAction
import com.quonx.ide.engine.agents.PlannerAgent
import com.quonx.ide.engine.context.RollingContextBuffer
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.patch.PatchEngine
import com.quonx.ide.engine.patch.PatchStatus
import com.quonx.ide.engine.rag.RagEngine
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.service.AgentForegroundService
import com.quonx.ide.engine.settings.SettingsRepository
import com.quonx.ide.engine.storage.MessageDao
import com.quonx.ide.engine.storage.MessageEntity
import com.quonx.ide.engine.storage.VectorEmbeddingDao
import com.quonx.ide.ui.chat.components.AgentPhase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class MessageStatus { PENDING, APPROVED, REJECTED, NONE }

data class Message(
    val id: String               = UUID.randomUUID().toString(),
    val text: String,
    val isUser: Boolean,
    val diff: String?            = null,
    val fileDiffs: List<FileDiff>? = null,
    val status: MessageStatus    = MessageStatus.NONE,
    val timestamp: Long          = System.currentTimeMillis(),
    val agentPhase: String       = "",
)

class QuonxViewModel(
    private val router: MultiAgentRouter,
    private val fileEngine: FileManagementEngine,
    private val indexer: CodebaseIndexer,
    private val messageDao: MessageDao,
    private val appContext: Context,
    private val embeddingDao: VectorEmbeddingDao? = null,
    private val settingsRepo: SettingsRepository = SettingsRepository(appContext),
) : ViewModel() {

    private val gson        = Gson()
    private val planner     = PlannerAgent(router)
    private val coder       = CoderAgent(router)
    private val inspector   = InspectorAgent(indexer, router)
    private val patchEngine = PatchEngine()
    private val ragEngine   = embeddingDao?.let { RagEngine(indexer, it, router) }
    private val ctxBuf      = RollingContextBuffer()

    private val sessionId get() = _projectRootUri.value?.toString() ?: "default"

    // ── Observable state ──────────────────────────────────────────────────────

    private val _messages = MutableStateFlow<List<Message>>(emptyList())
    val messages: StateFlow<List<Message>> = _messages.asStateFlow()

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing: StateFlow<Boolean> = _isProcessing.asStateFlow()

    private val _projectRootUri = MutableStateFlow<Uri?>(null)
    val projectRootUri: StateFlow<Uri?> = _projectRootUri.asStateFlow()

    private val _projectTree = MutableStateFlow<FileNode?>(null)
    val projectTree: StateFlow<FileNode?> = _projectTree.asStateFlow()

    private val _agentPhase = MutableStateFlow(AgentPhase.IDLE)
    val agentPhase: StateFlow<AgentPhase> = _agentPhase.asStateFlow()

    private val _streamBuffer = MutableStateFlow("")
    val streamBuffer: StateFlow<String> = _streamBuffer.asStateFlow()

    private val _settings = MutableStateFlow(QuonxSettings())
    val settings: StateFlow<QuonxSettings> = _settings.asStateFlow()

    init {
        viewModelScope.launch {
            messageDao.getAllMessages().collect { entities ->
                val type = object : TypeToken<List<FileDiff>>() {}.type
                _messages.value = entities.map { it.toMessage(gson, type) }
            }
        }
        // Load persisted settings and apply them on startup
        viewModelScope.launch {
            settingsRepo.settings.collect { persisted ->
                _settings.value = persisted
                router.strategy = persisted.routingStrategy
            }
        }
    }

    // ── Project management ────────────────────────────────────────────────────

    fun setProjectRoot(uri: Uri) {
        _projectRootUri.value = uri
        viewModelScope.launch {
            val rootNode = indexer.indexProject(uri)
            _projectTree.value = rootNode
            rootNode?.let {
                val tree = indexer.getTreeStructure(it)
                ctxBuf.updateDirectoryTree(tree)
            }
            // Kick off RAG indexing in background
            ragEngine?.let { rag ->
                _agentPhase.value = AgentPhase.INDEXING
                try { rag.indexProject(uri, sessionId) } catch (_: Exception) {}
                _agentPhase.value = AgentPhase.IDLE
            }
        }
    }

    // ── Core pipeline ─────────────────────────────────────────────────────────

    fun processQuonx(userPrompt: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            _streamBuffer.value = ""

            // Start foreground service to keep pipeline alive
            AgentForegroundService.start(appContext, userPrompt.take(60))

            addMessage(Message(text = userPrompt, isUser = true))

            try {
                // Shell shortcut
                if (userPrompt.startsWith("!") || userPrompt.startsWith("shell:")) {
                    val cmd    = userPrompt.removePrefix("!").removePrefix("shell:").trim()
                    val result = router.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                    addMessage(Message(text = "```\n$result\n```", isUser = false))
                    return@launch
                }

                val rootUri = _projectRootUri.value

                // ── Phase 1: Planner ──────────────────────────────────────────
                _agentPhase.value = AgentPhase.PLANNING
                val projectContext = buildProjectContext(rootUri)
                val planText  = planner.plan(userPrompt, projectContext)
                val planSteps = planner.parsePlan(planText)

                addMessage(
                    Message(
                        text       = "**Architex Plan**\n\n$planText",
                        isUser     = false,
                        agentPhase = "PLANNING",
                    )
                )

                // Handle EXPLAIN-only responses (no file changes needed)
                if (planSteps.all { it.action == PlanAction.EXPLAIN }) {
                    val explanation = router.routeTask(userPrompt, TaskComplexity.SIMPLE)
                    addMessage(Message(text = explanation, isUser = false))
                    return@launch
                }

                // ── Phase 2: Indexer + RAG ────────────────────────────────────
                _agentPhase.value = AgentPhase.INDEXING
                AgentForegroundService.updateStatus(appContext, "Indexing codebase…", "INDEXING")
                val indexAgent   = IndexerAgent(appContext, indexer, router)
                val indexContext = if (rootUri != null) {
                    indexAgent.buildContext(rootUri, planSteps)
                } else ""

                // RAG: retrieve semantically similar chunks for additional context
                val ragContext = if (rootUri != null && ragEngine != null) {
                    ragEngine.retrieve(userPrompt, sessionId)
                } else ""

                val fullContext = ctxBuf.buildContext(
                    messages = _messages.value,
                    summary  = buildString {
                        if (indexContext.isNotBlank()) append(indexContext)
                        if (ragContext.isNotBlank()) { appendLine(); append(ragContext) }
                    },
                )

                // ── Phase 3: Coder (streaming) ────────────────────────────────
                _agentPhase.value = AgentPhase.CODING
                AgentForegroundService.updateStatus(appContext, "Generating code…", "CODING")
                val rawOutput = buildString {
                    coder.implementStream(
                        plan       = planText,
                        context    = fullContext,
                        userPrompt = userPrompt,
                    ) { chunk ->
                        append(chunk)
                        _streamBuffer.update { it + chunk }
                    }
                }

                _streamBuffer.value = ""

                // ── Phase 4: Parse & present diffs ────────────────────────────
                // Try PatchEngine search_replace blocks first (token-efficient path)
                val patchResults = if (rawOutput.contains("<search_replace") && rootUri != null) {
                    val fileCache = planSteps
                        .filter { it.action != PlanAction.EXPLAIN && it.action != PlanAction.RUN_SHELL }
                        .mapNotNull { step ->
                            val content = indexer.readFileContent(rootUri, step.target)
                            content?.let { step.target to it }
                        }.toMap()
                    patchEngine.parseAndApplyAll(rawOutput, fileCache)
                } else emptyList()

                val successfulPatches = patchResults.filter { it.status == PatchStatus.SUCCESS }
                val fallbackNeeded    = patchResults.filter { it.status == PatchStatus.SEARCH_NOT_FOUND }

                // Convert successful patches to FileDiffs
                val patchDiffs = successfulPatches.mapNotNull { r ->
                    r.patchedContent?.let { FileDiff(com.quonx.ide.engine.file.Operation.UPDATE, r.path, it) }
                }

                // Full-rewrite diffs from CoderAgent for files that couldn't be patched
                val fullDiffs = if (fallbackNeeded.isNotEmpty() || patchResults.isEmpty()) {
                    coder.parseOutput(rawOutput).fileDiffs
                } else emptyList()

                val allDiffs = patchDiffs + fullDiffs
                val parsed   = coder.parseOutput(rawOutput)

                if (allDiffs.isEmpty() && parsed.shellCommands.isEmpty()) {
                    addMessage(Message(text = rawOutput.ifBlank { "No output from coder agent." }, isUser = false))
                } else {
                    if (allDiffs.isNotEmpty()) {
                        val patchNote = if (patchDiffs.isNotEmpty())
                            " (${patchDiffs.size} via search-replace, ${fullDiffs.size} full rewrite)" else ""
                        addMessage(
                            Message(
                                text      = "Coder generated ${allDiffs.size} file change(s)$patchNote. Review below:",
                                isUser    = false,
                                fileDiffs = allDiffs,
                                status    = MessageStatus.PENDING,
                            )
                        )
                    }
                    parsed.shellCommands.forEach { cmd ->
                        _agentPhase.value = AgentPhase.APPLYING
                        AgentForegroundService.updateStatus(appContext, "Running: ${cmd.take(40)}", "APPLYING")
                        val result = router.routeTask(cmd, TaskComplexity.SHELL_COMMAND)
                        addMessage(Message(text = "```shell\n$ $cmd\n$result\n```", isUser = false))
                    }
                }

            } catch (e: Exception) {
                addMessage(Message(text = "Error: ${e.message}", isUser = false))
                _agentPhase.value = AgentPhase.ERROR
            } finally {
                _isProcessing.value = false
                _agentPhase.value   = AgentPhase.IDLE
                AgentForegroundService.stop(appContext)
            }
        }
    }

    // ── Diff application ──────────────────────────────────────────────────────

    fun applyChanges(messageId: String) {
        val rootUri = _projectRootUri.value ?: run {
            viewModelScope.launch {
                addMessage(Message(text = "No project folder open. Tap the folder icon to select one.", isUser = false))
            }
            return
        }
        val message = _messages.value.find { it.id == messageId } ?: return
        val diffs   = message.fileDiffs ?: return

        viewModelScope.launch {
            _agentPhase.value = AgentPhase.APPLYING
            try {
                diffs.forEach { fileEngine.applyDiff(rootUri, it) }
                updateMessageStatus(messageId, MessageStatus.APPROVED)
                addMessage(Message(text = "${diffs.size} file(s) written successfully.", isUser = false))
                val rootNode = indexer.indexProject(rootUri)
                _projectTree.value = rootNode
                rootNode?.let { ctxBuf.updateDirectoryTree(indexer.getTreeStructure(it)) }

                // ── Inspector: background lint on changed files ────────────────
                val changedPaths = diffs
                    .filter { it.operation != com.quonx.ide.engine.file.Operation.DELETE }
                    .map { it.path }
                if (changedPaths.isNotEmpty()) {
                    val findings = buildString {
                        inspector.inspectFiles(rootUri, changedPaths).collect { result ->
                            if (result.findings.isNotEmpty()) {
                                appendLine("**Inspector** – `${result.filePath}` ${result.summary}")
                                result.findings.take(3).forEach { f ->
                                    appendLine("  • [${f.severity.name}] ${f.message}")
                                }
                            }
                        }
                    }
                    if (findings.isNotBlank()) {
                        addMessage(Message(text = findings.trim(), isUser = false, agentPhase = "INSPECTOR"))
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

    // ── Settings management ───────────────────────────────────────────────────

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
        persistSettings()
    }

    fun updateRoutingStrategy(strategy: RoutingStrategy) {
        _settings.update { it.copy(routingStrategy = strategy) }
        router.strategy = strategy
        persistSettings()
    }

    fun updateOllamaUrl(url: String)           { _settings.update { it.copy(ollamaUrl = url) };           persistSettings() }
    fun updateOllamaModel(model: String)       { _settings.update { it.copy(ollamaModel = model) };       persistSettings() }
    fun updateLlamaModelPath(path: String)     { _settings.update { it.copy(llamaModelPath = path) };     persistSettings() }
    fun updateRollingContext(enabled: Boolean) { _settings.update { it.copy(rollingContextEnabled = enabled) }; persistSettings() }
    fun updateIncludeTree(enabled: Boolean)    { _settings.update { it.copy(includeTreeInContext = enabled) };  persistSettings() }

    private fun persistSettings() {
        viewModelScope.launch { settingsRepo.saveSettings(_settings.value) }
    }

    fun clearHistory() {
        viewModelScope.launch {
            messageDao.clearAll()
            _messages.value = emptyList()
            ctxBuf.clear()
        }
    }

    // ── Private helpers ───────────────────────────────────────────────────────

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

    private suspend fun buildProjectContext(rootUri: Uri?): String {
        if (rootUri == null) return "(no project open)"
        val rootNode = indexer.indexProject(rootUri) ?: return "(could not index project)"
        return indexer.getTreeStructure(rootNode)
    }

    // ── Entity conversion ─────────────────────────────────────────────────────

    private fun Message.toEntity(gson: Gson) = MessageEntity(
        id            = id,
        sessionId     = "default",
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
