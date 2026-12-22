package app.velotube.android.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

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
    val availableQualities: List<StreamQualityOption> = emptyList(),
    val lastSkippedLabel: String? = null,
    val sponsorSegments: List<SponsorSegmentData> = emptyList(),
)

/**
 * Single persistent ExoPlayer + MediaSource engine for Watch playback (MeeTube-style DASH MPD).
 *
 * - Builds real DASH manifests via DashManifestParser + DashMediaSource from SmartTube's
 *   MediaItemFormatInfo.createMpdStream() so ALL resolutions (144p–4K) and codecs (H.264/VP9/AV1)
 *   play adaptively with proper byte-range SegmentBase init/index headers.
 * - Uses DefaultTrackSelector to enforce preferred max height (default 720p) and codec
 *   (default H.264 / video/avc), and allows instant quality switching via TrackSelectionOverride
 *   without reloading or resetting position.
 * - Keeps hardware decoding (OMX.qcom) default while reusing one ExoPlayer + one Surface
 *   across all video switches, portrait/center-stage transitions, and miniplayer states.
 */
@OptIn(UnstableApi::class)
object PlaybackEngine {
    private const val TAG = "VeloTubePlayer"
    private val GENERATED_MPD_URI: Uri = Uri.parse("https://velotube.local/generated.mpd")
    private val generatedSourceIds = AtomicInteger(1)

    @Volatile
    private var sharedPlayer: ExoPlayer? = null

    @Volatile
    var trackSelector: DefaultTrackSelector? = null
        private set

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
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
            ChannelAvatarCache.init(appCtx)

            val selector = DefaultTrackSelector(appCtx).apply {
                // Default: 720p H.264 (square-safe 1280x1280 for both 16:9 and 9:16 videos)
                setParameters(
                    buildUponParameters()
                        .setMaxVideoSize(1280, 1280)
                        .setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264)
                        .setForceHighestSupportedBitrate(false)
                        .build()
                )
            }
            trackSelector = selector

            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(10_000, 45_000, 1_000, 2_500)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build()

            val player = ExoPlayer.Builder(appCtx)
                .setTrackSelector(selector)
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

    private fun maxDimensionForHeight(height: Int): Int = when {
        height <= 0 -> Int.MAX_VALUE
        height <= 144 -> 256
        height <= 240 -> 426
        height <= 360 -> 640
        height <= 480 -> 854
        height <= 720 -> 1280
        height <= 1080 -> 1920
        height <= 1440 -> 2560
        else -> 3840
    }

    fun applyPreferredTrackParams(maxHeight: Int, codec: VideoCodec) {
        val selector = trackSelector ?: return
        val maxDim = maxDimensionForHeight(maxHeight)
        val builder = selector.buildUponParameters()
            .setMaxVideoSize(maxDim, maxDim)
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        when (codec) {
            VideoCodec.H264 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264)
            VideoCodec.VP9 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_VP9)
            VideoCodec.AV1 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_AV1)
            VideoCodec.AUTO -> builder.setPreferredVideoMimeTypes()
        }
        selector.setParameters(builder.build())
    }

    /**
     * Builds a DASH MediaSource directly from SmartTube's generated MPD XML (MeeTube pattern).
     * Returns null if parsing fails or if the manifest is dynamic/live.
     */
    fun buildDashSourceFromMpd(
        mpdXml: String,
        title: String,
        artist: String,
        artworkUrl: String? = null,
    ): MediaSource? {
        return try {
            // Skip dynamic live manifests here — caller uses HLS or remote dashManifestUrl
            if (mpdXml.contains("type=\"dynamic\"", ignoreCase = true)) {
                return null
            }
            val parser = DashManifestParser()
            val manifest = parser.parse(
                GENERATED_MPD_URI,
                ByteArrayInputStream(mpdXml.toByteArray(Charsets.UTF_8)),
            )
            val meta = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .apply { artworkUrl?.let { setArtworkUri(Uri.parse(it)) } }
                .build()
            val item = MediaItem.Builder()
                .setMediaId("velotube-dash-${generatedSourceIds.incrementAndGet()}")
                .setUri(GENERATED_MPD_URI)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setMediaMetadata(meta)
                .build()
            DashMediaSource.Factory(
                DefaultDashChunkSource.Factory(dataSourceFactory),
                null,
            ).createMediaSource(manifest, item)
        } catch (t: Throwable) {
            Log.w(TAG, "buildDashSourceFromMpd failed, falling back", t)
            null
        }
    }

    fun buildMediaSource(
        mediaId: String,
        title: String,
        artist: String,
        videoUrl: String?,
        audioUrl: String?,
        mpdXml: String? = null,
        hlsUrl: String? = null,
        dashUrl: String? = null,
        artworkUrl: String? = null,
    ): MediaSource? {
        // 1. Primary path (MeeTube): Generated MPD DASH manifest -> ALL qualities & codecs!
        if (!mpdXml.isNullOrBlank()) {
            buildDashSourceFromMpd(mpdXml, title, artist, artworkUrl)?.let { return it }
        }

        val meta = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .apply { artworkUrl?.let { setArtworkUri(Uri.parse(it)) } }
            .build()

        // 2. Remote DASH manifest URL (e.g. live streams)
        if (!dashUrl.isNullOrBlank()) {
            val item = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(dashUrl)
                .setMimeType(MimeTypes.APPLICATION_MPD)
                .setMediaMetadata(meta)
                .build()
            return DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
        }

        // 3. HLS manifest URL (live streams / fallback)
        if (!hlsUrl.isNullOrBlank()) {
            val item = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(hlsUrl)
                .setMimeType(MimeTypes.APPLICATION_M3U8)
                .setMediaMetadata(meta)
                .build()
            return DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(item)
        }

        // 4. Separate adaptive video + audio URLs via MergingMediaSource
        if (!videoUrl.isNullOrBlank() && !audioUrl.isNullOrBlank()) {
            val videoItem = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(videoUrl)
                .setMediaMetadata(meta)
                .build()
            val videoSource = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(videoItem)
            val audioSource = ProgressiveMediaSource.Factory(dataSourceFactory).createMediaSource(MediaItem.fromUri(audioUrl))
            return MergingMediaSource(true, true, videoSource, audioSource)
        }

        // 5. Progressive URL fallback
        if (!videoUrl.isNullOrBlank()) {
            val videoItem = MediaItem.Builder()
                .setMediaId(mediaId)
                .setUri(videoUrl)
                .setMediaMetadata(meta)
                .build()
            return DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(videoItem)
        }

        return null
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
        set(value) {
            field?.removeListener(trackListener)
            field = value
            value?.addListener(trackListener)
        }

    private var lastSkippedStartMs: Long = -1L
    private var lastDetail: VideoDetail? = null
    private var lastArtworkUrl: String? = null
    private var lastPrefHeight: Int = 720
    private var lastPrefCodec: VideoCodec = VideoCodec.H264
    private var manualQualityLabel: String? = null

    private val trackListener = object : Player.Listener {
        override fun onTracksChanged(tracks: Tracks) {
            syncTracksFromPlayer(tracks)
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            player?.currentTracks?.let { syncTracksFromPlayer(it) }
        }

        override fun onRenderedFirstFrame() {
            player?.currentTracks?.let { syncTracksFromPlayer(it) }
        }
    }

    private fun formatCodecTag(mime: String?, codecs: String?): String {
        val m = mime.orEmpty().lowercase()
        val c = codecs.orEmpty().lowercase()
        return when {
            m.contains("avc") || c.startsWith("avc") -> "H.264"
            m.contains("vp9") || c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
            m.contains("av01") || c.startsWith("av01") -> "AV1"
            else -> ""
        }
    }

    private fun formatLabelFor(fmt: androidx.media3.common.Format): String {
        val h = fmt.height
        val fps = if (fmt.frameRate > 0f) fmt.frameRate.toInt() else 0
        val fpsSuffix = if (fps >= 48) "60" else ""
        val codecTag = formatCodecTag(fmt.sampleMimeType, fmt.codecs)
        return if (codecTag.isNotEmpty()) "${h}p$fpsSuffix · $codecTag" else "${h}p$fpsSuffix"
    }

    private fun syncTracksFromPlayer(tracks: Tracks) {
        val p = player ?: return
        val activeFmt = p.videoFormat
        val activeLabelFromFormat = activeFmt?.takeIf { it.height > 0 }?.let { formatLabelFor(it) }
        val resolvedActiveLabel = manualQualityLabel ?: activeLabelFromFormat

        val options = mutableListOf<StreamQualityOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                val h = fmt.height
                if (h <= 0) continue
                val fps = if (fmt.frameRate > 0f) fmt.frameRate.toInt() else 0
                val label = formatLabelFor(fmt)
                options.add(
                    StreamQualityOption(
                        label = label,
                        height = h,
                        mimeType = fmt.sampleMimeType.orEmpty(),
                        isDash = true,
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        fps = fps,
                        isSelected = (resolvedActiveLabel != null && label == resolvedActiveLabel),
                    )
                )
            }
        }

        if (options.isNotEmpty()) {
            val deduped = options
                .sortedWith(
                    compareByDescending<StreamQualityOption> { it.isSelected }
                        .thenByDescending { it.height }
                        .thenByDescending { it.fps }
                )
                .distinctBy { it.label }
                .sortedWith(
                    compareByDescending<StreamQualityOption> { it.height }
                        .thenByDescending { it.fps }
                        .thenBy { it.label }
                )
            _state.value = _state.value.copy(
                availableQualities = deduped,
                activeQualityLabel = resolvedActiveLabel ?: _state.value.activeQualityLabel,
            )
        } else if (activeLabelFromFormat != null) {
            _state.value = _state.value.copy(activeQualityLabel = activeLabelFromFormat)
        }
    }

    fun bindVideo(
        detail: VideoDetail,
        streamUrl: String?,
        audioUrl: String?,
        preferredHeight: Int = 720,
        preferredCodec: VideoCodec = VideoCodec.H264,
        qualityLabel: String = "Auto",
        artworkUrl: String? = null,
    ) {
        val p = player ?: return
        lastDetail = detail
        lastArtworkUrl = artworkUrl
        lastPrefHeight = preferredHeight
        lastPrefCodec = preferredCodec
        manualQualityLabel = null
        PlaybackEngine.applyPreferredTrackParams(preferredHeight, preferredCodec)

        val source = PlaybackEngine.buildMediaSource(
            mediaId = detail.videoId,
            title = detail.title,
            artist = detail.author,
            videoUrl = streamUrl,
            audioUrl = audioUrl,
            mpdXml = detail.mpdXml,
            hlsUrl = detail.hlsUrl,
            dashUrl = detail.dashUrl,
            artworkUrl = artworkUrl,
        ) ?: return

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
            availableQualities = detail.qualities,
            sponsorSegments = detail.sponsorSegments,
        )
    }

    /**
     * Recovers playback cleanly if the OS/surface tore down the player or codec while backgrounded.
     */
    fun recoverIfNeeded(autoPlay: Boolean = false) {
        val p = player ?: return
        val d = lastDetail ?: return
        if (_state.value.videoId == null) return
        if (p.playbackState == Player.STATE_IDLE || p.playerError != null || p.mediaItemCount == 0) {
            val resumePos = _state.value.positionMs.coerceAtLeast(0L)
            PlaybackEngine.applyPreferredTrackParams(lastPrefHeight, lastPrefCodec)
            val source = PlaybackEngine.buildMediaSource(
                mediaId = d.videoId,
                title = d.title,
                artist = d.author,
                videoUrl = d.defaultStreamUrl,
                audioUrl = d.defaultAudioUrl,
                mpdXml = d.mpdXml,
                hlsUrl = d.hlsUrl,
                dashUrl = d.dashUrl,
                artworkUrl = lastArtworkUrl,
            ) ?: return
            p.setMediaSource(source, resumePos)
            p.prepare()
            p.playWhenReady = autoPlay
        }
    }

    /**
     * Updates title/author/metadata/sponsorSegments once async metadata finishes loading,
     * without interrupting active playback!
     */
    fun patchMetadata(
        title: String? = null,
        channelName: String? = null,
        durationMs: Long = 0L,
        sponsorSegments: List<SponsorSegmentData>? = null,
    ) {
        val cur = _state.value
        _state.value = cur.copy(
            title = title?.takeIf { it.isNotBlank() } ?: cur.title,
            channelName = channelName?.takeIf { it.isNotBlank() } ?: cur.channelName,
            durationMs = if (durationMs > 0L) durationMs else cur.durationMs,
            sponsorSegments = sponsorSegments ?: cur.sponsorSegments,
        )
    }

    /**
     * Instant quality switch using TrackSelectionOverride for DASH tracks (zero reload, zero restart),
     * falling back to media source swap only for legacy progressive URLs.
     */
    fun switchQuality(option: StreamQualityOption) {
        val p = player ?: return
        val selector = PlaybackEngine.trackSelector
        val cur = _state.value
        manualQualityLabel = option.label

        if (option.groupIndex >= 0 && option.trackIndex >= 0 && selector != null) {
            val group = p.currentTracks.groups.getOrNull(option.groupIndex)
            if (group != null && group.type == C.TRACK_TYPE_VIDEO && option.trackIndex < group.length) {
                val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(option.trackIndex))
                selector.setParameters(
                    selector.buildUponParameters()
                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                        .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                        .addOverride(override)
                        .build()
                )
                _state.value = cur.copy(
                    activeQualityLabel = option.label,
                    availableQualities = cur.availableQualities.map {
                        it.copy(isSelected = it.label == option.label)
                    },
                )
                return
            }
        }

        if (option.url.isNotBlank()) {
            val pos = p.currentPosition.coerceAtLeast(0L)
            val wasPlaying = p.playWhenReady
            val source = PlaybackEngine.buildMediaSource(
                mediaId = cur.videoId.orEmpty(),
                title = cur.title,
                artist = cur.channelName,
                videoUrl = option.url,
                audioUrl = option.audioUrl,
                artworkUrl = cur.thumbnailUrl,
            ) ?: return
            p.setMediaSource(source, pos)
            p.prepare()
            p.playWhenReady = wasPlaying
            _state.value = cur.copy(
                activeQualityLabel = option.label,
                availableQualities = cur.availableQualities.map {
                    it.copy(isSelected = it.label == option.label)
                },
            )
        }
    }

    /** Resets quality selection back to Auto with preferred max height & codec. */
    fun resetQualityToAuto(maxHeight: Int, codec: VideoCodec) {
        manualQualityLabel = null
        lastPrefHeight = maxHeight
        lastPrefCodec = codec
        PlaybackEngine.applyPreferredTrackParams(maxHeight, codec)
        val p = player
        val actualLabel = p?.videoFormat?.takeIf { it.height > 0 }?.let { formatLabelFor(it) }
            ?: "Auto (${if (maxHeight > 0) "${maxHeight}p" else "Max"})"
        val cur = _state.value
        _state.value = cur.copy(
            activeQualityLabel = actualLabel,
            availableQualities = cur.availableQualities.map { it.copy(isSelected = it.label == actualLabel) },
        )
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
        if (p.playbackState == Player.STATE_IDLE || p.playerError != null || p.mediaItemCount == 0) {
            recoverIfNeeded(autoPlay = true)
            _state.value = _state.value.copy(isPlaying = true)
            return
        }
        if (p.isPlaying) {
            p.pause()
            _state.value = _state.value.copy(isPlaying = false)
        } else {
            p.play()
            _state.value = _state.value.copy(isPlaying = true)
        }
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
