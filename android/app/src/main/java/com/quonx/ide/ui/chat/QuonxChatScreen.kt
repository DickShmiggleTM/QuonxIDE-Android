package com.quonx.ide.ui.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.ui.chat.components.AgentPhase
import com.quonx.ide.ui.chat.components.AgentStatusBadge
import com.quonx.ide.ui.chat.components.MessageBubble
import com.quonx.ide.ui.chat.components.ProjectTreePanel
import com.quonx.ide.ui.settings.SettingsScreen
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuonxChatScreen(viewModel: QuonxViewModel) {

    val messages      by viewModel.messages.collectAsState()
    val isProcessing  by viewModel.isProcessing.collectAsState()
    val agentPhase    by viewModel.agentPhase.collectAsState()
    val projectUri    by viewModel.projectRootUri.collectAsState()
    val projectTree   by viewModel.projectTree.collectAsState()
    val streamBuffer  by viewModel.streamBuffer.collectAsState()

    var inputText     by remember { mutableStateOf("") }
    var showSettings  by remember { mutableStateOf(false) }

    val listState      = rememberLazyListState()
    val drawerState    = rememberDrawerState(DrawerValue.Closed)
    val scope          = rememberCoroutineScope()
    val snackbarState  = remember { SnackbarHostState() }

    // SAF folder picker
    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { viewModel.setProjectRoot(it) }
    }

    // Auto-scroll to bottom on new messages
    LaunchedEffect(messages.size, streamBuffer) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    if (showSettings) {
        SettingsScreen(viewModel = viewModel, onBack = { showSettings = false })
        return
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = QuonxSurface,
            ) {
                ProjectTreePanel(
                    rootNode    = projectTree,
                    onFileClick = { node ->
                        scope.launch {
                            drawerState.close()
                            viewModel.processQuonx("Show me the contents of ${node.path}")
                        }
                    },
                )
            }
        },
    ) {
        Scaffold(
            containerColor = QuonxBackground,
            snackbarHost   = {
                SnackbarHost(snackbarState) { data ->
                    Snackbar(
                        snackbarData    = data,
                        containerColor  = QuonxSurface,
                        contentColor    = MaterialTheme.colorScheme.onSurface,
                    )
                }
            },
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text  = "Quonx IDE",
                                style = MaterialTheme.typography.titleMedium,
                                color = QuonxPrimary,
                            )
                            if (projectUri != null) {
                                Text(
                                    text  = projectUri!!.lastPathSegment ?: "project",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "File tree", tint = QuonxPrimary)
                        }
                    },
                    actions = {
                        // Agent phase badge
                        AgentStatusBadge(phase = agentPhase, modifier = Modifier.padding(end = 4.dp))

                        IconButton(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Default.FolderOpen, contentDescription = "Open project", tint = MaterialTheme.colorScheme.onSurface)
                        }
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxBackground),
                )
            },
            bottomBar = {
                ChatInputBar(
                    value       = inputText,
                    isProcessing = isProcessing,
                    onValueChange = { inputText = it },
                    onSend = {
                        val text = inputText.trim()
                        if (text.isNotEmpty()) {
                            viewModel.processQuonx(text)
                            inputText = ""
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (messages.isEmpty() && !isProcessing) {
                    EmptyState(modifier = Modifier.align(Alignment.Center))
                }

                LazyColumn(
                    state       = listState,
                    modifier    = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(messages, key = { it.id }) { message ->
                        MessageBubble(
                            message   = message,
                            onApprove = { viewModel.applyChanges(it) },
                            onReject  = { viewModel.rejectChanges(it) },
                        )
                    }

                    // Live streaming indicator
                    if (streamBuffer.isNotEmpty()) {
                        item(key = "stream") {
                            StreamingIndicator(text = streamBuffer)
                        }
                    }
                }
            }
        }
    }
}

// ── Sub-components ─────────────────────────────────────────────────────────────

@Composable
private fun ChatInputBar(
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
                    text  = "Describe what to build…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                )
            },
            modifier      = Modifier.weight(1f),
            shape         = RoundedCornerShape(16.dp),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Sentences,
                imeAction      = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            maxLines      = 6,
            colors        = OutlinedTextFieldDefaults.colors(
                focusedBorderColor   = QuonxPrimary,
                unfocusedBorderColor = QuonxOutline,
                focusedContainerColor   = QuonxSurface,
                unfocusedContainerColor = QuonxSurface,
                cursorColor          = QuonxPrimary,
            ),
        )

        // Send / loading button
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(if (isProcessing) QuonxSurface else QuonxPrimary)
                .clickable(enabled = !isProcessing || value.isNotEmpty()) {
                    if (!isProcessing) onSend()
                },
            contentAlignment = Alignment.Center,
        ) {
            if (isProcessing) {
                CircularProgressIndicator(
                    modifier  = Modifier.size(24.dp),
                    color     = QuonxPrimary,
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Default.ArrowUpward,
                    contentDescription = "Send",
                    tint        = Color(0xFF001F29),
                    modifier    = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun StreamingIndicator(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(QuonxSurface)
            .padding(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text  = text.takeLast(600),
            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
        )
    }
}

@Composable
private fun EmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text  = "Quonx IDE",
            style = MaterialTheme.typography.headlineSmall,
            color = QuonxPrimary,
        )
        Text(
            text  = "Describe your project goal to start\nagentic vibe coding",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.size(8.dp))
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                "Build a REST API client in Kotlin",
                "Add a dark mode toggle to MainActivity",
                "! ./gradlew build",
            ).forEach { hint ->
                Text(
                    text     = hint,
                    style    = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                )
            }
        }
    }
}
