package com.quonx.ide.ui.project

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.storage.ProjectEntity
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxOnSurface
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSecondary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Multi-project switcher screen.
 *
 * Displays all saved workspaces in a list.  The user can:
 *   • Tap a project to switch to it (loads its SAF URI + re-indexes)
 *   • Long-press to delete a project (files on disk are untouched)
 *   • Tap the FAB to add a new folder via the SAF tree picker
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectSwitcherScreen(
    viewModel: QuonxViewModel,
    onPickFolder: () -> Unit,
) {
    val projects       by viewModel.allProjects.collectAsState()
    val currentUri     by viewModel.projectRootUri.collectAsState()
    var deleteTarget   by remember { mutableStateOf<ProjectEntity?>(null) }

    Scaffold(
        containerColor = QuonxBackground,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Projects",
                        color = QuonxPrimary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = QuonxSurface),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onPickFolder,
                containerColor = QuonxSecondary,
                shape = CircleShape,
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add project", tint = androidx.compose.ui.graphics.Color.White)
            }
        },
    ) { padding ->
        if (projects.isEmpty()) {
            EmptyProjectState(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                onAddProject = onPickFolder,
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(projects, key = { it.id }) { project ->
                    val isActive = currentUri?.toString() == project.rootUri
                    ProjectCard(
                        project   = project,
                        isActive  = isActive,
                        onSelect  = { viewModel.switchProject(project.id) },
                        onDelete  = { deleteTarget = project },
                    )
                }
            }
        }
    }

    // Delete confirmation dialog
    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Remove project?", color = QuonxOnSurface) },
            text  = {
                Text(
                    "\"${target.name}\" will be removed from Quonx.\nFiles on disk are not deleted.",
                    color = QuonxOnSurface.copy(alpha = 0.8f),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteProject(target)
                    deleteTarget = null
                }) {
                    Text("Remove", color = QuonxError)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = QuonxOnSurface)
                }
            },
            containerColor = QuonxSurfaceVariant,
        )
    }
}

@Composable
private fun ProjectCard(
    project: ProjectEntity,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap       = { onSelect() },
                    onLongPress = { onDelete() },
                )
            },
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) QuonxSurface else QuonxSurfaceVariant,
        ),
        shape = RoundedCornerShape(12.dp),
        border = if (isActive) androidx.compose.foundation.BorderStroke(1.dp, QuonxPrimary) else null,
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = if (isActive) QuonxPrimary else QuonxOnSurface.copy(alpha = 0.6f),
                modifier = Modifier.size(28.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = project.name,
                    color = QuonxOnSurface,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = project.rootUri.substringAfter("tree/").take(50),
                    color = QuonxOnSurface.copy(alpha = 0.5f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Last active: ${formatTime(project.lastActiveAt)}",
                    color = QuonxOnSurface.copy(alpha = 0.4f),
                    fontSize = 10.sp,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (isActive) {
                    Icon(
                        imageVector = Icons.Default.RadioButtonChecked,
                        contentDescription = "Active",
                        tint = QuonxTertiary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("active", color = QuonxTertiary, fontSize = 9.sp)
                } else {
                    Icon(
                        imageVector = Icons.Default.RadioButtonUnchecked,
                        contentDescription = null,
                        tint = QuonxOutline,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyProjectState(modifier: Modifier = Modifier, onAddProject: () -> Unit) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                imageVector = Icons.Default.FolderOpen,
                contentDescription = null,
                tint = QuonxSecondary,
                modifier = Modifier.size(64.dp),
            )
            Text("No projects yet", color = QuonxOnSurface, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(
                "Tap + to add a project folder",
                color = QuonxOnSurface.copy(alpha = 0.6f),
                fontSize = 14.sp,
            )
        }
    }
}

private fun formatTime(timestamp: Long): String {
    val sdf = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return sdf.format(Date(timestamp))
}
