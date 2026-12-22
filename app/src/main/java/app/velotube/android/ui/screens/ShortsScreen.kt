package app.velotube.android.ui.screens

import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.AppStateCache
import app.velotube.android.data.PlaybackEngine
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.ExpressiveLoader
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Single persistent ExoPlayer + single persistent PlayerView OUTSIDE VerticalPager.
 * Swiping swaps ONLY the MediaItem on the same player & attached Surface—ZERO setOutputSurface()
 * calls, ZERO codec teardown between swipes (OMX.qcom safe on Android 17).
 * Safe teardown order on exit: stop() -> clearMediaItems() -> release().
 */
@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    repository: YouTubeRepository,
    cache: AppStateCache,
    onBack: () -> Unit,
    onOpenFullPlayer: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shorts = cache.shortsList
    var isLoading by remember { mutableStateOf(!cache.shortsLoaded && shorts.isEmpty()) }

    val shortsPlayer = remember {
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 14_000, 600, 1_200)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(lc)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = true
            }
    }

    var isVideoReady by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                isVideoReady = true
            }
        }
        shortsPlayer.addListener(listener)
        onDispose {
            cache.lastShortPositionMs = shortsPlayer.currentPosition.coerceAtLeast(0L)
            shortsPlayer.removeListener(listener)
            // Safe OMX.qcom teardown: stop & clear BEFORE releasing player/surface
            PlaybackEngine.safeStopAndClear(shortsPlayer)
            shortsPlayer.release()
        }
    }

    LaunchedEffect(Unit) {
        if (!cache.shortsLoaded || cache.shortsList.isEmpty()) {
            isLoading = true
            val fetched = repository.loadShorts()
            if (fetched.isNotEmpty()) {
                cache.shortsList = fetched
                cache.shortsLoaded = true
            }
            isLoading = false
        }
    }

    if (isLoading) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            ExpressiveLoader(modifier = Modifier.fillMaxSize(), message = "Loading Shorts...")
            ShortsBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(14.dp),
            )
        }
        return
    }

    if (shorts.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            ShortsBackButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(14.dp),
            )
            Text(
                text = "No Shorts available right now",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val initialPage = cache.lastShortIndex.coerceIn(0, (shorts.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = initialPage, pageCount = { shorts.size })
    var isPaused by remember { mutableStateOf(false) }
    var showShortComments by remember { mutableStateOf(false) }
    var commentsVideoId by remember { mutableStateOf<String?>(null) }

    // Pre-resolve stream URLs for the next 3 Shorts (no extra hardware decoder instances!)
    fun preloadUpcomingUrls(currentIndex: Int) {
        for (offset in 1..3) {
            val next = shorts.getOrNull(currentIndex + offset) ?: continue
            if (!cache.shortStreamUrls.containsKey(next.id)) {
                scope.launch {
                    val resolved = repository.getQuickStreamUrl(next.id)
                    if (resolved != null) {
                        cache.shortStreamUrls[next.id] = resolved
                    }
                }
            }
        }
    }

    // Swap ONLY the MediaItem on the single persistent player & surface when page settles
    LaunchedEffect(pagerState.settledPage, shorts) {
        val page = pagerState.settledPage
        val current = shorts.getOrNull(page) ?: return@LaunchedEffect

        val isResumingSameShort = page == cache.lastShortIndex && cache.lastShortPositionMs > 500L
        val resumePos = if (isResumingSameShort) cache.lastShortPositionMs else 0L
        cache.lastShortIndex = page
        if (!isResumingSameShort) cache.lastShortPositionMs = 0L

        isPaused = false
        isVideoReady = false

        val url = cache.shortStreamUrls[current.id] ?: repository.getQuickStreamUrl(current.id)?.also {
            cache.shortStreamUrls[current.id] = it
        }
        if (url != null) {
            // Reuse same ExoPlayer & attached Surface — NO stop/clearSurface between swipes!
            shortsPlayer.setMediaItem(MediaItem.fromUri(url), resumePos)
            shortsPlayer.prepare()
            shortsPlayer.playWhenReady = true
        }

        preloadUpcomingUrls(page)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // 1. SINGLE PERSISTENT PlayerView outside VerticalPager (never detached/recreated on swipe!)
        // Moves 1:1 continuously with the active Short's UI using graphicsLayer translationY!
        val activePage = pagerState.settledPage
        val continuousOffset = (activePage - pagerState.currentPage) - pagerState.currentPageOffsetFraction

        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    player = shortsPlayer
                }
            },
            update = { view ->
                if (view.player !== shortsPlayer) {
                    view.player = shortsPlayer
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationY = continuousOffset * size.height
                    alpha = if (isVideoReady) 1f else 0f
                },
        )

        // 2. VerticalPager renders ONLY lightweight thumbnails & overlays (zero PlayerViews inside!)
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = shorts[page]
            val isCurrent = page == pagerState.settledPage

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        if (isCurrent) {
                            isPaused = !isPaused
                            shortsPlayer.playWhenReady = !isPaused
                        }
                    },
            ) {
                // Show thumbnail until first frame of this Short renders on the shared Surface
                if (!isCurrent || !isVideoReady) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (isCurrent && isPaused) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Color(0x88000000)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = "Paused",
                            tint = Color.White,
                            modifier = Modifier.size(44.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color(0xCC000000))
                            )
                        ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomStart)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 12.dp, bottom = 18.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                item.channelId?.let { onChannelClick(it, item.channelName) }
                            },
                        ) {
                            var shortAvatar by remember(item.channelId, item.channelName) {
                                mutableStateOf(
                                    item.channelAvatarUrl
                                        ?: app.velotube.android.data.ChannelAvatarCache.get(item.channelId, item.channelName)
                                )
                            }
                            LaunchedEffect(item.channelId, item.channelName, shortAvatar) {
                                if (shortAvatar.isNullOrBlank() && (!item.channelId.isNullOrBlank() || item.channelName.isNotBlank())) {
                                    val fetched = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        app.velotube.android.data.ChannelAvatarCache.fetchAvatar(item.channelId, item.channelName)
                                    }
                                    if (!fetched.isNullOrBlank()) shortAvatar = fetched
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!shortAvatar.isNullOrBlank()) {
                                    AsyncImage(
                                        model = shortAvatar,
                                        contentDescription = item.channelName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = item.channelName.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.channelName.ifBlank { "Creator" },
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ShortActionPill(
                            icon = if (isPaused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            label = if (isPaused) "Play" else "Pause",
                            onClick = {
                                isPaused = !isPaused
                                shortsPlayer.playWhenReady = !isPaused
                            },
                        )
                        ShortActionPill(
                            icon = Icons.Rounded.ThumbUp,
                            label = "Like",
                            onClick = {
                                scope.launch {
                                    repository.setLike(item.id, like = true, currentlyLiked = false)
                                }
                            },
                        )
                        ShortActionPill(
                            icon = Icons.AutoMirrored.Rounded.Comment,
                            label = "Comments",
                            onClick = {
                                commentsVideoId = item.id
                                showShortComments = true
                            },
                        )
                    }
                }
            }
        }

        // Small expressive Back button on top-left
        ShortsBackButton(
            onClick = {
                cache.lastShortPositionMs = shortsPlayer.currentPosition.coerceAtLeast(0L)
                onBack()
            },
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(14.dp),
        )

        // In-place animated Comments overlay (~half screen) while the Short keeps playing!
        androidx.compose.animation.AnimatedVisibility(
            visible = showShortComments,
            enter = androidx.compose.animation.slideInVertically(
                initialOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = 0.80f,
                    stiffness = 380f,
                ),
            ) + androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.slideOutVertically(
                targetOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(stiffness = 420f),
            ) + androidx.compose.animation.fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ShortCommentsDrawer(
                videoId = commentsVideoId,
                repository = repository,
                cache = cache,
                onDismiss = { showShortComments = false },
            )
        }
    }
}

@Composable
private fun ShortCommentsDrawer(
    videoId: String?,
    repository: YouTubeRepository,
    cache: AppStateCache,
    onDismiss: () -> Unit,
) {
    var commentsKey by remember(videoId) { mutableStateOf<String?>(null) }
    var keyLoading by remember(videoId) { mutableStateOf(true) }

    LaunchedEffect(videoId) {
        if (videoId.isNullOrBlank()) {
            keyLoading = false
            return@LaunchedEffect
        }
        keyLoading = true
        val cached = cache.videoDetails[videoId]
        if (cached != null) {
            commentsKey = cached.commentsKey
        } else {
            val detail = runCatching { repository.loadVideoDetail(videoId) }.getOrNull()
            if (detail != null) {
                cache.videoDetails[videoId] = detail
                commentsKey = detail.commentsKey
            }
        }
        keyLoading = false
    }

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 6.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(420.dp)
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
                Text(
                    text = "Close",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            if (keyLoading) {
                ExpressiveLoader(modifier = Modifier.fillMaxSize(), message = "Loading comments...")
            } else {
                app.velotube.android.ui.components.CommentsSheetContent(
                    commentsKey = commentsKey,
                    repository = repository,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun ShortsBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0x88141418),
        modifier = modifier
            .size(40.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun ShortActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color(0x66181820),
            modifier = Modifier
                .size(48.dp)
                .clickable(onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.White)
    }
}
