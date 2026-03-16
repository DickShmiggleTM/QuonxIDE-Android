package com.quonx.ide.ui.vibe

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.bridge.InferenceBackend
import com.quonx.ide.engine.bridge.InferenceRouter
import com.quonx.ide.engine.indexer.FileNode
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.ui.chat.Message
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.chat.components.AgentPhase
import com.quonx.ide.ui.chat.components.AgentStatusBadge
import com.quonx.ide.ui.chat.components.MessageBubble
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSecondary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import com.quonx.ide.ui.theme.QuonxWarning
import kotlinx.coroutines.launch

/**
 * VibeIdeScreen  –  Module 4: The Vibe UI
 *
 * A "Terminal-Chat" hybrid IDE layout with:
 *
 *   Landscape / tablet:
 *     ┌──────────────┬────────────────────────────────┐
 *     │  File Tree   │  Agentic Chat  │  Terminal Log │
 *     │  (resizable) │  (primary)     │  (collapsible)│
 *     └──────────────┴────────────────────────────────┘
 *
 *   Portrait:
 *     ┌───────────────────────────────────────────────┐
 *     │         Tab Bar: [Chat] [Files] [Terminal]    │
 *     ├───────────────────────────────────────────────┤
 *     │         Active panel content                  │
 *     └───────────────────────────────────────────────┘
 *
 * Features:
 *  - File tree is always visible in landscape (left panel, drag-resizable)
 *  - Terminal pane shows live shell output and stream buffer
 *  - Backend indicator chip (llama.cpp / Termux / Cloud)
 *  - Project switcher in top bar
 *  - APK Lab navigation button
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VibeIdeScreen(
    viewModel: QuonxViewModel,
    projectManager: ProjectManager,
    inferenceRouter: InferenceRouter,
    onOpenApkLab: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val messages        by viewModel.messages.collectAsState()
    val isProcessing    by viewModel.isProcessing.collectAsState()
    val agentPhase      by viewModel.agentPhase.collectAsState()
    val projectTree     by viewModel.projectTree.collectAsState()
    val streamBuffer    by viewModel.streamBuffer.collectAsState()
    val activeProject   by projectManager.activeProject.collectAsState()
    val activeBackend   by inferenceRouter.activeBackend.collectAsState()

    val configuration  = LocalConfiguration.current
    val isLandscape    = configuration.screenWidthDp > 600

    var inputText      by remember { mutableStateOf("") }
    var activeTab      by remember { mutableStateOf(VibeTab.CHAT) }
    var treeWidth      by remember { mutableFloatStateOf(220f) }  // dp
    var showTerminal   by remember { mutableStateOf(true) }
    var terminalLines  by remember { mutableStateOf(listOf<String>()) }

    val listState       = rememberLazyListState()
    val scope           = rememberCoroutineScope()

    // SAF folder picker
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { picked ->
            scope.launch {
                val id = projectManager.addProject(picked)
                projectManager.activateProject(id)
                viewModel.setProjectRoot(picked)
            }
        }
    }

    // Auto-scroll chat
    LaunchedEffect(messages.size, streamBuffer) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.size - 1)
    }

    // Mirror stream buffer into terminal lines
    LaunchedEffect(streamBuffer) {
        if (streamBuffer.isNotEmpty()) {
            terminalLines = (terminalLines + streamBuffer.lines().takeLast(20)).takeLast(200)
        }
    }

    Scaffold(
        containerColor = QuonxBackground,
        topBar = {
            VibeTopBar(
                projectName    = activeProject?.name ?: "No project",
                agentPhase     = agentPhase,
                activeBackend  = activeBackend,
                backendLabel   = inferenceRouter.backendLabel,
                isLandscape    = isLandscape,
                showTerminal   = showTerminal,
                onToggleTerminal = { showTerminal = !showTerminal },
                onOpenFolder   = { folderPicker.launch(null) },
                onOpenApkLab   = onOpenApkLab,
                onOpenSettings = onOpenSettings,
            )
        },
        bottomBar = {
            if (!isLandscape && activeTab != VibeTab.CHAT) return@Scaffold
            VibeInputBar(
                value        = inputText,
                isProcessing = isProcessing,
                onValueChange = { inputText = it },
                onSend = {
                    val text = inputText.trim()
                    if (text.isNotEmpty()) {
                        viewModel.processQuonx(text)
                        terminalLines = terminalLines + "> $text"
                        inputText = ""
                    }
                },
            )
        },
    ) { innerPadding ->
        if (isLandscape) {
            // ── Landscape: 3-column split layout ──────────────────────────────
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                // Left: File Tree (drag-resizable)
                FileTreePanel(
                    tree      = projectTree,
                    width     = treeWidth,
                    onResize  = { delta -> treeWidth = (treeWidth + delta).coerceIn(120f, 380f) },
                    onFileClick = { node ->
                        viewModel.processQuonx("Show contents of ${node.path}")
                    },
                )

                VerticalDivider()

                // Center: Agentic Chat
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ChatPanel(
                        messages     = messages,
                        streamBuffer = streamBuffer,
                        listState    = listState,
                        isProcessing = isProcessing,
                        onApprove    = { viewModel.applyChanges(it) },
                        onReject     = { viewModel.rejectChanges(it) },
                        modifier     = Modifier.weight(1f),
                    )
                }

                // Right: Terminal (collapsible)
                AnimatedVisibility(
                    visible = showTerminal,
                    enter   = expandHorizontally(tween(200)),
                    exit    = shrinkHorizontally(tween(200)),
                ) {
                    TerminalPanel(
                        lines    = terminalLines,
                        modifier = Modifier.width(240.dp).fillMaxHeight(),
                    )
                }
            }
        } else {
            // ── Portrait: Tab layout ───────────────────────────────────────────
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                VibeTabBar(
                    activeTab = activeTab,
                    onTabChange = { activeTab = it },
                    modifier = Modifier.fillMaxWidth(),
                )

                when (activeTab) {
                    VibeTab.CHAT -> ChatPanel(
                        messages     = messages,
                        streamBuffer = streamBuffer,
                        listState    = listState,
                        isProcessing = isProcessing,
                        onApprove    = { viewModel.applyChanges(it) },
                        onReject     = { viewModel.rejectChanges(it) },
                        modifier     = Modifier.weight(1f),
                    )
                    VibeTab.FILES -> FileTreePanel(
                        tree      = projectTree,
                        width     = configuration.screenWidthDp.toFloat(),
                        onResize  = {},
                        onFileClick = { node ->
                            viewModel.processQuonx("Show contents of ${node.path}")
                            activeTab = VibeTab.CHAT
                        },
                        modifier  = Modifier.weight(1f).fillMaxWidth(),
                    )
                    VibeTab.TERMINAL -> TerminalPanel(
                        lines    = terminalLines,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

// ── Top Bar ────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VibeTopBar(
    projectName: String,
    agentPhase: AgentPhase,
    activeBackend: InferenceBackend,
    backendLabel: String,
    isLandscape: Boolean,
    showTerminal: Boolean,
    onToggleTerminal: () -> Unit,
    onOpenFolder: () -> Unit,
    onOpenApkLab: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    TopAppBar(
        title = {
            Column {
                Text(
                    "Quonx Ultra IDE",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = QuonxPrimary,
                )
                Text(
                    projectName,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                )
            }
        },
        actions = {
            // Backend chip
            BackendChip(
                backend = activeBackend,
                label   = backendLabel,
                modifier = Modifier.padding(end = 4.dp),
            )

            AgentStatusBadge(phase = agentPhase, modifier = Modifier.padding(end = 4.dp))

            if (isLandscape) {
                IconButton(onClick = onToggleTerminal) {
                    Icon(
                        if (showTerminal) Icons.Default.Close else Icons.Default.Terminal,
                        contentDescription = "Toggle terminal",
                        tint = if (showTerminal) QuonxTertiary else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            IconButton(onClick = onOpenFolder) {
                Icon(Icons.Default.FolderOpen, "Open project", tint = MaterialTheme.colorScheme.onSurface)
            }
            IconButton(onClick = onOpenApkLab) {
                Icon(Icons.Default.Build, "APK Lab", tint = QuonxWarning)
            }
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Default.Settings, "Settings", tint = MaterialTheme.colorScheme.onSurface)
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxBackground),
    )
}

@Composable
private fun BackendChip(
    backend: InferenceBackend,
    label: String,
    modifier: Modifier = Modifier,
) {
    val color = when (backend) {
        InferenceBackend.LLAMA_JNI   -> QuonxTertiary
        InferenceBackend.TERMUX_REST -> QuonxWarning
        InferenceBackend.CLOUD       -> QuonxSecondary
        InferenceBackend.UNINITIALIZED -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .border(1.dp, color.copy(alpha = 0.4f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = color,
        )
    }
}

// ── Tab Bar (portrait) ─────────────────────────────────────────────────────────

enum class VibeTab { CHAT, FILES, TERMINAL }

@Composable
private fun VibeTabBar(
    activeTab: VibeTab,
    onTabChange: (VibeTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(QuonxSurface)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        listOf(
            VibeTab.CHAT     to Icons.Default.Code,
            VibeTab.FILES    to Icons.Default.FolderOpen,
            VibeTab.TERMINAL to Icons.Default.Terminal,
        ).forEach { (tab, icon) ->
            val isActive = tab == activeTab
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clickable { onTabChange(tab) }
                    .padding(horizontal = 24.dp, vertical = 6.dp),
            ) {
                Icon(
                    icon,
                    contentDescription = tab.name,
                    tint     = if (isActive) QuonxPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    tab.name.lowercase().replaceFirstChar { it.uppercaseChar() },
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = if (isActive) QuonxPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        }
    }
    Divider(color = QuonxOutline, thickness = 1.dp)
}

// ── File Tree Panel ────────────────────────────────────────────────────────────

@Composable
private fun FileTreePanel(
    tree: FileNode?,
    width: Float,
    onResize: (Float) -> Unit,
    onFileClick: (FileNode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val treeList = remember(tree) { tree?.let { flattenTree(it) } ?: emptyList() }

    Box(
        modifier = modifier
            .then(if (width < 9999f) Modifier.width(width.dp) else Modifier)
            .fillMaxHeight()
            .background(QuonxSurface)
            .pointerInput(Unit) {
                detectHorizontalDragGestures { _, dragAmount ->
                    onResize(dragAmount / density)
                }
            },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                "FILES",
                style    = MaterialTheme.typography.labelSmall.copy(
                    fontSize     = 9.sp,
                    fontWeight   = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                ),
                color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
            Divider(color = QuonxOutline)
            if (tree == null) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "No project open",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(treeList) { (node, depth) ->
                        FileTreeRow(
                            node    = node,
                            depth   = depth,
                            onClick = { onFileClick(node) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FileTreeRow(node: FileNode, depth: Int, onClick: () -> Unit) {
    val isDir  = node.isDirectory
    val indent = (depth * 12).dp
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isDir, onClick = onClick)
            .padding(start = indent + 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            if (isDir) "▸" else "·",
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
            color = if (isDir) QuonxPrimary else QuonxOutline,
        )
        Text(
            node.name,
            style    = MaterialTheme.typography.labelSmall.copy(
                fontFamily = FontFamily.Monospace,
                fontSize   = 11.sp,
            ),
            color    = if (isDir) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                       else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
            maxLines = 1,
        )
    }
}

private fun flattenTree(node: FileNode, depth: Int = 0): List<Pair<FileNode, Int>> {
    val list = mutableListOf(node to depth)
    node.children.forEach { child -> list += flattenTree(child, depth + 1) }
    return list
}

// ── Chat Panel ─────────────────────────────────────────────────────────────────

@Composable
private fun ChatPanel(
    messages: List<Message>,
    streamBuffer: String,
    listState: androidx.compose.foundation.lazy.LazyListState,
    isProcessing: Boolean,
    onApprove: (String) -> Unit,
    onReject: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.background(QuonxBackground)) {
        if (messages.isEmpty() && !isProcessing) {
            VibeChatEmptyState(modifier = Modifier.align(Alignment.Center))
        }
        LazyColumn(
            state   = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(message = msg, onApprove = onApprove, onReject = onReject)
            }
            if (streamBuffer.isNotEmpty()) {
                item(key = "stream") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 40.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(QuonxSurface)
                            .padding(12.dp),
                    ) {
                        Text(
                            text  = streamBuffer.takeLast(400),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                lineHeight = 18.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VibeChatEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "Quonx Ultra IDE",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = QuonxPrimary,
        )
        Text(
            "Describe what you want to build.\nThe Architex pipeline will plan, index, and code it.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        listOf(
            "Build a Room database for a todo app",
            "Add Hilt DI to MainActivity",
            "Patch the versionName in my APK",
            "! ./gradlew assembleDebug",
        ).forEach { hint ->
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(QuonxSurface)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    hint,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontSize   = 10.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        }
    }
}

// ── Terminal Panel ─────────────────────────────────────────────────────────────

@Composable
private fun TerminalPanel(
    lines: List<String>,
    modifier: Modifier = Modifier,
) {
    val termState = rememberLazyListState()
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) termState.animateScrollToItem(lines.size - 1)
    }
    Column(
        modifier = modifier
            .background(Color(0xFF050C14))
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(QuonxSurfaceVariant)
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Terminal,
                contentDescription = null,
                tint     = QuonxTertiary,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                "TERMINAL",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize     = 9.sp,
                    fontWeight   = FontWeight.Bold,
                    letterSpacing = 1.5.sp,
                ),
                color = QuonxTertiary.copy(alpha = 0.7f),
            )
        }
        Divider(color = QuonxOutline, thickness = 1.dp)
        if (lines.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(12.dp),
                contentAlignment = Alignment.TopStart,
            ) {
                Text(
                    "$ _",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = Color(0xFF4A9F7E).copy(alpha = 0.5f),
                )
            }
        } else {
            LazyColumn(
                state    = termState,
                modifier = Modifier.fillMaxSize().padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                items(lines) { line ->
                    Text(
                        line,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize   = 10.sp,
                            lineHeight = 14.sp,
                        ),
                        color = when {
                            line.startsWith("Error") || line.startsWith("⚠") -> Color(0xFFEF4444)
                            line.startsWith(">")                              -> Color(0xFF00E5FF)
                            line.startsWith("[")                              -> Color(0xFFF59E0B)
                            else                                              -> Color(0xFF7EFFF5)
                        },
                    )
                }
            }
        }
    }
}

// ── Input Bar ──────────────────────────────────────────────────────────────────

@Composable
private fun VibeInputBar(
    value: String,
    isProcessing: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(QuonxBackground)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .navigationBarsPadding()
            .imePadding(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value         = value,
            onValueChange = onValueChange,
            placeholder   = {
                Text(
                    "Vibe a feature, or ! for shell…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                )
            },
            modifier      = Modifier.weight(1f),
            shape         = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction      = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines = 6,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor      = QuonxPrimary,
                unfocusedBorderColor    = QuonxOutline,
                focusedContainerColor   = QuonxSurface,
                unfocusedContainerColor = QuonxSurface,
                cursorColor             = QuonxPrimary,
            ),
        )
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isProcessing) QuonxSurface else QuonxPrimary)
                .clickable(enabled = !isProcessing && value.isNotEmpty()) { onSend() },
            contentAlignment = Alignment.Center,
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier    = Modifier.size(24.dp),
                    color       = QuonxPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Default.ArrowUpward,
                    contentDescription = "Send",
                    tint     = Color(0xFF001F29),
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

// ── Vertical divider helper ────────────────────────────────────────────────────

@Composable
private fun VerticalDivider() {
    Box(
        modifier = Modifier
            .width(1.dp)
            .fillMaxHeight()
            .background(QuonxOutline),
    )
}
