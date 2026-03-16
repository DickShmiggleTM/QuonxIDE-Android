package com.quonx.ide.ui.apklab

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSecondary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxTertiary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkLabScreen(
    viewModel: ApkLabViewModel,
    onBack: () -> Unit,
) {
    val state       by viewModel.state.collectAsState()
    val logState     = rememberLazyListState()

    var patchTarget  by remember { mutableStateOf("AndroidManifest.xml") }
    var patchRequest by remember { mutableStateOf("") }

    // Auto-scroll log to bottom
    LaunchedEffect(state.log.size) {
        if (state.log.isNotEmpty()) logState.animateScrollToItem(state.log.size - 1)
    }

    val apkPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? -> uri?.let { viewModel.loadApk(it) } }

    val outputPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri: Uri? -> uri?.let { viewModel.repackApk(it) } }

    Scaffold(
        containerColor = QuonxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "APK Lab",
                        style = MaterialTheme.typography.titleMedium,
                        color = QuonxTertiary,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back", tint = QuonxPrimary)
                    }
                },
                actions = {
                    if (state.workspace != null) {
                        IconButton(onClick = { outputPicker.launch("modified.apk") }) {
                            Icon(Icons.Default.Save, "Repack & Sign", tint = QuonxTertiary)
                        }
                        IconButton(onClick = viewModel::cleanup) {
                            Icon(Icons.Default.Delete, "Clear workspace", tint = QuonxError)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxBackground),
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {

            // ── Load APK ───────────────────────────────────────────────────────
            if (state.workspace == null) {
                ApkDropZone(
                    isProcessing = state.isProcessing,
                    onPick       = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                    modifier     = Modifier.fillMaxWidth().weight(1f),
                )
            } else {
                // ── AI Patch section ───────────────────────────────────────────
                AiPatchPanel(
                    patchTarget   = patchTarget,
                    patchRequest  = patchRequest,
                    isProcessing  = state.isProcessing,
                    pendingPatch  = state.pendingPatch,
                    onTargetChange   = { patchTarget = it },
                    onRequestChange  = { patchRequest = it },
                    onRequestPatch   = {
                        viewModel.aiPatchEntry(patchTarget, patchRequest)
                        patchRequest = ""
                    },
                    onApplyPatch    = viewModel::applyPendingPatch,
                    onRejectPatch   = viewModel::rejectPendingPatch,
                    modifier        = Modifier.fillMaxWidth(),
                )

                Spacer(Modifier.height(4.dp))

                // ── Entry list ─────────────────────────────────────────────────
                Text(
                    "${state.workspace!!.entries.size} entries  •  " +
                    "${state.workspace!!.dirtyEntries.size} patched",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                )
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(state.workspace!!.entries.keys.sorted()) { path ->
                        val isDirty = state.workspace!!.dirtyEntries.contains(path)
                        EntryRow(
                            path      = path,
                            isDirty   = isDirty,
                            onClick   = { patchTarget = path },
                        )
                    }
                }
            }

            // ── Operation log ──────────────────────────────────────────────────
            if (state.log.isNotEmpty()) {
                OperationLog(
                    lines    = state.log,
                    state    = logState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp),
                )
            }

            state.error?.let { err ->
                Text(
                    "⚠ $err",
                    style = MaterialTheme.typography.labelSmall,
                    color = QuonxError,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }

            state.result?.let { result ->
                Text(
                    "✓ Repacked to ${result.outputUri.lastPathSegment}  (${result.signedWith})",
                    style = MaterialTheme.typography.labelMedium,
                    color = QuonxTertiary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
    }
}

// ── Sub-composables ────────────────────────────────────────────────────────────

@Composable
private fun ApkDropZone(
    isProcessing: Boolean,
    onPick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(QuonxSurface)
            .border(1.dp, QuonxOutline, RoundedCornerShape(16.dp))
            .clickable(enabled = !isProcessing, onClick = onPick),
        contentAlignment = Alignment.Center,
    ) {
        if (isProcessing) {
            CircularProgressIndicator(color = QuonxPrimary, modifier = Modifier.size(40.dp))
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Default.FileOpen, null, tint = QuonxPrimary, modifier = Modifier.size(48.dp))
                Text(
                    "Tap to load an APK",
                    style = MaterialTheme.typography.titleSmall,
                    color = QuonxPrimary,
                )
                Text(
                    "The APK will be unpacked into a private scratch directory",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            }
        }
    }
}

@Composable
private fun AiPatchPanel(
    patchTarget: String,
    patchRequest: String,
    isProcessing: Boolean,
    pendingPatch: PendingPatch?,
    onTargetChange: (String) -> Unit,
    onRequestChange: (String) -> Unit,
    onRequestPatch: () -> Unit,
    onApplyPatch: () -> Unit,
    onRejectPatch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(QuonxSurface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "AI Patch",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = QuonxSecondary,
        )

        OutlinedTextField(
            value = patchTarget,
            onValueChange = onTargetChange,
            label = { Text("Entry path (e.g. AndroidManifest.xml)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = outlinedFieldColors(),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        )

        if (pendingPatch != null) {
            // Show diff preview
            Text(
                "Proposed patch for ${pendingPatch.entryPath}:",
                style = MaterialTheme.typography.labelSmall,
                color = QuonxPrimary,
            )
            Text(
                text = pendingPatch.proposedText.take(400) + if (pendingPatch.proposedText.length > 400) "\n…" else "",
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 10.sp,
                ),
                color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(QuonxBackground)
                    .padding(8.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onApplyPatch,
                    colors  = ButtonDefaults.buttonColors(containerColor = QuonxTertiary),
                ) {
                    Icon(Icons.Default.Check, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Apply patch")
                }
                OutlinedButton(onClick = onRejectPatch) {
                    Icon(Icons.Default.Close, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reject")
                }
            }
        } else {
            OutlinedTextField(
                value         = patchRequest,
                onValueChange = onRequestChange,
                placeholder   = { Text("e.g. Change versionName to 2.0, add INTERNET permission…") },
                maxLines      = 3,
                modifier      = Modifier.fillMaxWidth(),
                colors        = outlinedFieldColors(),
            )
            Button(
                onClick  = onRequestPatch,
                enabled  = patchRequest.isNotBlank() && !isProcessing,
                modifier = Modifier.fillMaxWidth(),
                colors   = ButtonDefaults.buttonColors(containerColor = QuonxSecondary),
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        color     = Color.White,
                        modifier  = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Icon(Icons.Default.Build, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Ask Agent to Patch")
            }
        }
    }
}

@Composable
private fun EntryRow(
    path: String,
    isDirty: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(if (isDirty) QuonxTertiary.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            path,
            style    = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color    = if (isDirty) QuonxTertiary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            modifier = Modifier.weight(1f),
        )
        if (isDirty) {
            Text(
                "patched",
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = QuonxTertiary,
            )
        }
    }
}

@Composable
private fun OperationLog(
    lines: List<String>,
    state: androidx.compose.foundation.lazy.LazyListState,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        state    = state,
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF0A1520))
            .padding(8.dp),
    ) {
        items(lines) { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 10.sp,
                    lineHeight = 15.sp,
                ),
                color = Color(0xFF7EFFF5),
            )
        }
    }
}

@Composable
private fun outlinedFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor    = QuonxPrimary,
    unfocusedBorderColor  = QuonxOutline,
    focusedContainerColor = QuonxBackground,
    unfocusedContainerColor = QuonxBackground,
    cursorColor           = QuonxPrimary,
)
