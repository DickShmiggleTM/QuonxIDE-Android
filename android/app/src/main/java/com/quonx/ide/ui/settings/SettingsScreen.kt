package com.quonx.ide.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.quonx.ide.engine.router.ModelProviderType
import com.quonx.ide.engine.router.RoutingStrategy
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.theme.QuonxBackground
import com.quonx.ide.ui.theme.QuonxSurfaceVariant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: QuonxViewModel,
    onBack: () -> Unit,
) {
    val settings by viewModel.settings.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = QuonxBackground,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
            )
        },
        containerColor = QuonxBackground,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            // ── Routing Strategy ──────────────────────────────────────────────
            SettingsSection(title = "Routing Strategy") {
                StrategyDropdown(
                    current  = settings.routingStrategy,
                    onChange = { viewModel.updateRoutingStrategy(it) },
                )
            }

            // ── API Keys ──────────────────────────────────────────────────────
            SettingsSection(title = "API Keys") {
                ApiKeyField(
                    label       = "OpenRouter",
                    value       = settings.openRouterKey,
                    onSave      = { viewModel.saveApiKey(ModelProviderType.OPENROUTER, it) },
                )
                ApiKeyField(
                    label       = "Google Gemini",
                    value       = settings.geminiKey,
                    onSave      = { viewModel.saveApiKey(ModelProviderType.GEMINI, it) },
                )
                ApiKeyField(
                    label       = "Mistral",
                    value       = settings.mistralKey,
                    onSave      = { viewModel.saveApiKey(ModelProviderType.MISTRAL, it) },
                )
                ApiKeyField(
                    label       = "Cohere",
                    value       = settings.cohereKey,
                    onSave      = { viewModel.saveApiKey(ModelProviderType.COHERE, it) },
                )
            }

            // ── Local Models ──────────────────────────────────────────────────
            SettingsSection(title = "Local Inference") {
                SimpleTextField(
                    label       = "Ollama URL",
                    value       = settings.ollamaUrl,
                    placeholder = "http://localhost:11434",
                    onValueChange = { viewModel.updateOllamaUrl(it) },
                )
                SimpleTextField(
                    label       = "Ollama Model",
                    value       = settings.ollamaModel,
                    placeholder = "codellama",
                    onValueChange = { viewModel.updateOllamaModel(it) },
                )
                SimpleTextField(
                    label       = "llama.cpp Model Path (.gguf)",
                    value       = settings.llamaModelPath,
                    placeholder = "/storage/emulated/0/models/codellama.gguf",
                    onValueChange = { viewModel.updateLlamaModelPath(it) },
                )
            }

            // ── Context ───────────────────────────────────────────────────────
            SettingsSection(title = "Context Management") {
                LabeledSwitch(
                    label   = "Rolling context compression",
                    checked = settings.rollingContextEnabled,
                    onCheckedChange = { viewModel.updateRollingContext(it) },
                )
                LabeledSwitch(
                    label   = "Include directory tree in context",
                    checked = settings.includeTreeInContext,
                    onCheckedChange = { viewModel.updateIncludeTree(it) },
                )
            }

            Spacer(Modifier.height(32.dp))
        }
    }
}

// ── Sub-components ─────────────────────────────────────────────────────────────

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(QuonxSurfaceVariant)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text  = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        Divider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        content()
    }
}

@Composable
private fun ApiKeyField(label: String, value: String, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    var visible by remember { mutableStateOf(false) }

    OutlinedTextField(
        value         = text,
        onValueChange = { text = it },
        label         = { Text(label) },
        placeholder   = { Text("Enter API key…") },
        modifier      = Modifier.fillMaxWidth(),
        singleLine    = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon  = {
            IconButton(onClick = { visible = !visible }) {
                Icon(
                    if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = null,
                )
            }
        },
    )
    Button(
        onClick  = { onSave(text) },
        modifier = Modifier.fillMaxWidth(),
        colors   = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
            contentColor   = MaterialTheme.colorScheme.primary,
        ),
    ) { Text("Save $label Key") }
}

@Composable
private fun SimpleTextField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value         = value,
        onValueChange = onValueChange,
        label         = { Text(label) },
        placeholder   = { Text(placeholder, style = MaterialTheme.typography.bodySmall) },
        modifier      = Modifier.fillMaxWidth(),
        singleLine    = true,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StrategyDropdown(
    current: RoutingStrategy,
    onChange: (RoutingStrategy) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value         = current.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() },
            onValueChange = {},
            readOnly      = true,
            label         = { Text("Routing strategy") },
            trailingIcon  = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier      = Modifier
                .menuAnchor()
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            RoutingStrategy.values().forEach { strategy ->
                DropdownMenuItem(
                    text    = { Text(strategy.name.replace('_', ' ')) },
                    onClick = { onChange(strategy); expanded = false },
                )
            }
        }
    }
}

@Composable
private fun LabeledSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text     = label,
            style    = MaterialTheme.typography.bodyMedium,
            color    = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
