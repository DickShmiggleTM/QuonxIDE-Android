package com.quonx.ide.ui.chat.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.engine.file.FileDiff
import com.quonx.ide.engine.file.Operation
import com.quonx.ide.ui.chat.MessageStatus
import com.quonx.ide.ui.theme.QuonxCode
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxOutline
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxTertiary
import com.quonx.ide.ui.theme.QuonxWarning

/**
 * Visual diff viewer card.
 * Shows per-file change cards with an approve / reject CTA.
 */
@Composable
fun DiffViewer(
    fileDiffs: List<FileDiff>,
    status: MessageStatus,
    onApprove: () -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(QuonxSurfaceVariant)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Code,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text  = "${fileDiffs.size} file change${if (fileDiffs.size != 1) "s" else ""}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.weight(1f))
            StatusChip(status)
        }

        Spacer(Modifier.height(4.dp))

        // Per-file cards
        fileDiffs.forEach { diff ->
            FileDiffCard(diff)
        }

        // Action buttons (only when pending)
        if (status == MessageStatus.PENDING) {
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onReject,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = QuonxError,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Reject",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Reject")
                }
                Button(
                    onClick = onApprove,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = QuonxTertiary,
                        contentColor   = Color(0xFF001A0D),
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Apply",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Apply Changes")
                }
            }
        }
    }
}

@Composable
private fun FileDiffCard(diff: FileDiff) {
    var expanded by remember { mutableStateOf(false) }

    val accentColor = when (diff.operation) {
        Operation.CREATE -> QuonxTertiary
        Operation.UPDATE -> QuonxWarning
        Operation.DELETE -> QuonxError
    }
    val opIcon = when (diff.operation) {
        Operation.CREATE -> Icons.Default.NoteAdd
        Operation.UPDATE -> Icons.Default.Code
        Operation.DELETE -> Icons.Default.Delete
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(QuonxCode)
            .padding(10.dp),
    ) {
        // File path row (tap to expand)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = opIcon,
                contentDescription = diff.operation.name,
                tint = accentColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text     = diff.path,
                style    = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 11.sp,
                ),
                color    = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Text(
                text  = diff.operation.name,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = accentColor,
            )
        }

        // Expandable content preview
        if (expanded && diff.content.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text     = diff.content.take(1500) + if (diff.content.length > 1500) "\n… (truncated)" else "",
                style    = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 10.sp,
                    lineHeight = 14.sp,
                ),
                color    = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            )
        }
    }
}

@Composable
private fun StatusChip(status: MessageStatus) {
    val (label, color) = when (status) {
        MessageStatus.PENDING  -> "Pending review" to QuonxWarning
        MessageStatus.APPROVED -> "Applied"         to QuonxTertiary
        MessageStatus.REJECTED -> "Rejected"        to QuonxError
        MessageStatus.NONE     -> return
    }
    Text(
        text  = label,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
        color = color,
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}
