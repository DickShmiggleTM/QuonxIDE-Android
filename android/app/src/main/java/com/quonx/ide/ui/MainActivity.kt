package com.quonx.ide.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.quonx.ide.engine.apk.ApkLabEngine
import com.quonx.ide.engine.bridge.InferenceRouter
import com.quonx.ide.engine.bridge.TermuxSocketBridge
import com.quonx.ide.engine.file.FileManagementEngine
import com.quonx.ide.engine.indexer.CodebaseIndexer
import com.quonx.ide.engine.local.LlamaEngine
import com.quonx.ide.engine.project.ProjectManager
import com.quonx.ide.engine.router.CloudModelProviderImpl
import com.quonx.ide.engine.router.LocalModelProviderImpl
import com.quonx.ide.engine.router.MultiAgentRouter
import com.quonx.ide.engine.shell.TermuxEngine
import com.quonx.ide.engine.storage.QuonxDatabase
import com.quonx.ide.ui.apklab.ApkLabViewModel
import com.quonx.ide.ui.apklab.ApkLabScreen
import com.quonx.ide.ui.chat.QuonxViewModel
import com.quonx.ide.ui.settings.SettingsScreen
import com.quonx.ide.ui.theme.QuonxIDETheme
import com.quonx.ide.ui.vibe.VibeIdeScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var quonxViewModel: QuonxViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ── Engine initialisation ──────────────────────────────────────────────
        val cloudProvider  = CloudModelProviderImpl()
        val localProvider  = LocalModelProviderImpl()
        val termuxEngine   = TermuxEngine(this)
        val llamaEngine    = LlamaEngine()
        val termuxBridge   = TermuxSocketBridge(this)
        val router         = MultiAgentRouter(cloudProvider, localProvider, termuxEngine)
        val inferenceRouter = InferenceRouter(
            context        = this,
            cloudProvider  = cloudProvider,
            llamaEngine    = llamaEngine,
            termuxBridge   = termuxBridge,
            termuxEngine   = termuxEngine,
        )
        val fileEngine     = FileManagementEngine(this)
        val indexer        = CodebaseIndexer(this)
        val database       = QuonxDatabase.getDatabase(this)
        val messageDao     = database.messageDao()
        val projectDao     = database.projectDao()
        val embeddingDao   = database.vectorEmbeddingDao()
        val apkLab         = ApkLabEngine(this)
        val projectManager = ProjectManager(this, projectDao, indexer)
        val appContext     = applicationContext

        // Probe local inference backend asynchronously
        lifecycleScope.launch { inferenceRouter.initialize() }

        // ── ViewModel factories ────────────────────────────────────────────────
        val quonxFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                QuonxViewModel(router, fileEngine, indexer, messageDao, appContext, embeddingDao) as T
        }

        val apkLabFactory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                ApkLabViewModel(apkLab, router, appContext) as T
        }

        setContent {
            QuonxIDETheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color    = Color.Transparent,
                ) {
                    quonxViewModel = viewModel(factory = quonxFactory)
                    val apkLabViewModel: ApkLabViewModel = viewModel(factory = apkLabFactory)
                    val scope = rememberCoroutineScope()

                    var currentScreen by remember { mutableStateOf(AppScreen.VIBE_IDE) }

                    when (currentScreen) {
                        AppScreen.VIBE_IDE -> VibeIdeScreen(
                            viewModel       = quonxViewModel,
                            projectManager  = projectManager,
                            inferenceRouter = inferenceRouter,
                            onOpenApkLab    = { currentScreen = AppScreen.APK_LAB },
                            onOpenSettings  = { currentScreen = AppScreen.SETTINGS },
                        )
                        AppScreen.APK_LAB -> ApkLabScreen(
                            viewModel = apkLabViewModel,
                            onBack    = { currentScreen = AppScreen.VIBE_IDE },
                        )
                        AppScreen.SETTINGS -> SettingsScreen(
                            viewModel = quonxViewModel,
                            onBack    = { currentScreen = AppScreen.VIBE_IDE },
                        )
                    }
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

enum class AppScreen { VIBE_IDE, APK_LAB, SETTINGS }
