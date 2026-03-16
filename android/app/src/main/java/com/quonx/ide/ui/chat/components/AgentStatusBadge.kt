package com.quonx.ide.ui.chat.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurfaceVariant
import com.quonx.ide.ui.theme.QuonxWarning

enum class AgentPhase {
    IDLE,
    PLANNING,
    INDEXING,
    CODING,
    APPLYING,
    ERROR,
}

@Composable
fun AgentStatusBadge(phase: AgentPhase, modifier: Modifier = Modifier) {
    if (phase == AgentPhase.IDLE) return

    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.4f,
        targetValue  = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )

    val (label, color) = when (phase) {
        AgentPhase.PLANNING  -> "Planner" to QuonxPrimary
        AgentPhase.INDEXING  -> "Indexer" to MaterialTheme.colorScheme.secondary
        AgentPhase.CODING    -> "Coder"   to QuonxWarning
        AgentPhase.APPLYING  -> "Applying" to MaterialTheme.colorScheme.tertiary
        AgentPhase.ERROR     -> "Error"   to MaterialTheme.colorScheme.error
        AgentPhase.IDLE      -> "" to QuonxPrimary
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(QuonxSurfaceVariant)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment     = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .size(7.dp)
                .alpha(if (phase != AgentPhase.ERROR) pulse else 1f),
        ) {
            drawCircle(color = color)
        }
        Text(
            text  = label,
            color = color,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
        )
    }
}
