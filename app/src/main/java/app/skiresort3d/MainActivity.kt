package app.skiresort3d

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import app.skiresort3d.data.db.takePersistableReadPermission
import app.skiresort3d.data.team.TeamRules
import app.skiresort3d.ui.LaunchSplashOverlay
import app.skiresort3d.ui.MainViewModel
import app.skiresort3d.ui.SkiResortApp
import app.skiresort3d.ui.navigation.NavigationViewModel
import app.skiresort3d.ui.records.RecordsViewModel
import app.skiresort3d.ui.team.TeamViewModel
import app.skiresort3d.ui.theme.SkiResortTheme
import app.skiresort3d.ui.webview.WebViewPool

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()
    private val recordsViewModel: RecordsViewModel by viewModels()
    private val navigationViewModel: NavigationViewModel by viewModels()
    private val teamViewModel: TeamViewModel by viewModels()
    private lateinit var webViewPool: WebViewPool
    private var pendingImportUri by mutableStateOf<Uri?>(null)
    private var pendingTeamInviteCode by mutableStateOf<String?>(null)
    private var activeFileChooserResult: ((List<Uri>) -> Unit)? = null

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        uris.forEach { uri -> takePersistableReadPermission(this, uri) }
        val cb = activeFileChooserResult
        activeFileChooserResult = null
        cb?.invoke(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webViewPool = WebViewPool(this).apply {
            setFileChooserHandler { mimeTypes, onPicked ->
                activeFileChooserResult?.invoke(emptyList())
                activeFileChooserResult = onPicked
                runCatching {
                    fileChooserLauncher.launch(mimeTypes)
                }.onFailure {
                    activeFileChooserResult?.invoke(emptyList())
                    activeFileChooserResult = null
                }
            }
        }
        if (savedInstanceState == null) {
            handleViewIntent(intent)
        }
        enableEdgeToEdge()
        setContent {
            SkiResortTheme {
                var showLaunchSplash by rememberSaveable { mutableStateOf(true) }
                Box(modifier = Modifier.fillMaxSize()) {
                    SkiResortApp(
                        viewModel = viewModel,
                        recordsViewModel = recordsViewModel,
                        navigationViewModel = navigationViewModel,
                        teamViewModel = teamViewModel,
                        webViewPool = webViewPool,
                        pendingImportUri = pendingImportUri,
                        onImportUriHandled = { pendingImportUri = null },
                        pendingTeamInviteCode = pendingTeamInviteCode,
                        onTeamInviteHandled = { pendingTeamInviteCode = null },
                    )
                    if (showLaunchSplash) {
                        LaunchSplashOverlay(onFinished = { showLaunchSplash = false })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                val scheme = uri.scheme?.lowercase()
                if (scheme == "skiresort3d") {
                    if (uri.host.equals("join", ignoreCase = true)) {
                        val rawSegment = uri.pathSegments.firstOrNull()?.trim().orEmpty()
                        val normalized = TeamRules.normalizeInviteCode(rawSegment)
                        val code = normalized.takeIf { it.isNotEmpty() } ?: rawSegment
                        if (code.isNotEmpty()) pendingTeamInviteCode = code
                    }
                } else if (scheme == "content" || scheme == "file") {
                    pendingImportUri = uri
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        teamViewModel.onAppForegroundChanged(true)
    }

    override fun onStop() {
        teamViewModel.onAppForegroundChanged(false)
        super.onStop()
    }

    override fun onDestroy() {
        activeFileChooserResult?.invoke(emptyList())
        activeFileChooserResult = null
        if (::webViewPool.isInitialized) {
            webViewPool.setFileChooserHandler(null)
            webViewPool.destroyAll()
        }
        super.onDestroy()
    }
}
