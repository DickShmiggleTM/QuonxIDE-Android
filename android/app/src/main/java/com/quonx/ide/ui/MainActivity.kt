package com.quonx.ide.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.router.CloudModelProviderImpl
import com.quonx.ide.engine.router.LocalModelProviderImpl
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.shell.TermuxEngine
import com.quonx.ide.engine.storage.QuonxDatabase
import com.quonx.ide.ui.chat.QuonxChatScreen
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.theme.QuonxIDETheme

class MainActivity : ComponentActivity() {

    private lateinit var quonxViewModel: QuonxViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val cloudProvider = CloudModelProviderImpl()
        val localProvider = LocalModelProviderImpl()
        val termuxEngine  = TermuxEngine(this)
        val router        = MultiAgentRouter(cloudProvider, localProvider, termuxEngine)
        val fileEngine    = FileManagementEngine(this)
        val indexer       = CodebaseIndexer(this)
        val database      = QuonxDatabase.getDatabase(this)
        val messageDao    = database.messageDao()
        val appContext    = applicationContext

        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return QuonxViewModel(router, fileEngine, indexer, messageDao, appContext) as T
            }
        }

        setContent {
            QuonxIDETheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color    = androidx.compose.ui.graphics.Color.Transparent,
                ) {
                    quonxViewModel = viewModel(factory = factory)
                    QuonxChatScreen(quonxViewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent) {
        if (intent.action == "com.quonx.ide.action.QUONX") {
            val prompt = intent.getStringExtra("prompt") ?: return
            if (::quonxViewModel.isInitialized) {
                quonxViewModel.processQuonx(prompt)
            }
        }
    }
}
