package com.quonx.ide.ui.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Circle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxCode
import com.quonx.ide.ui.theme.QuonxError
import com.quonx.ide.ui.theme.QuonxPrimary
import com.quonx.ide.ui.theme.QuonxSurface
import com.quonx.ide.ui.theme.QuonxTertiary
import com.quonx.ide.ui.theme.QuonxWarning

/**
 * In-app terminal panel.
 * Displays scrollable output lines and an input prompt at the bottom.
 * Uses a monospace font and colour-coded line types.
 */
@Composable
fun TerminalPanel(
    viewModel: TerminalViewModel,
    modifier: Modifier = Modifier,
) {
    val lines       by viewModel.lines.collectAsState()
    val isRunning   by viewModel.isRunning.collectAsState()
    val backend     by viewModel.backendLabel.collectAsState()
    val listState   = rememberLazyListState()
    var input       by remember { mutableStateOf("") }

    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
    }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
            .background(Color(0xFF0D1117))
    ) {
        // Title bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(QuonxCode)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Default.Circle,
                contentDescription = null,
                tint     = QuonxTertiary,
                modifier = Modifier.size(8.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text  = "Terminal · $backend",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 10.sp,
                ),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick  = { viewModel.clearTerminal() },
                modifier = Modifier.size(24.dp),
            ) {
                Icon(Icons.Default.Clear, contentDescription = "Clear", tint = MaterialTheme.colorScheme.onSurface.copy(0.4f), modifier = Modifier.size(14.dp))
            }
        }

        // Output area
        LazyColumn(
            state    = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            items(lines) { line ->
                Text(
                    text  = line.text,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize   = 11.sp,
                        lineHeight = 16.sp,
                        color      = lineColor(line.type),
                    ),
                )
            }
            if (isRunning) {
                item {
                    Text(
                        text  = "▌",
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize   = 11.sp,
                            color      = QuonxPrimary,
                        ),
                    )
                }
            }
        }

        // Input row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(QuonxCode)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "$ ",
                style = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 12.sp,
                    color      = QuonxPrimary,
                ),
            )
            BasicTextField(
                value         = input,
                onValueChange = { input = it },
                modifier      = Modifier.weight(1f),
                singleLine    = true,
                textStyle     = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize   = 12.sp,
                    color      = Color(0xFFE2E8F0),
                ),
                cursorBrush   = SolidColor(QuonxPrimary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (input.isNotBlank()) {
                        viewModel.execute(input.trim())
                        input = ""
                    }
                }),
            )
            IconButton(
                onClick  = {
                    if (input.isNotBlank()) {
                        viewModel.execute(input.trim())
                        input = ""
                    }
                },
                modifier = Modifier.size(28.dp),
            ) {
                Icon(
                    Icons.Default.Send,
                    contentDescription = "Run",
                    tint     = QuonxPrimary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

private fun lineColor(type: LineType): Color = when (type) {
    LineType.INPUT  -> Color(0xFF7DD3FC)
    LineType.OUTPUT -> Color(0xFFE2E8F0)
    LineType.ERROR  -> QuonxError
    LineType.INFO   -> Color(0xFF94A3B8)
}
