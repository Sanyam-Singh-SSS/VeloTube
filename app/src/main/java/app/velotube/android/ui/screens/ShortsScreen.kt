package app.velotube.android.ui.screens

import android.content.Intent
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.AppStateCache
import app.velotube.android.data.ChannelAvatarCache
import app.velotube.android.data.PlaybackEngine
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.CommentsSheetContent
import app.velotube.android.ui.components.ExpressiveLoader
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Single persistent ExoPlayer + single persistent PlayerView OUTSIDE VerticalPager (OMX.qcom safe).
 *
 * v1.0.7 fixes:
 *  - ZERO flash of previous Short (PlayerView is hidden immediately until first frame of NEW mediaId).
 *  - Infinite Shorts pagination (never stops scrolling, retries automatically).
 *  - Stops Shorts cleanly when app moves to background (ON_STOP).
 *  - Hold anywhere for 2x playback with subtle top "2x" badge.
 *  - Right rail: Like (with live count) -> Comments (with count) -> Share (no Play/Pause button).
 *  - Minimal straight-line scrubbable progress bar flush at the bottom.
 *  - Comments drawer attached flush to the bottom edge (no gap/strip underneath).
 *  - oEmbed fallback for channel logos in Shorts.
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
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val shorts = cache.shortsList
    var isLoading by remember { mutableStateOf(!cache.shortsLoaded && shorts.isEmpty()) }
    var isLoadingMore by remember { mutableStateOf(false) }

    val shortsPlayer = remember {
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 14_000, 500, 1_000)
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
    var boundMediaId by remember { mutableStateOf<String?>(null) }
    var boundPage by remember { mutableIntStateOf(-1) }
    var isSpeed2x by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var currentDurMs by remember { mutableLongStateOf(1L) }

    // Per-short metadata: like count, commentsKey, liked state
    val likeCounts = remember { mutableStateMapOf<String, String>() }
    val commentKeys = remember { mutableStateMapOf<String, String>() }
    val likedIds = remember { mutableStateMapOf<String, Boolean>() }

    // Pause/stop Shorts cleanly when app goes to background (no black frozen frame on resume!)
    DisposableEffect(lifecycleOwner, shortsPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                cache.lastShortPositionMs = shortsPlayer.currentPosition.coerceAtLeast(0L)
                shortsPlayer.playWhenReady = false
                shortsPlayer.pause()
            } else if (event == Lifecycle.Event.ON_START) {
                if (boundMediaId != null) {
                    shortsPlayer.playWhenReady = true
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                // Only reveal surface when the frame actually belongs to the currently bound Short!
                if (shortsPlayer.currentMediaItem?.mediaId == boundMediaId && boundMediaId != null) {
                    isVideoReady = true
                }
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

    // Track playback position smoothly for the minimal bottom progress bar
    LaunchedEffect(shortsPlayer) {
        while (true) {
            currentPosMs = shortsPlayer.currentPosition.coerceAtLeast(0L)
            currentDurMs = shortsPlayer.duration.coerceAtLeast(1L)
            delay(180L)
        }
    }

    LaunchedEffect(Unit) {
        if (!cache.shortsLoaded || cache.shortsList.isEmpty()) {
            isLoading = true
            val (fetched, group) = repository.loadShortsGroup()
            if (fetched.isNotEmpty()) {
                cache.shortsList = fetched
                cache.lastShortsGroup = group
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
    var showShortComments by remember { mutableStateOf(false) }
    var commentsVideoId by remember { mutableStateOf<String?>(null) }

    // Pre-resolve stream URLs for the next 4 Shorts (no extra hardware decoder instances!)
    fun preloadUpcomingUrls(currentIndex: Int) {
        for (offset in 1..4) {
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

    // Infinite Shorts pagination: NEVER let the Shorts feed stop!
    fun loadMoreIfNeeded(page: Int) {
        if (isLoadingMore) return
        if (page >= shorts.size - 4) {
            isLoadingMore = true
            scope.launch {
                try {
                    val (more, nextGroup) = repository.loadMoreShorts(cache.lastShortsGroup)
                    if (more.isNotEmpty()) {
                        val existingIds = cache.shortsList.mapTo(HashSet()) { it.id }
                        val unique = more.filter { existingIds.add(it.id) }
                        if (unique.isNotEmpty()) {
                            cache.shortsList = cache.shortsList + unique
                        } else {
                            // Append even if recycled so endless scrolling never hits a wall
                            cache.shortsList = cache.shortsList + more
                        }
                        if (nextGroup != null) cache.lastShortsGroup = nextGroup
                    }
                } finally {
                    isLoadingMore = false
                }
            }
        }
    }

    // Immediately hide previous Short's frame when user settles on a DIFFERENT page (ZERO flash!)
    LaunchedEffect(pagerState.settledPage) {
        val page = pagerState.settledPage
        val current = shorts.getOrNull(page) ?: return@LaunchedEffect
        if (boundMediaId != current.id) {
            isVideoReady = false
        }

        val isResumingSameShort = page == cache.lastShortIndex && cache.lastShortPositionMs > 500L
        val resumePos = if (isResumingSameShort) cache.lastShortPositionMs else 0L
        cache.lastShortIndex = page
        if (!isResumingSameShort) cache.lastShortPositionMs = 0L

        boundMediaId = current.id
        boundPage = page
        isSpeed2x = false
        shortsPlayer.playbackParameters = PlaybackParameters(1f)

        val url = cache.shortStreamUrls[current.id] ?: repository.getQuickStreamUrl(current.id)?.also {
            cache.shortStreamUrls[current.id] = it
        }
        if (url != null && boundMediaId == current.id) {
            val item = MediaItem.Builder()
                .setMediaId(current.id)
                .setUri(url)
                .build()
            shortsPlayer.setMediaItem(item, resumePos)
            shortsPlayer.prepare()
            shortsPlayer.playWhenReady = true
        }

        // Fetch like count + commentsKey asynchronously
        if (!likeCounts.containsKey(current.id) || !commentKeys.containsKey(current.id)) {
            scope.launch {
                val (likes, cKey) = repository.getShortMetadata(current.id)
                if (!likes.isNullOrBlank()) likeCounts[current.id] = likes
                if (!cKey.isNullOrBlank()) commentKeys[current.id] = cKey
            }
        }

        preloadUpcomingUrls(page)
        loadMoreIfNeeded(page)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // 1. SINGLE PERSISTENT PlayerView outside VerticalPager (never detached/recreated on swipe!)
        // Moves 1:1 continuously with the bound Short's UI via graphicsLayer translationY.
        val continuousOffset = if (boundPage >= 0) {
            (boundPage - pagerState.currentPage) - pagerState.currentPageOffsetFraction
        } else 0f
        val showSurface = isVideoReady && boundPage == pagerState.settledPage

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
                    alpha = if (showSurface) 1f else 0f
                },
        )

        // 2. VerticalPager renders ONLY lightweight thumbnails & overlays (zero PlayerViews inside!)
        VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.fillMaxSize(),
        ) { page ->
            val item = shorts[page]
            val isCurrent = page == pagerState.settledPage && page == boundPage
            val liked = likedIds[item.id] == true
            val likeLabel = likeCounts[item.id] ?: if (liked) "1" else "Like"

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(item.id, isCurrent) {
                        detectTapGestures(
                            onTap = {
                                if (isCurrent) {
                                    shortsPlayer.playWhenReady = !shortsPlayer.playWhenReady
                                }
                            },
                            onLongPress = {
                                if (isCurrent) {
                                    isSpeed2x = true
                                    shortsPlayer.playbackParameters = PlaybackParameters(2f)
                                }
                            },
                            onPress = {
                                tryAwaitRelease()
                                if (isSpeed2x) {
                                    isSpeed2x = false
                                    shortsPlayer.playbackParameters = PlaybackParameters(1f)
                                }
                            },
                        )
                    },
            ) {
                // Show thumbnail until first frame of THIS exact Short renders on the shared Surface
                if (!isCurrent || !showSurface) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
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
                        .padding(start = 16.dp, end = 12.dp, bottom = 22.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable {
                                item.channelId?.let { onChannelClick(it, item.channelName) }
                            },
                        ) {
                            val avatarState = remember(item.id, item.channelId, item.channelName) {
                                mutableStateOf(
                                    item.channelAvatarUrl
                                        ?: ChannelAvatarCache.get(item.channelId, item.channelName)
                                )
                            }
                            LaunchedEffect(item.id, item.channelId, item.channelName, avatarState.value) {
                                if (avatarState.value.isNullOrBlank()) {
                                    val fetched = withContext(Dispatchers.IO) {
                                        ChannelAvatarCache.fetchAvatar(
                                            channelId = item.channelId,
                                            channelName = item.channelName,
                                            videoId = item.id,
                                        )
                                    }
                                    if (!fetched.isNullOrBlank()) avatarState.value = fetched
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!avatarState.value.isNullOrBlank()) {
                                    AsyncImage(
                                        model = avatarState.value,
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

                    // Right rail: Like (with count) -> Comments -> Share (NO Play/Pause button!)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ShortActionPill(
                            icon = Icons.Rounded.ThumbUp,
                            label = likeLabel,
                            highlighted = liked,
                            onClick = {
                                val nextLiked = !liked
                                likedIds[item.id] = nextLiked
                                val base = likeCounts[item.id]
                                val numeric = base?.replace(",", "")?.trim()?.toLongOrNull()
                                if (numeric != null) {
                                    likeCounts[item.id] = (numeric + if (nextLiked) 1 else -1).coerceAtLeast(0L).toString()
                                } else if (base == null) {
                                    likeCounts[item.id] = if (nextLiked) "1" else "Like"
                                }
                                scope.launch {
                                    repository.setLike(item.id, like = nextLiked, currentlyLiked = liked)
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
                        ShortActionPill(
                            icon = Icons.Rounded.Share,
                            label = "Share",
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "https://youtube.com/shorts/${item.id}")
                                }
                                context.startActivity(Intent.createChooser(share, "Share Short"))
                            },
                        )
                    }
                }
            }
        }

        // Minimal straight-line scrubbable progress bar flush at the bottom of Shorts
        val progressFraction = (currentPosMs.toFloat() / currentDurMs.toFloat()).coerceIn(0f, 1f)
        var scrubbingFraction by remember { mutableFloatStateOf(-1f) }
        val displayedFraction = if (scrubbingFraction >= 0f) scrubbingFraction else progressFraction

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .height(14.dp)
                .pointerInput(currentDurMs) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            if (scrubbingFraction >= 0f) {
                                shortsPlayer.seekTo((scrubbingFraction * currentDurMs).toLong())
                            }
                            scrubbingFraction = -1f
                        },
                        onDragCancel = { scrubbingFraction = -1f },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            scrubbingFraction = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                        },
                    )
                },
            contentAlignment = Alignment.BottomStart,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (scrubbingFraction >= 0f) 4.dp else 2.5.dp)
                    .background(Color(0x55FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayedFraction)
                        .height(if (scrubbingFraction >= 0f) 4.dp else 2.5.dp)
                        .background(Color.White),
                )
            }
        }

        // Subtle "2x" badge on top when holding for 2x playback
        androidx.compose.animation.AnimatedVisibility(
            visible = isSpeed2x,
            enter = androidx.compose.animation.fadeIn(),
            exit = androidx.compose.animation.fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 18.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xBB000000),
            ) {
                Text(
                    text = "2x ▶▶",
                    color = Color.White,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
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

        // In-place animated Comments overlay (~half screen) ATTACHED FLUSH to bottom edge!
        androidx.compose.animation.AnimatedVisibility(
            visible = showShortComments,
            enter = androidx.compose.animation.slideInVertically(
                initialOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.84f, stiffness = 380f),
            ),
            exit = androidx.compose.animation.slideOutVertically(
                targetOffsetY = { it },
                animationSpec = androidx.compose.animation.core.spring(stiffness = 420f),
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(430.dp),
            ) {
                Column(modifier = Modifier.fillMaxSize().navigationBarsPadding()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 6.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Comments",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { showShortComments = false }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close comments")
                        }
                    }
                    CommentsSheetContent(
                        commentsKey = commentsVideoId?.let { commentKeys[it] },
                        repository = repository,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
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
        shape = CircleShape,
        color = Color(0x88000000),
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back",
                tint = Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ShortActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            shape = CircleShape,
            color = if (highlighted) MaterialTheme.colorScheme.primary else Color(0x77000000),
            modifier = Modifier
                .size(46.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (highlighted) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
        )
    }
}
