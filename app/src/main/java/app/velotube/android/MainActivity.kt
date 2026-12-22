package app.velotube.android

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.velotube.android.data.PlaybackEngine
import app.velotube.android.data.PlaybackStateHolder
import app.velotube.android.service.PlaybackService
import app.velotube.android.theme.VeloTubeTheme
import app.velotube.android.ui.VeloTubeRoot
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

class MainActivity : ComponentActivity() {
    private lateinit var app: VeloTubeApp
    private val playback = PlaybackStateHolder()
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var isInPipMode by mutableStateOf(false)
    private var initialVideoId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        app = application as VeloTubeApp
        initialVideoId = extractVideoId(intent)

        // Single persistent ExoPlayer shared with PlaybackService (zero Surface swapping!)
        playback.player = PlaybackEngine.getOrCreatePlayer(this)

        // Bind to background MediaSessionService for notification & lockscreen controls
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future

        setContent {
            val settings by app.preferencesStore.state.collectAsState()
            VeloTubeTheme(
                darkMode = settings.themeMode,
                amoledDark = settings.amoledDark,
                dynamicColor = settings.dynamicColor,
            ) {
                VeloTubeRoot(
                    repository = app.repository,
                    preferencesStore = app.preferencesStore,
                    playback = playback,
                    isInPipMode = isInPipMode,
                    initialVideoId = initialVideoId,
                    onEnterPip = { enterPipIfPossible() },
                    onFullscreenChange = { full -> applyFullscreen(full) },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        extractVideoId(intent)?.let { initialVideoId = it }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (app.preferencesStore.state.value.autoPip && playback.state.value.isPlaying) {
            enterPipIfPossible()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private fun applyFullscreen(full: Boolean) {
        requestedOrientation = if (full) {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        if (full) {
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun enterPipIfPossible() {
        runCatching {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun extractVideoId(intent: Intent?): String? {
        val data: Uri = intent?.data ?: return null
        val host = data.host.orEmpty().lowercase()
        return when {
            host.contains("youtu.be") -> data.lastPathSegment
            data.path?.startsWith("/shorts/") == true -> data.pathSegments.getOrNull(1)
            else -> data.getQueryParameter("v")
        }?.takeIf { it.isNotBlank() }
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onDestroy()
    }
}
