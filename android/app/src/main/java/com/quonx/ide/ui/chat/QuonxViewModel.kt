package com.quonx.ide.ui.chat

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.quonx.ide.engine.agents.CoderAgent
import com.quonx.ide.engine.agents.IndexerAgent
import com.quonx.ide.engine.agents.PlanAction
import com.quonx.ide.engine.agents.PlannerAgent
import com.quonx.ide.engine.context.RollingContextBuffer
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.engine.router.TaskComplexity
import com.quonx.ide.engine.storage.MessageDao
import com.quonx.ide.engine.storage.MessageEntity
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
) : ViewModel(), SettingsHost {

    private val gson    = Gson()
    private val planner = PlannerAgent(router)
    private val coder   = CoderAgent(router)
    private val ctxBuf  = RollingContextBuffer()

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
        }
    }

    // ── Core pipeline ─────────────────────────────────────────────────────────

    fun processQuonx(userPrompt: String) {
        viewModelScope.launch {
            _isProcessing.value = true
            _streamBuffer.value = ""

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

                // ── Phase 2: Indexer ──────────────────────────────────────────
                _agentPhase.value = AgentPhase.INDEXING
                val indexAgent   = IndexerAgent(appContext, indexer, router)
                val indexContext = if (rootUri != null) {
                    indexAgent.buildContext(rootUri, planSteps)
                } else ""

                val fullContext = ctxBuf.buildContext(
                    messages = _messages.value,
                    summary  = indexContext,
                )

                // ── Phase 3: Coder (streaming) ────────────────────────────────
                _agentPhase.value = AgentPhase.CODING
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
                val parsed = coder.parseOutput(rawOutput)

                if (parsed.fileDiffs.isEmpty() && parsed.shellCommands.isEmpty()) {
                    addMessage(Message(text = rawOutput.ifBlank { "No output from coder agent." }, isUser = false))
                } else {
                    if (parsed.fileDiffs.isNotEmpty()) {
                        addMessage(
                            Message(
                                text      = "Coder generated ${parsed.fileDiffs.size} file change(s). Review below:",
                                isUser    = false,
                                fileDiffs = parsed.fileDiffs,
                                status    = MessageStatus.PENDING,
                            )
                        )
                    }
                    parsed.shellCommands.forEach { cmd ->
                        _agentPhase.value = AgentPhase.APPLYING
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
    }

    fun updateRoutingStrategy(strategy: RoutingStrategy) {
        _settings.update { it.copy(routingStrategy = strategy) }
        router.strategy = strategy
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
