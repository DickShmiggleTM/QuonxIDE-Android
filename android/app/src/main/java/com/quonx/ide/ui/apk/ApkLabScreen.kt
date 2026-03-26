package com.quonx.ide.ui.apk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Recycling
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.apk.ApkEntry
import com.quonx.ide.engine.apk.ApkEntryCategory
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxCode
import com.quonx.ide.ui.theme.QuonxOnSurface
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSecondary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import com.quonx.ide.ui.theme.QuonxWarning

/**
 * APK Lab – a reverse-engineering and modification workspace.
 *
 * Allows the user to:
 *   1. Open any APK from device storage
 *   2. Browse its entry list (manifest, dex, resources, …)
 *   3. Tap an entry to read its content
 *   4. Use "Ask Agent" to pre-fill the chat with a modification prompt
 *   5. Repackage + sign the modified APK
 *   6. Install the signed APK directly on the device
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkLabScreen(
    viewModel: QuonxViewModel,
    onOpenApkPicker: () -> Unit,
    onAskAgent: (String) -> Unit,
    onInstallApk: () -> Unit,
) {
    val entries        by viewModel.apkEntries.collectAsState()
    val activeEntry    by viewModel.activeApkEntry.collectAsState()
    val apkStatus      by viewModel.apkStatus.collectAsState()
    val isProcessing   by viewModel.isProcessing.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(QuonxBackground)
    ) {
        TopAppBar(
            title = {
                Text(
                    text = "APK Lab",
                    color = QuonxPrimary,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                )
            },
            actions = {
                IconButton(onClick = onOpenApkPicker) {
                    Icon(
                        imageVector = Icons.Default.FileOpen,
                        contentDescription = "Open APK",
                        tint = QuonxPrimary,
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxSurface),
        )

        if (apkStatus.isNotBlank()) {
            StatusBar(apkStatus)
        }

        when {
            entries.isEmpty() -> ApkLabEmptyState(onOpenApkPicker)
            activeEntry != null -> EntryDetailPane(
                path    = activeEntry!!.first,
                content = activeEntry!!.second,
                onClose = { viewModel.closeApkEntry() },
                onAskAgent = { onAskAgent("Modify ${activeEntry!!.first}: ") },
            )
            else -> EntryList(
                entries  = entries,
                onSelect = { viewModel.loadApkEntry(it.path) },
                onRepackage = {
                    viewModel.repackageAndSign()
                },
                onInstall = onInstallApk,
                isProcessing = isProcessing,
            )
        }
    }
}

// ── Composable sub-components ─────────────────────────────────────────────────

@Composable
private fun StatusBar(status: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(QuonxSurfaceVariant)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = status,
            color = QuonxWarning,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ApkLabEmptyState(onOpenApkPicker: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Android,
                contentDescription = null,
                tint = QuonxSecondary,
                modifier = Modifier.size(64.dp),
            )
            Text(
                text = "APK Lab",
                color = QuonxOnSurface,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Open an APK to inspect, modify,\nand re-sign it with the AI agent.",
                color = QuonxOnSurface.copy(alpha = 0.6f),
                fontSize = 14.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            Button(
                onClick = onOpenApkPicker,
                colors = ButtonDefaults.buttonColors(containerColor = QuonxSecondary),
            ) {
                Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Open APK", fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
private fun EntryList(
    entries: List<ApkEntry>,
    onSelect: (ApkEntry) -> Unit,
    onRepackage: () -> Unit,
    onInstall: () -> Unit,
    isProcessing: Boolean,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        // Summary header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(QuonxSurfaceVariant)
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${entries.size} entries",
                color = QuonxOnSurface.copy(alpha = 0.7f),
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onRepackage,
                    enabled = !isProcessing,
                    border = androidx.compose.foundation.BorderStroke(1.dp, QuonxSecondary),
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            color = QuonxSecondary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(Icons.Default.Recycling, contentDescription = null, modifier = Modifier.size(16.dp), tint = QuonxSecondary)
                    }
                    Spacer(Modifier.width(4.dp))
                    Text("Repackage", color = QuonxSecondary, fontSize = 12.sp)
                }
                OutlinedButton(
                    onClick = onInstall,
                    border = androidx.compose.foundation.BorderStroke(1.dp, QuonxTertiary),
                ) {
                    Icon(Icons.Default.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp), tint = QuonxTertiary)
                    Spacer(Modifier.width(4.dp))
                    Text("Install", color = QuonxTertiary, fontSize = 12.sp)
                }
            }
        }

        Divider(color = QuonxOutline)

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(entries) { entry ->
                ApkEntryCard(entry = entry, onClick = { onSelect(entry) })
            }
        }
    }
}

@Composable
private fun ApkEntryCard(entry: ApkEntry, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !entry.isDirectory, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = entry.category.icon(),
            contentDescription = null,
            tint = entry.category.tint(),
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.path,
                color = QuonxOnSurface,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!entry.isDirectory) {
                Text(
                    text = formatSize(entry.size),
                    color = QuonxOnSurface.copy(alpha = 0.5f),
                    fontSize = 10.sp,
                )
            }
        }
    }
    Divider(color = QuonxOutline.copy(alpha = 0.4f), modifier = Modifier.padding(start = 48.dp))
}

@Composable
private fun EntryDetailPane(
    path: String,
    content: String,
    onClose: () -> Unit,
    onAskAgent: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(QuonxSurfaceVariant)
                .padding(8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = path,
                color = QuonxPrimary,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Row {
                Button(
                    onClick = onAskAgent,
                    colors = ButtonDefaults.buttonColors(containerColor = QuonxSecondary),
                    modifier = Modifier.height(32.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                ) {
                    Text("Ask Agent", fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.width(4.dp))
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = QuonxOnSurface)
                }
            }
        }

        Divider(color = QuonxOutline)

        SelectionContainer {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(QuonxCode)
                    .padding(16.dp),
            ) {
                item {
                    Text(
                        text = content,
                        color = QuonxOnSurface,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 18.sp,
                    )
                }
            }
        }
    }
}

// ── Helpers ───────────────────────────────────────────────────────────────────

private fun formatSize(bytes: Long): String = when {
    bytes < 0     -> "unknown"
    bytes < 1024  -> "$bytes B"
    bytes < 1024 * 1024 -> "${"%.1f".format(bytes / 1024f)} KB"
    else          -> "${"%.1f".format(bytes / (1024f * 1024f))} MB"
}

@Composable
private fun ApkEntryCategory.icon(): ImageVector = when (this) {
    ApkEntryCategory.MANIFEST   -> Icons.Default.Description
    ApkEntryCategory.DEX        -> Icons.Default.Code
    ApkEntryCategory.RESOURCE   -> Icons.Default.FolderZip
    ApkEntryCategory.ASSET      -> Icons.Default.FolderZip
    ApkEntryCategory.NATIVE_LIB -> Icons.Default.Memory
    ApkEntryCategory.SIGNATURE  -> Icons.Default.Security
    ApkEntryCategory.XML        -> Icons.Default.Code
    ApkEntryCategory.OTHER      -> Icons.Default.Description
}

@Composable
private fun ApkEntryCategory.tint() = when (this) {
    ApkEntryCategory.MANIFEST   -> QuonxPrimary
    ApkEntryCategory.DEX        -> QuonxSecondary
    ApkEntryCategory.RESOURCE   -> QuonxWarning
    ApkEntryCategory.ASSET      -> QuonxTertiary
    ApkEntryCategory.NATIVE_LIB -> QuonxWarning
    ApkEntryCategory.SIGNATURE  -> QuonxOnSurface.copy(alpha = 0.6f)
    ApkEntryCategory.XML        -> QuonxPrimary.copy(alpha = 0.7f)
    ApkEntryCategory.OTHER      -> QuonxOnSurface.copy(alpha = 0.5f)
}
