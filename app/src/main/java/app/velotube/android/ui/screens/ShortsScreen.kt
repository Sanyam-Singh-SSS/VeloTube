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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.AppStateCache
import app.velotube.android.data.ChannelAvatarCache
import app.velotube.android.data.PlaybackEngine
import app.velotube.android.data.StreamQualityOption
import app.velotube.android.data.VideoCard
import app.velotube.android.data.VideoCodec
import app.velotube.android.data.VideoDetail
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
 * v1.0.8 fixes:
 *  - Real DASH MPD + DefaultTrackSelector on Shorts (plays in 720p H.264 by default, NOT 360p!).
 *  - Quality selector button in right rail directly above Share.
 *  - Safe ON_STOP teardown + ON_START re-prepare so reopening app never shows a black screen.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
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

    val prefHeight = repository.currentPreferredHeight()
    val prefCodec = repository.currentPreferredCodec()

    val shortsTrackSelector = remember {
        val maxDim = when {
            prefHeight <= 0 -> Int.MAX_VALUE
            prefHeight <= 360 -> 640
            prefHeight <= 480 -> 854
            prefHeight <= 720 -> 1280
            prefHeight <= 1080 -> 1920
            else -> 2560
        }
        DefaultTrackSelector(context.applicationContext).apply {
            val builder = buildUponParameters()
                .setMaxVideoSize(maxDim, maxDim)
                .setForceHighestSupportedBitrate(false)
            when (prefCodec) {
                VideoCodec.H264 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264)
                VideoCodec.VP9 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_VP9)
                VideoCodec.AV1 -> builder.setPreferredVideoMimeTypes(MimeTypes.VIDEO_AV1)
                VideoCodec.AUTO -> builder.setPreferredVideoMimeTypes()
            }
            setParameters(builder.build())
        }
    }

    val shortsPlayer = remember {
        val lc = DefaultLoadControl.Builder()
            .setBufferDurationsMs(4_000, 14_000, 500, 1_000)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setTrackSelector(shortsTrackSelector)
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

    var showQualitySheet by remember { mutableStateOf(false) }
    var shortQualities by remember { mutableStateOf<List<StreamQualityOption>>(emptyList()) }
    var activeShortQuality by remember { mutableStateOf("${if (prefHeight > 0) prefHeight else 720}p") }
    var manualShortQuality by remember { mutableStateOf<String?>(null) }

    // Per-short metadata: like count, commentsKey, liked state
    val likeCounts = remember { mutableStateMapOf<String, String>() }
    val commentKeys = remember { mutableStateMapOf<String, String>() }
    val likedIds = remember { mutableStateMapOf<String, Boolean>() }

    fun syncShortTracks(tracks: Tracks) {
        val activeFmt = shortsPlayer.videoFormat
        fun fmtLabel(fmt: androidx.media3.common.Format): String {
            val h = fmt.height
            val m = fmt.sampleMimeType.orEmpty().lowercase()
            val c = fmt.codecs.orEmpty().lowercase()
            val codecTag = when {
                m.contains("avc") || c.startsWith("avc") -> "H.264"
                m.contains("vp9") || c.startsWith("vp09") || c.startsWith("vp9") -> "VP9"
                m.contains("av01") || c.startsWith("av01") -> "AV1"
                else -> ""
            }
            return if (codecTag.isNotEmpty()) "${h}p · $codecTag" else "${h}p"
        }

        val activeLabel = manualShortQuality
            ?: activeFmt?.takeIf { it.height > 0 }?.let { fmtLabel(it) }

        val opts = mutableListOf<StreamQualityOption>()
        tracks.groups.forEachIndexed { gIdx, group ->
            if (group.type != C.TRACK_TYPE_VIDEO) return@forEachIndexed
            for (tIdx in 0 until group.length) {
                if (!group.isTrackSupported(tIdx)) continue
                val fmt = group.getTrackFormat(tIdx)
                if (fmt.height <= 0) continue
                val label = fmtLabel(fmt)
                opts.add(
                    StreamQualityOption(
                        label = label,
                        height = fmt.height,
                        mimeType = fmt.sampleMimeType.orEmpty(),
                        isDash = true,
                        groupIndex = gIdx,
                        trackIndex = tIdx,
                        isSelected = (activeLabel != null && label == activeLabel),
                    )
                )
            }
        }
        if (opts.isNotEmpty()) {
            shortQualities = opts
                .sortedWith(compareByDescending<StreamQualityOption> { it.isSelected }.thenByDescending { it.height })
                .distinctBy { it.label }
                .sortedByDescending { it.height }
        }
        if (activeLabel != null) {
            activeShortQuality = activeLabel
        }
    }

    fun prepareShortFromDetail(item: VideoCard, d: VideoDetail, resumePos: Long) {
        val source = PlaybackEngine.buildMediaSource(
            mediaId = item.id,
            title = item.title,
            artist = item.channelName,
            videoUrl = d.defaultStreamUrl,
            audioUrl = d.defaultAudioUrl,
            mpdXml = d.mpdXml,
            hlsUrl = d.hlsUrl,
            dashUrl = d.dashUrl,
            artworkUrl = item.thumbnailUrl,
        ) ?: return
        shortsPlayer.setMediaSource(source, resumePos)
        shortsPlayer.prepare()
        shortsPlayer.playWhenReady = true
    }

    // Stop Shorts cleanly on ON_STOP & re-prepare cleanly on ON_START (zero black screen on reopen!)
    DisposableEffect(lifecycleOwner, shortsPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                cache.lastShortPositionMs = shortsPlayer.currentPosition.coerceAtLeast(0L)
                isVideoReady = false
                PlaybackEngine.safeStopAndClear(shortsPlayer)
            } else if (event == Lifecycle.Event.ON_START) {
                val id = boundMediaId
                val item = shorts.getOrNull(boundPage)
                val cachedDetail = id?.let { cache.shortStreamDetails[it] }
                if (id != null && item != null && cachedDetail != null && shortsPlayer.mediaItemCount == 0) {
                    prepareShortFromDetail(item, cachedDetail, cache.lastShortPositionMs)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                isVideoReady = true
                syncShortTracks(shortsPlayer.currentTracks)
            }

            override fun onTracksChanged(tracks: Tracks) {
                syncShortTracks(tracks)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                syncShortTracks(shortsPlayer.currentTracks)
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

    // Pre-resolve DASH stream details for the next 3 Shorts (no extra hardware decoder instances!)
    fun preloadUpcomingDetails(currentIndex: Int) {
        for (offset in 1..3) {
            val next = shorts.getOrNull(currentIndex + offset) ?: continue
            if (!cache.shortStreamDetails.containsKey(next.id)) {
                scope.launch {
                    val resolved = repository.loadVideoStreamFast(next.id)
                    if (resolved != null) {
                        cache.shortStreamDetails[next.id] = resolved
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
        manualShortQuality = null
        shortsPlayer.playbackParameters = PlaybackParameters(1f)

        val detail = cache.shortStreamDetails[current.id]
            ?: repository.loadVideoStreamFast(current.id)?.also {
                cache.shortStreamDetails[current.id] = it
            }
        if (detail != null && boundMediaId == current.id) {
            prepareShortFromDetail(current, detail, resumePos)
        }

        // Fetch like count + commentsKey asynchronously
        if (!likeCounts.containsKey(current.id) || !commentKeys.containsKey(current.id)) {
            scope.launch {
                val (likes, cKey) = repository.getShortMetadata(current.id)
                if (!likes.isNullOrBlank()) likeCounts[current.id] = likes
                if (!cKey.isNullOrBlank()) commentKeys[current.id] = cKey
            }
        }

        preloadUpcomingDetails(page)
        loadMoreIfNeeded(page)
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // 1. SINGLE PERSISTENT PlayerView outside VerticalPager (never detached/recreated on swipe!)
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
                                    if (shortsPlayer.playbackState == Player.STATE_IDLE || shortsPlayer.mediaItemCount == 0) {
                                        cache.shortStreamDetails[item.id]?.let { d ->
                                            prepareShortFromDetail(item, d, cache.lastShortPositionMs)
                                        }
                                    } else {
                                        shortsPlayer.playWhenReady = !shortsPlayer.playWhenReady
                                    }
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

                    // Right rail: Like -> Comments -> Quality -> Share
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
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
                            icon = Icons.Rounded.Tune,
                            label = activeShortQuality.substringBefore(" · "),
                            onClick = { showQualitySheet = true },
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

    if (showQualitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showQualitySheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("Shorts quality", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            manualShortQuality = null
                            val maxDim = when {
                                prefHeight <= 0 -> Int.MAX_VALUE
                                prefHeight <= 360 -> 640
                                prefHeight <= 480 -> 854
                                prefHeight <= 720 -> 1280
                                prefHeight <= 1080 -> 1920
                                else -> 2560
                            }
                            val b = shortsTrackSelector.buildUponParameters()
                                .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                .setMaxVideoSize(maxDim, maxDim)
                            when (prefCodec) {
                                VideoCodec.H264 -> b.setPreferredVideoMimeTypes(MimeTypes.VIDEO_H264)
                                VideoCodec.VP9 -> b.setPreferredVideoMimeTypes(MimeTypes.VIDEO_VP9)
                                VideoCodec.AV1 -> b.setPreferredVideoMimeTypes(MimeTypes.VIDEO_AV1)
                                VideoCodec.AUTO -> b.setPreferredVideoMimeTypes()
                            }
                            shortsTrackSelector.setParameters(b.build())
                            showQualitySheet = false
                        }
                        .padding(vertical = 12.dp, horizontal = 12.dp),
                ) {
                    Text(
                        text = "Auto (${if (prefHeight > 0) "${prefHeight}p" else "Best"} · ${prefCodec.label})",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (manualShortQuality == null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (shortQualities.isEmpty()) {
                    Text(
                        text = "Loading quality options...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                } else {
                    LazyColumn(modifier = Modifier.height(300.dp)) {
                        items(shortQualities) { opt ->
                            val selected = opt.label == activeShortQuality
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        val group = shortsPlayer.currentTracks.groups.getOrNull(opt.groupIndex)
                                        if (group != null && group.type == C.TRACK_TYPE_VIDEO && opt.trackIndex < group.length) {
                                            manualShortQuality = opt.label
                                            activeShortQuality = opt.label
                                            val override = TrackSelectionOverride(group.mediaTrackGroup, listOf(opt.trackIndex))
                                            shortsTrackSelector.setParameters(
                                                shortsTrackSelector.buildUponParameters()
                                                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                                    .setMaxVideoSize(Int.MAX_VALUE, Int.MAX_VALUE)
                                                    .addOverride(override)
                                                    .build()
                                            )
                                        }
                                        showQualitySheet = false
                                    }
                                    .padding(vertical = 12.dp, horizontal = 12.dp),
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
