package com.quonx.ide.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quonx.ide.ui.chat.QuonxChatScreen
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.engine.router.CloudModelProviderImpl
import com.quonx.ide.engine.router.LocalModelProviderImpl
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.router.CloudModelProvider
import com.quonx.ide.engine.router.LocalModelProvider
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.shell.TermuxEngine

import com.quonx.ide.engine.storage.QuonxDatabase
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class MainActivity : ComponentActivity() {
    private lateinit var viewModel: QuonxViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize real providers
        val cloudProvider = CloudModelProviderImpl(apiKey = "YOUR_API_KEY") // In a real app, get from secure storage
        val localProvider = LocalModelProviderImpl(
            baseUrl = "http://localhost:11434", // Default Ollama port
            defaultModel = "codellama",
            modelPath = null // Set this to a local .gguf path to enable native llama.cpp
        )
        
        val termuxEngine = TermuxEngine(this)
        val router = MultiAgentRouter(cloudProvider, localProvider, termuxEngine)
        val fileEngine = FileManagementEngine(this)
        val indexer = CodebaseIndexer(this)
        val database = QuonxDatabase.getDatabase(this)
        val messageDao = database.messageDao()

        val factory = object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return QuonxViewModel(router, fileEngine, indexer, messageDao) as T
            }
        }
        
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    viewModel = viewModel(factory = factory)
                    
                    // Handle intent if present
                    intent?.let { handleIntent(it) }
                    
                    QuonxChatScreen(viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: android.content.Intent) {
        if (intent.action == "com.quonx.ide.action.QUONX") {
            val prompt = intent.getStringExtra("prompt")
            if (prompt != null) {
                viewModel.processQuonx(prompt)
            }
        }
    }
}
