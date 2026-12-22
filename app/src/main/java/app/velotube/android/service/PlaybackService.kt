package app.velotube.android.service

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import app.velotube.android.MainActivity
import app.velotube.android.data.PlaybackEngine

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()

        // Reuse the single persistent ExoPlayer owned by PlaybackEngine
        val player = PlaybackEngine.getOrCreatePlayer(this)

        val sessionIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            PlaybackEngine.safeStopAndClear(player)
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            // Safe OMX.qcom teardown order: stop & clear media items first
            PlaybackEngine.safeStopAndClear(player)
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
