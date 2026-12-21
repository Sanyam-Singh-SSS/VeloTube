package app.velotube.android.data

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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
    val activeQualityLabel: String = "Auto",
    val lastSkippedLabel: String? = null,
    val sponsorSegments: List<SponsorSegmentData> = emptyList(),
)

class PlaybackStateHolder {
    private val _state = MutableStateFlow(NowPlayingState())
    val state: StateFlow<NowPlayingState> = _state.asStateFlow()

    var player: Player? = null
    private var lastSkippedStartMs: Long = -1L

    fun bindVideo(detail: VideoDetail, streamUrl: String, qualityLabel: String = "Auto") {
        val p = player ?: return
        val metadata = MediaMetadata.Builder()
            .setTitle(detail.title)
            .setArtist(detail.author)
            .apply {
                detail.suggestions.firstOrNull()?.thumbnailUrl?.let {
                    setArtworkUri(Uri.parse(it))
                }
            }
            .build()

        val item = MediaItem.Builder()
            .setMediaId(detail.videoId)
            .setUri(streamUrl)
            .setMediaMetadata(metadata)
            .build()

        lastSkippedStartMs = -1L
        p.setMediaItem(item)
        p.prepare()
        p.playWhenReady = true

        _state.value = NowPlayingState(
            videoId = detail.videoId,
            title = detail.title,
            channelName = detail.author,
            thumbnailUrl = null,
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
        val pos = p.currentPosition
        val wasPlaying = p.playWhenReady
        val cur = _state.value
        val item = MediaItem.Builder()
            .setMediaId(cur.videoId.orEmpty())
            .setUri(option.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(cur.title)
                    .setArtist(cur.channelName)
                    .build()
            )
            .build()
        p.setMediaItem(item, pos)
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
        player?.stop()
        player?.clearMediaItems()
        _state.value = NowPlayingState()
    }
}
