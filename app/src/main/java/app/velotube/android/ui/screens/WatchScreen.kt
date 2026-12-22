package app.velotube.android.ui.screens

import android.content.Intent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.Forward10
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.CommentData
import app.velotube.android.data.NowPlayingState
import app.velotube.android.data.PlaybackStateHolder
import app.velotube.android.data.VideoCard
import app.velotube.android.data.VideoDetail
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.data.formatDuration
import app.velotube.android.ui.components.CompactVideoRow
import app.velotube.android.ui.components.ExpressiveLoader
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchScreen(
    videoId: String,
    fallbackCard: VideoCard?,
    repository: YouTubeRepository,
    playback: PlaybackStateHolder,
    nowPlaying: NowPlayingState,
    isInPipMode: Boolean,
    onMinimize: () -> Unit,
    onEnterPip: () -> Unit,
    onVideoClick: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var detail by remember(videoId) { mutableStateOf<VideoDetail?>(null) }
    var isLoading by remember(videoId) { mutableStateOf(true) }
    var errorMsg by remember(videoId) { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var descriptionExpanded by remember { mutableStateOf(false) }
    var showCommentsSheet by remember { mutableStateOf(false) }
    var showQualitySheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var isLiked by remember(videoId) { mutableStateOf(false) }
    var isSubscribed by remember(videoId) { mutableStateOf(false) }

    // Portrait center-stage mode (slide down hides comments & Up Next, plays centered like YouTube/MeeTube)
    var centerStageMode by remember(videoId) { mutableStateOf(false) }

    // Live vertical drag offset for smooth springy minimize/center-stage gestures
    var rawDragY by remember { mutableFloatStateOf(0f) }
    val dragOffsetY by animateFloatAsState(
        targetValue = rawDragY,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "watch_drag_y",
    )
    val sheetScale by animateFloatAsState(
        targetValue = (1f - (dragOffsetY / 2400f)).coerceIn(0.88f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "watch_scale",
    )
    val sheetCorner by animateDpAsState(
        targetValue = if (dragOffsetY > 12f) 28.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "watch_corner",
    )

    LaunchedEffect(videoId) {
        if (nowPlaying.videoId == videoId && detail != null) return@LaunchedEffect
        isLoading = true
        errorMsg = null
        runCatching { repository.loadVideoDetail(videoId) }
            .onSuccess { d ->
                detail = d
                isLiked = d.likeStatus == 1
                isSubscribed = d.isSubscribed
                val url = d.defaultStreamUrl
                if (url != null) {
                    val label = d.qualities.firstOrNull { it.url == url }?.label ?: "720p"
                    playback.bindVideo(d, url, label)
                    playback.setThumbnail(fallbackCard?.thumbnailUrl)
                } else {
                    errorMsg = "No playable stream returned for this video."
                }
            }
            .onFailure { err ->
                errorMsg = err.message ?: "Failed to load video."
            }
        isLoading = false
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

    if (isInPipMode) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = playback.player
                    }
                },
                update = { it.player = playback.player },
                modifier = Modifier.fillMaxSize(),
            )
        }
        return
    }

    val containerBg = if (centerStageMode) Color.Black else MaterialTheme.colorScheme.background

    Column(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, dragOffsetY.roundToInt()) }
            .scale(sheetScale)
            .clip(RoundedCornerShape(sheetCorner))
            .background(containerBg)
            .statusBarsPadding(),
    ) {
        // Player Box (16:9 normally; fills & centers screen when in Portrait Center Stage Mode)
        val playerModifier = if (centerStageMode) {
            Modifier
                .fillMaxWidth()
                .weight(1f)
        } else {
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
        }

        Box(
            modifier = playerModifier
                .background(Color.Black)
                .pointerInput(centerStageMode) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            when {
                                // Big downward drag -> smoothly minimize to pill
                                rawDragY > 260f -> {
                                    rawDragY = 0f
                                    onMinimize()
                                }
                                // Medium downward drag in normal mode -> enter portrait center-stage mode
                                !centerStageMode && rawDragY > 95f -> {
                                    rawDragY = 0f
                                    centerStageMode = true
                                }
                                // Upward drag in center-stage mode -> restore comments & Up Next
                                centerStageMode && rawDragY < -80f -> {
                                    rawDragY = 0f
                                    centerStageMode = false
                                }
                                else -> rawDragY = 0f
                            }
                        },
                        onDragCancel = { rawDragY = 0f },
                        onVerticalDrag = { _, dragAmount ->
                            rawDragY = (rawDragY + dragAmount).coerceIn(-120f, 520f)
                        },
                    )
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { controlsVisible = !controlsVisible },
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = playback.player
                    }
                },
                update = { it.player = playback.player },
                modifier = Modifier
                    .fillMaxSize()
                    .align(Alignment.Center),
            )

            if (nowPlaying.isBuffering || isLoading) {
                ExpressiveLoader(modifier = Modifier.align(Alignment.Center))
            }

            // SponsorBlock skip toast pill
            androidx.compose.animation.AnimatedVisibility(
                visible = nowPlaying.lastSkippedLabel != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color(0xFF00C853),
                ) {
                    Text(
                        text = nowPlaying.lastSkippedLabel.orEmpty(),
                        color = Color.Black,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }

            // Expressive Controls Overlay
            androidx.compose.animation.AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onMinimize) {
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
                        Spacer(Modifier.width(4.dp))
                        IconButton(onClick = { centerStageMode = !centerStageMode }) {
                            Icon(
                                imageVector = if (centerStageMode) Icons.Rounded.CloseFullscreen
                                else Icons.Rounded.OpenInFull,
                                contentDescription = if (centerStageMode) "Show comments & queue" else "Center video",
                                tint = Color.White,
                            )
                        }
                        IconButton(onClick = onEnterPip) {
                            Icon(Icons.Rounded.PictureInPictureAlt, "PiP", tint = Color.White)
                        }
                    }

                    // Center transport
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { playback.seekBy(-10_000L) },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x55000000)),
                        ) {
                            Icon(Icons.Rounded.Replay10, "Back 10s", tint = Color.White)
                        }
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(60.dp)
                                .clickable { playback.togglePlayPause() },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (nowPlaying.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play/Pause",
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(34.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { playback.seekBy(10_000L) },
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Color(0x55000000)),
                        ) {
                            Icon(Icons.Rounded.Forward10, "Forward 10s", tint = Color.White)
                        }
                    }

                    // Bottom seekbar + SponsorBlock markers
                    val duration = nowPlaying.durationMs.coerceAtLeast(1L)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Slider(
                                value = nowPlaying.positionMs.toFloat().coerceIn(0f, duration.toFloat()),
                                valueRange = 0f..duration.toFloat(),
                                onValueChange = { playback.seekTo(it.toLong()) },
                                colors = SliderDefaults.colors(
                                    thumbColor = MaterialTheme.colorScheme.primary,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color(0x66FFFFFF),
                                ),
                            )
                            if (nowPlaying.sponsorSegments.isNotEmpty()) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .align(Alignment.Center)
                                        .padding(horizontal = 10.dp),
                                ) {
                                    nowPlaying.sponsorSegments.forEach { seg ->
                                        val startX = (seg.startMs.toFloat() / duration) * size.width
                                        val endX = (seg.endMs.toFloat() / duration) * size.width
                                        drawRect(
                                            color = Color(0xFF00E676),
                                            topLeft = Offset(startX, 0f),
                                            size = Size((endX - startX).coerceAtLeast(4f), size.height),
                                        )
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = formatDuration(nowPlaying.positionMs).ifBlank { "0:00" },
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                            Text(
                                text = formatDuration(nowPlaying.durationMs).ifBlank { "0:00" },
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
            }
        }

        // Smooth transition between Center Stage compact bar and Full Comments/Up-Next sheet
        AnimatedContent(
            targetState = centerStageMode,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = if (centerStageMode) Modifier.fillMaxWidth() else Modifier.weight(1f),
            label = "watch_lower_content",
        ) { centered ->
            if (centered) {
                // Minimal YouTube/MeeTube-style bottom bar with zero comments/Up Next clutter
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
                        onClick = { centerStageMode = false },
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Text("Details")
                    }
                }
            } else {
                // Normal Details, Chapters, Comments & Up Next
                when {
                    isLoading && detail == null -> {
                        ExpressiveLoader(
                            modifier = Modifier.fillMaxSize(),
                            message = "Fetching streams from SmartTube...",
                        )
                    }

                    errorMsg != null && detail == null -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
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
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 28.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondaryContainer)
                                            .clickable {
                                                d.channelId?.let { onChannelClick(it, d.author) }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (!d.authorAvatarUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = d.authorAvatarUrl,
                                                contentDescription = d.author,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        } else {
                                            Text(
                                                text = d.author.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable { d.channelId?.let { onChannelClick(it, d.author) } },
                                    ) {
                                        Text(
                                            text = d.author.ifBlank { "Channel" },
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
                                                d.channelId?.let { cid ->
                                                    scope.launch { repository.setSubscribe(cid, false) }
                                                }
                                            },
                                            shape = RoundedCornerShape(18.dp),
                                        ) { Text("Subscribed") }
                                    } else {
                                        Button(
                                            onClick = {
                                                isSubscribed = true
                                                d.channelId?.let { cid ->
                                                    scope.launch { repository.setSubscribe(cid, true) }
                                                }
                                            },
                                            shape = RoundedCornerShape(18.dp),
                                        ) { Text("Subscribe") }
                                    }
                                }
                            }

                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    item {
                                        ActionPill(
                                            icon = Icons.Rounded.ThumbUp,
                                            label = d.likeCount ?: "Like",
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
                                            icon = Icons.Rounded.Speed,
                                            label = "${nowPlaying.speed}x",
                                            onClick = { showSpeedSheet = true },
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
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp),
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
                                        Row(
                                            modifier = Modifier.padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.Comment,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text(
                                                text = "Comments & replies",
                                                style = MaterialTheme.typography.titleMedium,
                                            )
                                            Spacer(Modifier.weight(1f))
                                            Text(
                                                text = "Open",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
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

    if (showCommentsSheet) {
        val cKey = detail?.commentsKey
        ModalBottomSheet(
            onDismissRequest = { showCommentsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            CommentsSheetContent(
                commentsKey = cKey,
                repository = repository,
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
                Text("Stream quality", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                detail?.qualities.orEmpty().forEach { opt ->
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
                            color = if (opt.label == nowPlaying.activeQualityLabel) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurface,
                        )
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

@Composable
private fun CommentsSheetContent(
    commentsKey: String?,
    repository: YouTubeRepository,
) {
    val scope = rememberCoroutineScope()
    var comments by remember(commentsKey) { mutableStateOf<List<CommentData>>(emptyList()) }
    var nextKey by remember(commentsKey) { mutableStateOf<String?>(null) }
    var isLoading by remember(commentsKey) { mutableStateOf(true) }
    var repliesMap by remember { mutableStateOf<Map<String, List<CommentData>>>(emptyMap()) }

    LaunchedEffect(commentsKey) {
        if (commentsKey.isNullOrBlank()) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val page = repository.getComments(commentsKey)
        comments = page.comments
        nextKey = page.nextKey
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(520.dp)
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = "Comments",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (isLoading) {
            ExpressiveLoader(modifier = Modifier.fillMaxSize(), message = "Loading comments...")
        } else if (comments.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No comments yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsIndexed(comments, key = { i, c -> "${c.id}-$i" }) { _, c ->
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.Top) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                            ) {
                                AsyncImage(
                                    model = c.authorPhoto,
                                    contentDescription = c.authorName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = listOfNotNull(c.authorName, c.publishedDate).joinToString(" • "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = c.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (!c.nestedCommentsKey.isNullOrBlank()) {
                                    TextButton(
                                        onClick = {
                                            val rKey = c.nestedCommentsKey ?: return@TextButton
                                            scope.launch {
                                                val rep = repository.getComments(rKey)
                                                repliesMap = repliesMap + (c.id to rep.comments)
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = c.replyCount?.let { "$it replies" } ?: "View replies",
                                            style = MaterialTheme.typography.labelMedium,
                                        )
                                    }
                                }
                                repliesMap[c.id]?.forEach { r ->
                                    Surface(
                                        shape = RoundedCornerShape(14.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp),
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = listOfNotNull(r.authorName, r.publishedDate).joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = r.message,
                                                style = MaterialTheme.typography.bodySmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (nextKey != null) {
                    item {
                        TextButton(
                            onClick = {
                                val k = nextKey ?: return@TextButton
                                scope.launch {
                                    val more = repository.getComments(k)
                                    comments = comments + more.comments
                                    nextKey = more.nextKey
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Load more comments")
                        }
                    }
                }
            }
        }
    }
}
