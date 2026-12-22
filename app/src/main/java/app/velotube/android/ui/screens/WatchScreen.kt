package app.velotube.android.ui.screens

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.velotube.android.data.AppStateCache
import app.velotube.android.data.NowPlayingState
import app.velotube.android.data.PlaybackStateHolder
import app.velotube.android.data.VideoCard
import app.velotube.android.data.VideoDetail
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.data.formatDuration
import app.velotube.android.ui.components.CommentsSheetContent
import app.velotube.android.ui.components.CompactVideoRow
import app.velotube.android.ui.components.ExpressiveLoader
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watch UI overlay — rendered in 1:1 lockstep with the persistent root PlayerView!
 * Translation/scale/corners are controlled by VeloTubeRoot so the video NEVER freezes at the top
 * during minimize animations.
 *
 * Gestures:
 *  - Swipe down ON video area  -> minimizes to miniplayer pill
 *  - Swipe UP   ON video area  -> enters Landscape Fullscreen
 *  - Swipe down BELOW video    -> enters Portrait Center-Stage Mode (via NestedScrollConnection!)
 *  - Bottom-right button       -> toggles Landscape Fullscreen
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchOverlay(
    videoId: String,
    fallbackCard: VideoCard?,
    repository: YouTubeRepository,
    cache: AppStateCache,
    playback: PlaybackStateHolder,
    nowPlaying: NowPlayingState,
    centerStageMode: Boolean,
    isFullscreen: Boolean,
    onCenterStageChange: (Boolean) -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
    onDragYChange: (Float) -> Unit,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    onVideoClick: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember(videoId) { mutableStateOf(cache.videoDetails[videoId]) }
    var isLoading by remember(videoId) { mutableStateOf(detail == null) }
    var errorMsg by remember(videoId) { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var descriptionExpanded by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var isSpeed2x by remember { mutableStateOf(false) }
    var skipFeedbackText by remember { mutableStateOf<String?>(null) }
    var isLiked by remember(videoId) { mutableStateOf((detail?.likeStatus ?: 0) == 1) }
    var initialLiked by remember(videoId) { mutableStateOf((detail?.likeStatus ?: 0) == 1) }
    var isSubscribed by remember(videoId) { mutableStateOf(detail?.isSubscribed == true) }

    // CRITICAL FIX: Never reload/restart if this video is already playing in PlaybackEngine!
    LaunchedEffect(videoId) {
        val alreadyPlayingThisVideo =
            nowPlaying.videoId == videoId && playback.player?.currentMediaItem != null
        val cached = cache.videoDetails[videoId]
        if (cached != null) {
            detail = cached
            isLiked = cached.likeStatus == 1
            initialLiked = cached.likeStatus == 1
            isSubscribed = cached.isSubscribed
            isLoading = false
            if (alreadyPlayingThisVideo) return@LaunchedEffect
        }

        if (alreadyPlayingThisVideo) {
            isLoading = false
            return@LaunchedEffect
        }

        isLoading = true
        errorMsg = null
        val prefHeight = repository.currentPreferredHeight()
        val prefCodec = repository.currentPreferredCodec()

        // Step 1 (FAST): Fetch formatInfo only so ExoPlayer starts buffering IMMEDIATELY (MeeTube-style)
        val fastStream = runCatching { repository.loadVideoStreamFast(videoId) }
            .onFailure { err -> errorMsg = err.message ?: "Failed to load video." }
            .getOrNull()

        if (fastStream != null) {
            detail = fastStream
            cache.videoDetails[videoId] = fastStream
            isLoading = false
            val initialLabel = "Auto (${if (prefHeight > 0) "${prefHeight}p" else "Max"})"
            playback.bindVideo(
                detail = fastStream,
                streamUrl = fastStream.defaultStreamUrl,
                audioUrl = fastStream.defaultAudioUrl,
                preferredHeight = prefHeight,
                preferredCodec = prefCodec,
                qualityLabel = initialLabel,
                artworkUrl = fallbackCard?.thumbnailUrl,
            )

            // Step 2: Enrich metadata, SponsorBlock, suggestions & chapters in parallel without blocking video
            runCatching { repository.loadVideoDetail(videoId, existingStream = fastStream) }
                .onSuccess { enriched ->
                    cache.videoDetails[videoId] = enriched
                    detail = enriched
                    isLiked = enriched.likeStatus == 1
                    initialLiked = enriched.likeStatus == 1
                    isSubscribed = enriched.isSubscribed
                    if (!enriched.channelId.isNullOrBlank() && !enriched.authorAvatarUrl.isNullOrBlank()) {
                        cache.channelAvatars[enriched.channelId] = enriched.authorAvatarUrl
                    }
                    playback.patchMetadata(
                        title = enriched.title,
                        channelName = enriched.author,
                        durationMs = enriched.durationMs,
                        sponsorSegments = enriched.sponsorSegments,
                    )

                    // Step 3: Quietly fetch the first comment for the preview card
                    val cKey = enriched.commentsKey
                    if (!cKey.isNullOrBlank()) {
                        scope.launch {
                            val top = repository.loadTopComment(cKey)
                            if (top != null) {
                                val withComment = (cache.videoDetails[videoId] ?: enriched).copy(firstComment = top)
                                cache.videoDetails[videoId] = withComment
                                detail = withComment
                            }
                        }
                    }
                }
        } else {
            if (errorMsg == null) errorMsg = "No playable stream returned for this video."
            isLoading = false
        }
    }

    LaunchedEffect(controlsVisible, nowPlaying.isPlaying) {
        if (controlsVisible && nowPlaying.isPlaying) {
            delay(3500)
            controlsVisible = false
        }
    }

    LaunchedEffect(nowPlaying.lastSkippedLabel) {
        if (nowPlaying.lastSkippedLabel != null) {
            delay(2600)
            playback.clearSkippedToast()
        }
    }

    // Track drag directly inside player box and mirror to root so BOTH video & UI animate together!
    var rawPlayerDragY by remember { mutableFloatStateOf(0f) }

    val listState = rememberLazyListState()
    var overscrollDownAccum by remember { mutableFloatStateOf(0f) }
    val nestedScrollConnection = remember(centerStageMode, isFullscreen) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f &&
                    listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                ) {
                    overscrollDownAccum += available.y
                    if (!centerStageMode && !isFullscreen && overscrollDownAccum > 120f) {
                        overscrollDownAccum = 0f
                        onCenterStageChange(true)
                        return Offset(0f, available.y)
                    }
                } else if (available.y < 0f) {
                    overscrollDownAccum = 0f
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f &&
                    listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                ) {
                    overscrollDownAccum += available.y
                    if (!centerStageMode && !isFullscreen && overscrollDownAccum > 120f) {
                        overscrollDownAccum = 0f
                        onCenterStageChange(true)
                    }
                }
                return Offset.Zero
            }
        }
    }

    val containerBg = if (centerStageMode || isFullscreen) Color.Transparent else MaterialTheme.colorScheme.background

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .then(if (!isFullscreen) Modifier.statusBarsPadding() else Modifier),
    ) {
        val playerTouchModifier = if (centerStageMode || isFullscreen) {
            Modifier.fillMaxWidth().weight(1f)
        } else {
            Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        }

        LaunchedEffect(skipFeedbackText) {
            if (skipFeedbackText != null) {
                delay(650L)
                skipFeedbackText = null
            }
        }

        // Video touch/controls area sitting directly over the persistent root PlayerView
        Box(
            modifier = playerTouchModifier
                .pointerInput(centerStageMode, isFullscreen) {
                    detectVerticalDragGestures(
                        onDragStart = { rawPlayerDragY = 0f },
                        onDragEnd = {
                            when {
                                // In center-stage mode: swipe UP returns to portrait top (NEVER fullscreen!)
                                centerStageMode && !isFullscreen && rawPlayerDragY < -80f -> {
                                    rawPlayerDragY = 0f
                                    onDragYChange(0f)
                                    onCenterStageChange(false)
                                }
                                // ONLY in normal top portrait mode: swipe UP goes straight to Landscape Fullscreen!
                                !isFullscreen && !centerStageMode && rawPlayerDragY < -95f -> {
                                    rawPlayerDragY = 0f
                                    onDragYChange(0f)
                                    onFullscreenChange(true)
                                }
                                // Swipe DOWN in Fullscreen -> Exit Fullscreen back to portrait
                                isFullscreen && rawPlayerDragY > 110f -> {
                                    rawPlayerDragY = 0f
                                    onDragYChange(0f)
                                    onFullscreenChange(false)
                                }
                                // Swipe DOWN on video -> Minimize to miniplayer pill
                                !isFullscreen && rawPlayerDragY > 120f -> {
                                    rawPlayerDragY = 0f
                                    onMinimize()
                                }
                                else -> {
                                    rawPlayerDragY = 0f
                                    onDragYChange(0f)
                                }
                            }
                        },
                        onDragCancel = {
                            rawPlayerDragY = 0f
                            onDragYChange(0f)
                        },
                        onVerticalDrag = { _, dragAmount ->
                            rawPlayerDragY = (rawPlayerDragY + dragAmount).coerceIn(-220f, 1100f)
                            if (!isFullscreen && rawPlayerDragY > 0f) {
                                onDragYChange(rawPlayerDragY)
                            }
                        },
                    )
                }
                .pointerInput(videoId) {
                    detectTapGestures(
                        onTap = { controlsVisible = !controlsVisible },
                        onDoubleTap = { offset ->
                            if (offset.x < size.width / 2f) {
                                playback.seekBy(-10_000L)
                                skipFeedbackText = "« 10s"
                            } else {
                                playback.seekBy(10_000L)
                                skipFeedbackText = "10s »"
                            }
                        },
                        onLongPress = {
                            isSpeed2x = true
                            playback.player?.playbackParameters = androidx.media3.common.PlaybackParameters(2f)
                        },
                        onPress = {
                            tryAwaitRelease()
                            if (isSpeed2x) {
                                isSpeed2x = false
                                playback.player?.playbackParameters =
                                    androidx.media3.common.PlaybackParameters(nowPlaying.speed)
                            }
                        },
                    )
                },
        ) {
            if ((nowPlaying.isBuffering || isLoading) && !controlsVisible) {
                ExpressiveLoader(modifier = Modifier.align(Alignment.Center))
            }

            // Subtle "2x" badge at top when holding for 2x playback
            androidx.compose.animation.AnimatedVisibility(
                visible = isSpeed2x,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            ) {
                Surface(shape = RoundedCornerShape(16.dp), color = Color(0xCC000000)) {
                    Text(
                        text = "2x ▶▶",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            // Double-tap seek feedback pill (-10s / +10s)
            androidx.compose.animation.AnimatedVisibility(
                visible = skipFeedbackText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center),
            ) {
                Surface(shape = RoundedCornerShape(20.dp), color = Color(0xBB000000)) {
                    Text(
                        text = skipFeedbackText.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp),
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = nowPlaying.lastSkippedLabel != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            ) {
                Surface(shape = RoundedCornerShape(20.dp), color = Color(0xFF00C853)) {
                    Text(
                        text = nowPlaying.lastSkippedLabel.orEmpty(),
                        color = Color.Black,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize().background(Color(0x66000000))) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                if (isFullscreen) onFullscreenChange(false) else onMinimize()
                            },
                        ) {
                            Icon(Icons.Rounded.KeyboardArrowDown, "Minimize", tint = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0x88000000),
                            modifier = Modifier.clickable { showQualitySheet = true },
                        ) {
                            Text(
                                text = nowPlaying.activeQualityLabel,
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                        if (!isFullscreen) {
                            Spacer(Modifier.width(4.dp))
                            IconButton(onClick = { onCenterStageChange(!centerStageMode) }) {
                                Icon(
                                    imageVector = if (centerStageMode) Icons.Rounded.CloseFullscreen
                                    else Icons.Rounded.OpenInFull,
                                    contentDescription = "Toggle center mode",
                                    tint = Color.White,
                                )
                            }
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White)
                        }
                    }

                    // Center controls shifted slightly higher; Play/Pause turns into spinner when loading/buffering
                    Row(
                        modifier = Modifier.align(Alignment.Center).padding(bottom = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { playback.seekBy(-10_000L) },
                            modifier = Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)),
                        ) {
                            Icon(Icons.Rounded.Replay10, "Back 10s", tint = Color.White)
                        }
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(54.dp).clickable { playback.togglePlayPause() },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                if (nowPlaying.isBuffering || isLoading) {
                                    androidx.compose.material3.CircularProgressIndicator(
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(26.dp),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (nowPlaying.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Play/Pause",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { playback.seekBy(10_000L) },
                            modifier = Modifier.size(44.dp).clip(CircleShape).background(Color(0x55000000)),
                        ) {
                            Icon(Icons.Rounded.Forward10, "Forward 10s", tint = Color.White)
                        }
                    }

                    // Compact lower seekbar + chapter dividers + SponsorBlock markers + bottom-right Fullscreen button
                    val duration = nowPlaying.durationMs.coerceAtLeast(1L)
                    val chapters = detail?.chapters.orEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 10.dp, vertical = 0.dp),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(26.dp)) {
                            Slider(
                                value = nowPlaying.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                                valueRange = 0f..duration.toFloat(),
                                onValueChange = { playback.seekTo(it.toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color(0x66FFFFFF),
                                ),
                                modifier = Modifier.align(Alignment.Center),
                            )
                            if (nowPlaying.sponsorSegments.isNotEmpty() || chapters.isNotEmpty()) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .align(Alignment.Center)
                                        .padding(horizontal = 10.dp),
                                ) {
                                    // SponsorBlock segments
                                    nowPlaying.sponsorSegments.forEach { seg ->
                                        val startX = (seg.startMs.toFloat() / duration) * size.width
                                        val endX = (seg.endMs.toFloat() / duration) * size.width
                                        drawRect(
                                            color = Color(0xFF00E676),
                                            topLeft = Offset(startX, 0f),
                                            size = Size((endX - startX).coerceAtLeast(4f), size.height),
                                        )
                                    }
                                    // Chapter start/end notch dividers
                                    chapters.forEach { ch ->
                                        if (ch.startMs > 0L) {
                                            val x = (ch.startMs.toFloat() / duration) * size.width
                                            drawRect(
                                                color = Color(0xEE000000),
                                                topLeft = Offset(x - 1.5f, -2f),
                                                size = Size(3f, size.height + 4f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${formatDuration(nowPlaying.positionMs).ifBlank { "0:00" }} / ${formatDuration(nowPlaying.durationMs).ifBlank { "0:00" }}",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Spacer(Modifier.weight(1f))
                            IconButton(
                                onClick = { onFullscreenChange(!isFullscreen) },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    contentDescription = if (isFullscreen) "Exit fullscreen" else "Fullscreen",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Hidden completely in landscape fullscreen!
        if (!isFullscreen) {
            var lowerSwipeAccum by remember { mutableFloatStateOf(0f) }

            AnimatedContent(
                targetState = centerStageMode,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                modifier = (if (centerStageMode) Modifier.fillMaxWidth() else Modifier.weight(1f))
                    .background(containerBg)
                    .nestedScroll(nestedScrollConnection)
                    .pointerInput(centerStageMode) {
                        detectVerticalDragGestures(
                            onDragStart = { lowerSwipeAccum = 0f },
                            onDragEnd = {
                                if (!centerStageMode && lowerSwipeAccum > 80f) {
                                    onCenterStageChange(true)
                                } else if (centerStageMode && lowerSwipeAccum < -65f) {
                                    onCenterStageChange(false)
                                }
                                lowerSwipeAccum = 0f
                            },
                            onDragCancel = { lowerSwipeAccum = 0f },
                            onVerticalDrag = { _, dragAmount -> lowerSwipeAccum += dragAmount },
                        )
                    },
                label = "watch_lower_content",
            ) { centered ->
                if (centered) {
                    val d = detail
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = d?.title ?: nowPlaying.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = d?.author ?: nowPlaying.channelName,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFB8B8C2),
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = { onCenterStageChange(false) },
                            shape = RoundedCornerShape(16.dp),
                        ) { Text("Details") }
                    }
                } else {
                    when {
                        isLoading && detail == null -> {
                            ExpressiveLoader(
                                modifier = Modifier.fillMaxSize(),
                                message = "Loading video...",
                            )
                        }

                        errorMsg != null && detail == null -> {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = errorMsg.orEmpty(),
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                            }
                        }

                        else -> {
                            val d = detail ?: return@AnimatedContent
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                // Explicit drag handle bar to pull down into Center-Stage Mode
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp, bottom = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(width = 40.dp, height = 4.dp)
                                                .clip(RoundedCornerShape(2.dp))
                                                .background(MaterialTheme.colorScheme.outlineVariant)
                                        )
                                    }
                                }

                                item {
                                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)) {
                                        Text(
                                            text = d.title,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = if (descriptionExpanded) 10 else 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.clickable { descriptionExpanded = !descriptionExpanded },
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        val stats = listOfNotNull(d.viewCount, d.publishedDate).joinToString(" • ")
                                        if (stats.isNotBlank()) {
                                            Text(
                                                text = stats,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val displayAuthor = d.author.takeIf { it.isNotBlank() }
                                            ?: fallbackCard?.channelName?.takeIf { it.isNotBlank() }
                                            ?: nowPlaying.channelName.takeIf { it.isNotBlank() }
                                            ?: "Channel"
                                        val displayChannelId = d.channelId ?: fallbackCard?.channelId
                                        val displayAvatar = d.authorAvatarUrl
                                            ?: app.velotube.android.data.ChannelAvatarCache.get(displayChannelId, displayAuthor)
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                                .clickable { displayChannelId?.let { onChannelClick(it, displayAuthor) } },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (!displayAvatar.isNullOrBlank()) {
                                                AsyncImage(
                                                    model = displayAvatar,
                                                    contentDescription = displayAuthor,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize(),
                                                )
                                            } else {
                                                Text(
                                                    text = displayAuthor.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                                                    style = MaterialTheme.typography.titleMedium,
                                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                )
                                            }
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clickable { displayChannelId?.let { onChannelClick(it, displayAuthor) } },
                                        ) {
                                            Text(
                                                text = displayAuthor,
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            d.subscriberCount?.takeIf { it.isNotBlank() }?.let {
                                                Text(
                                                    text = it,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (isSubscribed) {
                                            FilledTonalButton(
                                                onClick = {
                                                    isSubscribed = false
                                                    d.channelId?.let { cid -> scope.launch { repository.setSubscribe(cid, false) } }
                                                },
                                                shape = RoundedCornerShape(18.dp),
                                            ) { Text("Subscribed") }
                                        } else {
                                            Button(
                                                onClick = {
                                                    isSubscribed = true
                                                    d.channelId?.let { cid -> scope.launch { repository.setSubscribe(cid, true) } }
                                                },
                                                shape = RoundedCornerShape(18.dp),
                                            ) { Text("Subscribe") }
                                        }
                                    }
                                }

                                item {
                                    // Live optimistic Like count adjustment (+1 / -1)
                                    val delta = when {
                                        isLiked && !initialLiked -> 1
                                        !isLiked && initialLiked -> -1
                                        else -> 0
                                    }
                                    val likeLabel = adjustLikeCount(d.likeCount, delta)

                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.ThumbUp,
                                                label = likeLabel,
                                                highlighted = isLiked,
                                                onClick = {
                                                    val prev = isLiked
                                                    isLiked = !prev
                                                    scope.launch { repository.setLike(d.videoId, true, prev) }
                                                },
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.ThumbDown,
                                                label = d.dislikeCount ?: "Dislike",
                                                onClick = {
                                                    isLiked = false
                                                    scope.launch { repository.setLike(d.videoId, false, false) }
                                                },
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.AutoMirrored.Rounded.Comment,
                                                label = "Comments",
                                                onClick = { showCommentsSheet = true },
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.Tune,
                                                label = nowPlaying.activeQualityLabel,
                                                onClick = { showQualitySheet = true },
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.Speed,
                                                label = "${nowPlaying.speed}x",
                                                onClick = { showSpeedSheet = true },
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.PictureInPictureAlt,
                                                label = "PiP",
                                                onClick = onEnterPip,
                                            )
                                        }
                                        item {
                                            ActionPill(
                                                icon = Icons.Rounded.Share,
                                                label = "Share",
                                                onClick = {
                                                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                        type = "text/plain"
                                                        putExtra(Intent.EXTRA_TEXT, "https://youtu.be/${d.videoId}")
                                                    }
                                                    context.startActivity(Intent.createChooser(shareIntent, "Share video"))
                                                },
                                            )
                                        }
                                    }
                                }

                                if (d.chapters.isNotEmpty()) {
                                    item {
                                        LazyRow(
                                            contentPadding = PaddingValues(horizontal = 16.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            items(d.chapters) { ch ->
                                                Surface(
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                    modifier = Modifier.clickable { playback.seekTo(ch.startMs) },
                                                ) {
                                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                                        Text(
                                                            text = formatDuration(ch.startMs),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary,
                                                        )
                                                        Text(
                                                            text = ch.title,
                                                            style = MaterialTheme.typography.labelLarge,
                                                            maxLines = 1,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (descriptionExpanded && d.description.isNotBlank()) {
                                    item {
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                        ) {
                                            Text(
                                                text = d.description,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(14.dp),
                                            )
                                        }
                                    }
                                }

                                // Comments preview card — automatically displays the TOP COMMENT!
                                if (!d.commentsKey.isNullOrBlank()) {
                                    item {
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                                .clickable { showCommentsSheet = true },
                                        ) {
                                            Column(modifier = Modifier.padding(14.dp)) {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        Icons.AutoMirrored.Rounded.Comment,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp),
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text("Comments", style = MaterialTheme.typography.titleMedium)
                                                    Spacer(Modifier.weight(1f))
                                                    Text(
                                                        "View all",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.primary,
                                                    )
                                                }
                                                val top = d.firstComment
                                                if (top != null) {
                                                    Spacer(Modifier.height(10.dp))
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(28.dp)
                                                                .clip(CircleShape)
                                                                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                        ) {
                                                            AsyncImage(
                                                                model = top.authorPhoto,
                                                                contentDescription = top.authorName,
                                                                contentScale = ContentScale.Crop,
                                                                modifier = Modifier.fillMaxSize(),
                                                            )
                                                        }
                                                        Spacer(Modifier.width(10.dp))
                                                        Text(
                                                            text = top.message,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 2,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (d.suggestions.isNotEmpty()) {
                                    item {
                                        Text(
                                            text = "Up next",
                                            style = MaterialTheme.typography.titleLarge,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                                        )
                                    }
                                    itemsIndexed(d.suggestions, key = { i, v -> "sug-${v.id}-$i" }) { _, sug ->
                                        CompactVideoRow(video = sug, onClick = { onVideoClick(sug) })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCommentsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showCommentsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            CommentsSheetContent(
                commentsKey = detail?.commentsKey,
                repository = repository,
                modifier = Modifier.height(520.dp),
            )
        }
    }

    if (showQualitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Quality & codec", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                val opts = nowPlaying.availableQualities.ifEmpty { detail?.qualities.orEmpty() }
                val prefH = repository.currentPreferredHeight()
                val prefC = repository.currentPreferredCodec()
                // Auto option at top
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            playback.resetQualityToAuto(prefH, prefC)
                            showQualitySheet = false
                        }
                        .padding(vertical = 12.dp, horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Auto (${if (prefH > 0) "${prefH}p" else "Best"} · ${prefC.label})",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (nowPlaying.activeQualityLabel.startsWith("Auto")) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (opts.isEmpty()) {
                    Text(
                        "Loading stream formats...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        items(opts) { opt ->
                            val selected = opt.label == nowPlaying.activeQualityLabel
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        playback.switchQuality(opt)
                                        showQualitySheet = false
                                    }
                                    .padding(vertical = 12.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showSpeedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSpeedSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Playback speed", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                playback.setSpeed(spd)
                                showSpeedSheet = false
                            }
                            .padding(vertical = 12.dp, horizontal = 12.dp),
                    ) {
                        Text(
                            text = if (spd == 1.0f) "Normal (1.0x)" else "${spd}x",
                            style = MaterialTheme.typography.titleMedium,
                            color = if (spd == nowPlaying.speed) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun adjustLikeCount(raw: String?, delta: Int): String {
    if (raw.isNullOrBlank()) return if (delta > 0) "1" else "Like"
    val clean = raw.replace(",", "").trim()
    val numeric = clean.toLongOrNull()
    if (numeric != null) {
        return (numeric + delta).coerceAtLeast(0L).toString()
    }
    return raw
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
