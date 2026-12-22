package app.velotube.android.data

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class NowPlayingState(
    val videoId: String? = null,
    val title: String = "",
    val channelName: String = "",
    val thumbnailUrl: String? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1f,
    val activeQualityLabel: String = "720p · H.264",
    val lastSkippedLabel: String? = null,
    val sponsorSegments: List<SponsorSegmentData> = emptyList(),
)

/**
 * Single persistent ExoPlayer + MediaSource engine for Watch playback.
 * Keeps hardware decoding (OMX.qcom) default while reusing one ExoPlayer + one Surface
 * across all video switches, portrait/center-stage transitions, and miniplayer states
 * to avoid MediaCodec.setOutputSurface() stalls/crashes on legacy Qualcomm ROMs.
 */
@OptIn(UnstableApi::class)
object PlaybackEngine {
    @Volatile
    private var sharedPlayer: ExoPlayer? = null

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    val dataSourceFactory: OkHttpDataSource.Factory by lazy {
        OkHttpDataSource.Factory(httpClient)
            .setUserAgent("com.google.android.youtube/19.29.37 (Linux; U; Android 14) gzip")
    }

    fun getOrCreatePlayer(context: Context): ExoPlayer {
        sharedPlayer?.let { return it }
        synchronized(this) {
            sharedPlayer?.let { return it }
            val appCtx = context.applicationContext
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(12_000, 45_000, 1_500, 3_000)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()
            val player = ExoPlayer.Builder(appCtx)
                .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
                .setLoadControl(loadControl)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    true,
                )
                .setHandleAudioBecomingNoisy(true)
                .build()
            sharedPlayer = player
            return player
        }
    }

    fun buildMediaSource(
        mediaId: String,
        title: String,
        artist: String,
        videoUrl: String,
        audioUrl: String?,
        artworkUrl: String? = null,
    ): MediaSource {
        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .apply { artworkUrl?.let { setArtworkUri(Uri.parse(it)) } }
            .build()

        val videoItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(videoUrl)
            .setMediaMetadata(meta)
            .build()

        // Use MergingMediaSource when we have separate adaptive DASH video + audio URLs (480p–4K, H.264/VP9/AV1)
        return if (!audioUrl.isNullOrBlank()) {
            val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(videoItem)
            val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory)
                .createMediaSource(MediaItem.fromUri(audioUrl))
            MergingMediaSource(true, true, videoSource, audioSource)
        } else {
            DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(videoItem)
        }
    }

    fun safeStopAndClear(player: Player?) {
        if (player == null) return
        // Safe OMX.qcom teardown order: stop & clear media items BEFORE detaching/destroying Surface
        player.playWhenReady = false
        player.stop()
        player.clearMediaItems()
    }
}

@OptIn(UnstableApi::class)
class PlaybackStateHolder {
    private val _state = MutableStateFlow(NowPlayingState())
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    var player: ExoPlayer? = null
    private var lastSkippedStartMs: Long = -1L

    fun bindVideo(
        detail: VideoDetail,
        streamUrl: String,
        audioUrl: String?,
        qualityLabel: String = "Auto",
        artworkUrl: String? = null,
    ) {
        val p = player ?: return
        val source = PlaybackEngine.buildMediaSource(
            mediaId = detail.videoId,
            title = detail.title,
            artist = detail.author,
            videoUrl = streamUrl,
            audioUrl = audioUrl,
            artworkUrl = artworkUrl,
        )

        lastSkippedStartMs = -1L
        // Reuse the SAME ExoPlayer & Surface — just swap media source & prepare!
        p.setMediaSource(source)
        p.prepare()
        p.playWhenReady = true

        _state.value = NowPlayingState(
            videoId = detail.videoId,
            title = detail.title,
            channelName = detail.author,
            thumbnailUrl = artworkUrl,
            isPlaying = true,
            isBuffering = true,
            positionMs = 0L,
            durationMs = detail.durationMs,
            speed = p.playbackParameters.speed,
            activeQualityLabel = qualityLabel,
            sponsorSegments = detail.sponsorSegments,
        )
    }

    fun switchQuality(option: StreamQualityOption) {
        val p = player ?: return
        val pos = p.currentPosition.coerceAtLeast(0L)
        val wasPlaying = p.playWhenReady
        val cur = _state.value
        val source = PlaybackEngine.buildMediaSource(
            mediaId = cur.videoId.orEmpty(),
            title = cur.title,
            artist = cur.channelName,
            videoUrl = option.url,
            audioUrl = option.audioUrl,
            artworkUrl = cur.thumbnailUrl,
        )
        p.setMediaSource(source, pos)
        p.prepare()
        p.playWhenReady = wasPlaying
        _state.value = cur.copy(activeQualityLabel = option.label)
    }

    fun setThumbnail(url: String?) {
        if (url != null) {
            _state.value = _state.value.copy(thumbnailUrl = url)
        }
    }

    fun setSpeed(speed: Float) {
        player?.playbackParameters = PlaybackParameters(speed)
        _state.value = _state.value.copy(speed = speed)
    }

    fun togglePlayPause() {
        val p = player ?: return
        if (p.isPlaying) p.pause() else p.play()
        _state.value = _state.value.copy(isPlaying = p.isPlaying)
    }

    fun seekTo(ms: Long) {
        player?.seekTo(ms.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = ms.coerceAtLeast(0L))
    }

    fun seekBy(deltaMs: Long) {
        val p = player ?: return
        val target = (p.currentPosition + deltaMs).coerceIn(0L, p.duration.coerceAtLeast(0L))
        p.seekTo(target)
        _state.value = _state.value.copy(positionMs = target)
    }

    fun tick(sponsorBlockEnabled: Boolean) {
        val p = player ?: return
        val pos = p.currentPosition.coerceAtLeast(0L)
        val dur = p.duration.takeIf { it > 0 } ?: _state.value.durationMs
        var skippedLabel: String? = null

        if (sponsorBlockEnabled && p.isPlaying) {
            val hit = _state.value.sponsorSegments.firstOrNull { seg ->
                pos in seg.startMs until (seg.endMs - 400L) && seg.startMs != lastSkippedStartMs
            }
            if (hit != null) {
                lastSkippedStartMs = hit.startMs
                p.seekTo(hit.endMs)
                skippedLabel = "Skipped ${hit.label}"
            }
        }

        _state.value = _state.value.copy(
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            positionMs = pos,
            durationMs = dur,
            lastSkippedLabel = skippedLabel ?: _state.value.lastSkippedLabel,
        )
    }

    fun clearSkippedToast() {
        _state.value = _state.value.copy(lastSkippedLabel = null)
    }

    fun stop() {
        PlaybackEngine.safeStopAndClear(player)
        _state.value = NowPlayingState()
    }
}
