package com.quonx.ide.ui.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.quonx.ide.engine.inference.InferenceRouter
import com.quonx.ide.engine.shell.TermuxEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TerminalLine(
    val text: String,
    val type: LineType = LineType.OUTPUT,
)

enum class LineType { INPUT, OUTPUT, ERROR, INFO }

/**
 * Manages the in-app terminal panel state.
 * Dispatches commands to [TermuxEngine] and displays output lines.
 */
class TerminalViewModel(
    private val termuxEngine: TermuxEngine,
    private val inferenceRouter: InferenceRouter,
) : ViewModel() {

    private val _lines = MutableStateFlow<List<TerminalLine>>(emptyList())
    val lines: StateFlow<List<TerminalLine>> = _lines.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private val _backendLabel = MutableStateFlow("Detecting…")
    val backendLabel: StateFlow<String> = _backendLabel.asStateFlow()

    init {
        appendInfo("Quonx Terminal – Type a command or prefix with ! to run in Termux")
        refreshBackendLabel()
    }

    fun execute(command: String) {
        if (command.isBlank()) return
        appendLine("> $command", LineType.INPUT)
        _isRunning.value = true

        viewModelScope.launch {
            try {
                val result = termuxEngine.execute(command)
                appendLine(result, if (result.startsWith("[Error") || result.startsWith("[Termux")) LineType.ERROR else LineType.OUTPUT)
            } catch (e: Exception) {
                appendLine("Error: ${e.message}", LineType.ERROR)
            } finally {
                _isRunning.value = false
            }
        }
    }

    fun clearTerminal() {
        _lines.value = emptyList()
        appendInfo("Terminal cleared.")
    }

    fun refreshBackendLabel() {
        viewModelScope.launch {
            _backendLabel.value = inferenceRouter.activeBackendLabel()
        }
    }

    fun appendInfo(msg: String) = appendLine(msg, LineType.INFO)

    private fun appendLine(text: String, type: LineType) {
        val newLines = text.lines().map { TerminalLine(it, type) }
        _lines.update { it + newLines }
        // Keep last 500 lines to avoid memory pressure
        if (_lines.value.size > 500) {
            _lines.update { it.takeLast(400) }
        }
    }
}
