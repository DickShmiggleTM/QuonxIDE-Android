package com.quonx.ide.ui.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.ui.apk.ApkLabScreen
import com.quonx.ide.ui.chat.components.AgentPhase

import com.quonx.ide.ui.chat.components.AgentStatusBadge
import com.quonx.ide.ui.chat.components.MessageBubble
import com.quonx.ide.ui.chat.components.ProjectTreePanel
import com.quonx.ide.ui.project.ProjectSwitcherPanel
import com.quonx.ide.ui.settings.SettingsScreen
import com.quonx.ide.ui.terminal.TerminalPanel
import com.quonx.ide.ui.terminal.TerminalViewModel
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxCode
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import kotlinx.coroutines.launch

/**
 * QuonxUltraChatScreen – Module 4: The Vibe UI
 *
 * Terminal-Chat hybrid layout:
 *  ┌──────────────────────────────────────────────────────┐
 *  │  TopBar: Logo | AgentBadge | Backend | Actions       │
 *  ├──────────────────────────────────────────────────────┤
 *  │                                                      │
 *  │                  Chat Messages                       │
 *  │                  (scrollable)                        │
 *  │                                                      │
 *  ├──────────────────────────────────────────────────────┤
 *  │  [Terminal Panel – collapsible]                      │
 *  ├──────────────────────────────────────────────────────┤
 *  │  Chat Input Bar                                      │
 *  └──────────────────────────────────────────────────────┘
 *
 * Navigation drawer:
 *  Left panel: Project Switcher + File Tree
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuonxUltraChatScreen(
    viewModel: QuonxUltraViewModel,
    terminalViewModel: TerminalViewModel,
) {
    val messages      by viewModel.messages.collectAsState()
    val isProcessing  by viewModel.isProcessing.collectAsState()
    val agentPhase    by viewModel.agentPhase.collectAsState()
    val streamBuffer  by viewModel.streamBuffer.collectAsState()
    val backendLabel  by viewModel.backendLabel.collectAsState()
    val activeProject by viewModel.activeProject.collectAsState()
    val projects      by viewModel.projects.collectAsState()
    val indexProgress by viewModel.indexingProgress.collectAsState()

    var inputText      by remember { mutableStateOf("") }
    var showSettings   by remember { mutableStateOf(false) }
    var showApkLab     by remember { mutableStateOf(false) }
    var terminalOpen   by remember { mutableStateOf(false) }

    val listState      = rememberLazyListState()
    val drawerState    = rememberDrawerState(DrawerValue.Closed)
    val scope          = rememberCoroutineScope()
    val snackbarState  = remember { SnackbarHostState() }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? -> uri?.let { viewModel.openProject(it) } }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }

    if (showSettings) {
        SettingsScreen(viewModel = viewModel, onBack = { showSettings = false })
        return
    }

    if (showApkLab) {
        ApkLabScreen(viewModel = viewModel, onBack = { showApkLab = false })
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(drawerContainerColor = QuonxSurface) {
                Column {
                    // Project switcher
                    ProjectSwitcherPanel(
                        projects       = projects,
                        activeProjectId = activeProject?.id,
                        onOpenProject  = { scope.launch { drawerState.close() }; folderPicker.launch(null) },
                        onSwitchProject = { viewModel.switchProject(it); scope.launch { drawerState.close() } },
                        onDeleteProject = { viewModel.deleteProject(it) },
                        modifier        = Modifier.weight(0.4f),
                    )
                    Divider(color = MaterialTheme.colorScheme.outline.copy(0.2f))
                    // File tree of active project
                    activeProject?.let { ctx ->
                        ProjectTreePanel(
                            rootNode    = null, // tree loaded lazily in ViewModel
                            modifier    = Modifier.weight(0.6f),
                            onFileClick = { node ->
                                scope.launch {
                                    drawerState.close()
                                    viewModel.processQuonx("Show me ${node.path}")
                                }
                            },
                        )
                    }
                }
            }
        },
    ) {
        Scaffold(
            containerColor = QuonxBackground,
            snackbarHost = {
                SnackbarHost(snackbarState) { data ->
                    Snackbar(data, containerColor = QuonxSurface, contentColor = MaterialTheme.colorScheme.onSurface)
                }
            },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Default.AutoAwesome, null, tint = QuonxPrimary, modifier = Modifier.size(16.dp))
                                Text("Quonx Ultra", style = MaterialTheme.typography.titleMedium, color = QuonxPrimary)
                            }
                            // Backend indicator
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Circle, null, tint = if (backendLabel.contains("Local")) QuonxTertiary else QuonxPrimary, modifier = Modifier.size(5.dp))
                                Text(backendLabel, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurface.copy(0.45f))
                                activeProject?.let {
                                    Text("· ${it.name}", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = MaterialTheme.colorScheme.onSurface.copy(0.35f))
                                }
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, null, tint = QuonxPrimary)
                        }
                    },
                    actions = {
                        AgentStatusBadge(phase = agentPhase, modifier = Modifier.padding(end = 2.dp))
                        IconButton(onClick = { terminalOpen = !terminalOpen }) {
                            Icon(Icons.Default.Terminal, null, tint = if (terminalOpen) QuonxTertiary else MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { showApkLab = true }) {
                            Icon(Icons.Default.Science, null, tint = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Default.FolderOpen, null, tint = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, null, tint = MaterialTheme.colorScheme.onSurface)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxBackground),
                )
            },
            bottomBar = {
                Column {
                    // Terminal panel (collapsible)
                    AnimatedVisibility(
                        visible = terminalOpen,
                        enter   = slideInVertically { it } + fadeIn(),
                        exit    = slideOutVertically { it } + fadeOut(),
                    ) {
                        TerminalPanel(
                            viewModel = terminalViewModel,
                            modifier  = Modifier
                                .fillMaxWidth()
                                .height(220.dp),
                        )
                    }

                    // Indexing progress bar
                    if (agentPhase == AgentPhase.INDEXING && indexProgress > 0f && indexProgress < 1f) {
                        LinearProgressIndicator(
                            progress     = indexProgress,
                            modifier     = Modifier.fillMaxWidth(),
                            color        = QuonxTertiary,
                            trackColor   = QuonxCode,
                            strokeCap    = StrokeCap.Round,
                        )
                    }

                    // Chat input bar
                    UltraChatInputBar(
                        value        = inputText,
                        isProcessing = isProcessing,
                        onValueChange = { inputText = it },
                        onSend = {
                            val text = inputText.trim()
                            if (text.isNotEmpty()) {
                                viewModel.processQuonx(text)
                                terminalViewModel.appendInfo("Prompt: $text")
                                inputText = ""
                            }
                        },
                        onClear = { viewModel.clearHistory() },
                    )
                }
            },
        ) { innerPadding ->
            Box(Modifier.fillMaxSize().padding(innerPadding)) {
                if (messages.isEmpty() && !isProcessing) {
                    UltraEmptyState(
                        modifier       = Modifier.align(Alignment.Center),
                        localAvailable = false,
                    )
                }

                LazyColumn(
                    state   = listState,
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(messages, key = { it.id }) { message ->
                        MessageBubble(
                            message   = message,
                            onApprove = { viewModel.applyChanges(it) },
                            onReject  = { viewModel.rejectChanges(it) },
                        )
                    }
                    // Streaming token display
                    if (streamBuffer.isNotEmpty()) {
                        item(key = "stream") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 2.dp)
                                    .clip(RoundedCornerShape(10.dp)).background(QuonxSurface).padding(10.dp),
                            ) {
                                Text(
                                    text  = streamBuffer.takeLast(400),
                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                                    color = MaterialTheme.colorScheme.onSurface.copy(0.65f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ── Sub-components ─────────────────────────────────────────────────────────────

@Composable
private fun UltraChatInputBar(
    value: String,
    isProcessing: Boolean,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(QuonxBackground)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .navigationBarsPadding()
            .imePadding(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Clear history
        IconButton(
            onClick  = onClear,
            modifier = Modifier.size(40.dp),
        ) {
            Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.onSurface.copy(0.3f), modifier = Modifier.size(18.dp))
        }

        OutlinedTextField(
            value         = value,
            onValueChange = onValueChange,
            placeholder   = {
                Text(
                    text  = "Describe a feature, ask a question, or type ! for shell…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(0.3f),
                )
            },
            modifier      = Modifier.weight(1f),
            shape         = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction      = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines        = 6,
            colors          = OutlinedTextFieldDefaults.colors(
                focusedBorderColor      = QuonxPrimary,
                unfocusedBorderColor    = QuonxOutline,
                focusedContainerColor   = QuonxSurface,
                unfocusedContainerColor = QuonxSurface,
                cursorColor             = QuonxPrimary,
            ),
        )

        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (isProcessing) QuonxSurface else QuonxPrimary)
                .clickable(enabled = !isProcessing) { onSend() },
            contentAlignment = Alignment.Center,
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier    = Modifier.size(22.dp),
                    color       = QuonxPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    Icons.Default.ArrowUpward,
                    contentDescription = "Send",
                    tint     = Color(0xFF001F29),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun UltraEmptyState(modifier: Modifier = Modifier, localAvailable: Boolean) {
    Column(
        modifier            = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.AutoAwesome, null, tint = QuonxPrimary, modifier = Modifier.size(32.dp))
        Text("Quonx Ultra", style = MaterialTheme.typography.headlineSmall, color = QuonxPrimary)
        Text(
            text  = if (localAvailable) "Local inference active" else "Cloud inference ready",
            style = MaterialTheme.typography.labelMedium,
            color = if (localAvailable) QuonxTertiary else MaterialTheme.colorScheme.onSurface.copy(0.4f),
        )
        Spacer(Modifier.height(4.dp))
        listOf(
            "Add dark mode to MainActivity",
            "Refactor NetworkModule to use dependency injection",
            "Open an APK and make it debuggable",
            "! ./gradlew assembleDebug",
        ).forEach { hint ->
            Text(
                text  = hint,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                color = MaterialTheme.colorScheme.onSurface.copy(0.25f),
            )
        }
    }
}
