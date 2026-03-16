package com.quonx.ide.ui.apk

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.apk.ApkStage
import com.quonx.ide.ui.chat.QuonxUltraViewModel
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxCode
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import com.quonx.ide.ui.theme.QuonxWarning

/**
 * APK Lab Screen
 *
 * Provides the UI for the APK editing pipeline:
 *   1. Pick an APK file
 *   2. View its manifest and entry list
 *   3. Apply AI-generated patches
 *   4. Repack, sign, and install
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkLabScreen(
    viewModel: QuonxUltraViewModel,
    onBack: () -> Unit,
) {
    val apkState by viewModel.apkState.collectAsState()

    val apkPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { viewModel.loadApk(it) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.Science, null, tint = QuonxPrimary, modifier = Modifier.size(18.dp))
                        Text("APK Lab")
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxBackground),
            )
        },
        containerColor = QuonxBackground,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pick APK button
            OutlinedButton(
                onClick  = { apkPicker.launch("application/vnd.android.package-archive") },
                modifier = Modifier.fillMaxWidth(),
                colors   = ButtonDefaults.outlinedButtonColors(contentColor = QuonxPrimary),
            ) {
                Icon(Icons.Default.FolderOpen, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (apkState.apkName == null) "Open APK File" else "Change APK: ${apkState.apkName}")
            }

            // Stage indicator
            if (apkState.stage != ApkStage.DONE && apkState.stage != null) {
                StageIndicator(apkState.stage!!)
            }

            // Error
            apkState.error?.let {
                Text(
                    text  = "Error: $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = QuonxError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(QuonxError.copy(0.1f))
                        .padding(10.dp),
                )
            }

            // Manifest summary
            apkState.manifestSummary?.let { summary ->
                SectionCard(title = "Manifest") {
                    Text(
                        text  = summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize   = 10.sp,
                            lineHeight = 14.sp,
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // APK entries
            if (apkState.entries.isNotEmpty()) {
                SectionCard(title = "Contents (${apkState.entries.size})") {
                    LazyColumn(modifier = Modifier.height(200.dp)) {
                        items(apkState.entries) { entry ->
                            Text(
                                text  = entry,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize   = 10.sp,
                                ),
                                color = MaterialTheme.colorScheme.onSurface.copy(0.7f),
                                modifier = Modifier.padding(vertical = 1.dp),
                            )
                        }
                    }
                }
            }

            // Actions
            if (apkState.apkName != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick  = { viewModel.analyseApkWithAgent() },
                        modifier = Modifier.weight(1f),
                        colors   = ButtonDefaults.buttonColors(
                            containerColor = QuonxSurfaceVariant,
                            contentColor   = QuonxPrimary,
                        ),
                    ) {
                        Icon(Icons.Default.Android, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Analyse", style = MaterialTheme.typography.labelMedium)
                    }

                    Button(
                        onClick  = { viewModel.repackAndInstall() },
                        modifier = Modifier.weight(1f),
                        colors   = ButtonDefaults.buttonColors(
                            containerColor = QuonxTertiary,
                            contentColor   = Color(0xFF001A0D),
                        ),
                        enabled = apkState.stage == null || apkState.stage == ApkStage.DONE,
                    ) {
                        Icon(Icons.Default.Build, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Sign & Install", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun StageIndicator(stage: ApkStage) {
    val (label, color) = when (stage) {
        ApkStage.UNPACKING  -> "Unpacking APK…"  to QuonxWarning
        ApkStage.PATCHING   -> "Patching…"        to QuonxPrimary
        ApkStage.REPACKING  -> "Repacking…"       to QuonxWarning
        ApkStage.SIGNING    -> "Signing…"         to QuonxPrimary
        ApkStage.INSTALLING -> "Installing…"      to QuonxTertiary
        ApkStage.DONE       -> "Done"             to QuonxTertiary
        ApkStage.ERROR      -> "Error"            to QuonxError
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(0.1f))
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (stage != ApkStage.DONE && stage != ApkStage.ERROR) {
            CircularProgressIndicator(
                modifier    = Modifier.size(14.dp),
                color       = color,
                strokeWidth = 2.dp,
            )
        }
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(QuonxSurfaceVariant)
            .padding(12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = QuonxPrimary)
        Spacer(Modifier.height(6.dp))
        content()
    }
}
