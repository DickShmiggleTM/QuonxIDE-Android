package com.quonx.ide.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Quonx IDE – Dark Cyber Palette
val QuonxBackground     = Color(0xFF0A0E1A)
val QuonxSurface        = Color(0xFF111827)
val QuonxSurfaceVariant = Color(0xFF1C2333)
val QuonxPrimary        = Color(0xFF00E5FF)   // Cyan accent
val QuonxSecondary      = Color(0xFF7C3AED)   // Purple accent
val QuonxTertiary       = Color(0xFF10B981)   // Green (success/apply)
val QuonxError          = Color(0xFFEF4444)   // Red (reject/error)
val QuonxWarning        = Color(0xFFF59E0B)   // Amber (pending)
val QuonxOnSurface      = Color(0xFFE2E8F0)
val QuonxOnBackground   = Color(0xFFCBD5E1)
val QuonxOutline        = Color(0xFF2D3748)
val QuonxCode           = Color(0xFF1E293B)   // Code block bg

private val DarkColorScheme = darkColorScheme(
    primary         = QuonxPrimary,
    secondary       = QuonxSecondary,
    tertiary        = QuonxTertiary,
    background      = QuonxBackground,
    surface         = QuonxSurface,
    surfaceVariant  = QuonxSurfaceVariant,
    error           = QuonxError,
    onPrimary       = Color(0xFF001F29),
    onSecondary     = Color(0xFFFFFFFF),
    onTertiary      = Color(0xFF002112),
    onBackground    = QuonxOnBackground,
    onSurface       = QuonxOnSurface,
    onError         = Color(0xFFFFFFFF),
    outline         = QuonxOutline,
)

@Composable
fun QuonxIDETheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        content = content
    )
}
