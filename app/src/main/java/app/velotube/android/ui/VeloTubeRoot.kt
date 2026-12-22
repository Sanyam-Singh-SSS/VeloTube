package app.velotube.android.ui

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.AccountInfo
import app.velotube.android.data.AppStateCache
import app.velotube.android.data.PlaybackStateHolder
import app.velotube.android.data.PreferencesStore
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.DeviceCodeSignInDialog
import app.velotube.android.ui.components.ExpressiveFloatingNavBar
import app.velotube.android.ui.components.MiniPlayerBar
import app.velotube.android.ui.components.VeloTab
import app.velotube.android.ui.screens.ChannelScreen
import app.velotube.android.ui.screens.HomeScreen
import app.velotube.android.ui.screens.LibraryScreen
import app.velotube.android.ui.screens.SearchScreen
import app.velotube.android.ui.screens.SettingsScreen
import app.velotube.android.ui.screens.ShortsScreen
import app.velotube.android.ui.screens.SubscriptionsScreen
import app.velotube.android.ui.screens.WatchOverlay
import kotlinx.coroutines.delay

sealed interface OverlayRoute {
    data object None : OverlayRoute
    data object Search : OverlayRoute
    data object Settings : OverlayRoute
    data class Channel(val channelId: String, val name: String) : OverlayRoute
}

@OptIn(UnstableApi::class)
@Composable
fun VeloTubeRoot(
    repository: YouTubeRepository,
    preferencesStore: PreferencesStore,
    playback: PlaybackStateHolder,
    isInPipMode: Boolean,
    initialVideoId: String?,
    onEnterPip: () -> Unit,
    onFullscreenChange: (Boolean) -> Unit,
) {
    val settings by preferencesStore.state.collectAsState()
    val nowPlaying by playback.state.collectAsState()

    val cache = remember { AppStateCache() }

    var selectedTab by remember { mutableStateOf(VeloTab.HOME) }
    var overlay by remember { mutableStateOf<OverlayRoute>(OverlayRoute.None) }

    var watchExpanded by remember { mutableStateOf(false) }
    var centerStageMode by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var watchDragY by remember { mutableFloatStateOf(0f) }
    var activeWatchId by remember { mutableStateOf<String?>(null) }
    var activeWatchCard by remember { mutableStateOf<VideoCard?>(null) }

    var showSignInDialog by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var accounts by remember { mutableStateOf<List<AccountInfo>>(emptyList()) }
    var isSignedIn by remember { mutableStateOf(false) }

    fun refreshAccounts() {
        val signed = repository.isSignedIn()
        val accs = repository.getAccounts()
        isSignedIn = signed
        accounts = accs
    }

    // Fix: GlobalPreferences loads saved Google account asynchronously on cold start!
    // Listen for account changes AND re-check shortly after startup so Subs & Library stay signed in.
    LaunchedEffect(Unit) {
        refreshAccounts()
        repository.addOnAccountChangeListener {
            refreshAccounts()
        }
        if (!initialVideoId.isNullOrBlank()) {
            activeWatchId = initialVideoId
            activeWatchCard = null
            centerStageMode = false
            watchExpanded = true
        }
        listOf(250L, 800L, 1800L).forEach { wait ->
            delay(wait)
            val before = isSignedIn
            refreshAccounts()
            if (!before && isSignedIn) {
                cache.subsLoaded = false
                cache.libraryLoaded = false
                refreshKey++
            }
        }
    }

    // Also refresh account state whenever switching to Subs or Library
    LaunchedEffect(selectedTab) {
        if (selectedTab == VeloTab.SUBS || selectedTab == VeloTab.LIBRARY) {
            refreshAccounts()
        }
    }

    // Sync Activity orientation & immersive bars with isFullscreen
    LaunchedEffect(isFullscreen) {
        onFullscreenChange(isFullscreen)
    }

    // Apply preferred quality (default 720p) & codec (default H.264) live to ExoPlayer's DefaultTrackSelector
    LaunchedEffect(settings.preferredQualityHeight, settings.preferredCodec) {
        app.velotube.android.data.PlaybackEngine.applyPreferredTrackParams(
            settings.preferredQualityHeight,
            settings.preferredCodec,
        )
    }

    LaunchedEffect(playback.player, settings.sponsorBlockEnabled) {
        while (true) {
            playback.tick(settings.sponsorBlockEnabled)
            delay(400L)
        }
    }

    val rootLifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(rootLifecycle, playback) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START) {
                playback.recoverIfNeeded(autoPlay = false)
            }
        }
        rootLifecycle.lifecycle.addObserver(obs)
        onDispose { rootLifecycle.lifecycle.removeObserver(obs) }
    }

    BackHandler(enabled = watchExpanded || overlay != OverlayRoute.None || selectedTab != VeloTab.HOME) {
        when {
            watchExpanded && isFullscreen -> isFullscreen = false
            watchExpanded && centerStageMode -> centerStageMode = false
            watchExpanded -> watchExpanded = false
            overlay != OverlayRoute.None -> overlay = OverlayRoute.None
            else -> selectedTab = VeloTab.HOME
        }
    }

    // Route Shorts (from Search, Home, Subs, Channel) straight into the Shorts player
    val openVideo: (VideoCard) -> Unit = { card ->
        when {
            card.isChannel -> {
                isFullscreen = false
                watchExpanded = false
                overlay = OverlayRoute.Channel(card.channelId ?: card.id, card.title)
            }

            card.isShorts -> {
                isFullscreen = false
                if (nowPlaying.videoId != null) playback.stop()
                watchExpanded = false
                val existingIdx = cache.shortsList.indexOfFirst { it.id == card.id }
                if (existingIdx >= 0) {
                    cache.lastShortIndex = existingIdx
                } else {
                    cache.shortsList = listOf(card) + cache.shortsList
                    cache.lastShortIndex = 0
                }
                cache.lastShortPositionMs = 0L
                overlay = OverlayRoute.None
                selectedTab = VeloTab.SHORTS
            }

            else -> {
                activeWatchId = card.id
                activeWatchCard = card
                centerStageMode = false
                isFullscreen = false
                watchDragY = 0f
                watchExpanded = true
            }
        }
    }

    val openChannel: (String, String) -> Unit = { cid, name ->
        isFullscreen = false
        watchExpanded = false
        overlay = OverlayRoute.Channel(cid, name)
    }

    val activeTabs = remember(settings.showShortsTab) {
        if (settings.showShortsTab) VeloTab.entries
        else VeloTab.entries.filterNot { it == VeloTab.SHORTS }
    }

    val selectedAccount = accounts.firstOrNull { it.isSelected } ?: accounts.firstOrNull()
    val bottomChromeHeight = if (nowPlaying.videoId != null) 152.dp else 86.dp

    // SEAMLESS CONTINUOUS MINIMIZE ANIMATION (single unified progress — ZERO 75% stall or pop!)
    val showWatch = watchExpanded && activeWatchId != null
    val rawDragFraction = if (showWatch && !isInPipMode && !isFullscreen) {
        (watchDragY / 950f).coerceIn(0f, 0.96f)
    } else 0f
    val targetExpand = if (isInPipMode) 1f else if (showWatch) (1f - rawDragFraction) else 0f
    val expandProgress by animateFloatAsState(
        targetValue = targetExpand,
        animationSpec = if (rawDragFraction > 0.01f) {
            spring(dampingRatio = 0.94f, stiffness = 1000f)
        } else {
            spring(dampingRatio = 0.88f, stiffness = 320f)
        },
        label = "watch_expand_progress",
    )
    // Clear leftover drag offset only once fully minimized
    LaunchedEffect(showWatch, expandProgress) {
        if (!showWatch && expandProgress < 0.04f && watchDragY != 0f) {
            watchDragY = 0f
        }
    }
    val watchScale = if (isInPipMode || isFullscreen) {
        1f
    } else {
        (0.90f + 0.10f * expandProgress).coerceIn(0.90f, 1f)
    }
    val watchCorner by animateDpAsState(
        targetValue = if (isInPipMode || isFullscreen) 0.dp
        else ((1f - expandProgress) * 32f).coerceIn(0f, 28f).dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "watch_corner",
    )
    val isSurfaceVisible = isInPipMode || expandProgress > 0.01f

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isInPipMode || isFullscreen) Color.Black else MaterialTheme.colorScheme.background),
    ) {
        // 1. Primary Content Layer (hidden visually in PiP or Fullscreen)
        if (!isInPipMode && !isFullscreen) {
            when (val current = overlay) {
                is OverlayRoute.Search -> {
                    SearchScreen(
                        repository = repository,
                        onBack = { overlay = OverlayRoute.None },
                        onVideoClick = openVideo,
                        onChannelClick = openChannel,
                        bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                    )
                }

                is OverlayRoute.Settings -> {
                    SettingsScreen(
                        settings = settings,
                        preferencesStore = preferencesStore,
                        onBack = { overlay = OverlayRoute.None },
                    )
                }

                is OverlayRoute.Channel -> {
                    ChannelScreen(
                        channelId = current.channelId,
                        fallbackName = current.name,
                        repository = repository,
                        onBack = { overlay = OverlayRoute.None },
                        onVideoClick = openVideo,
                        bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                    )
                }

                OverlayRoute.None -> {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) togetherWith
                                fadeOut(spring(stiffness = Spring.StiffnessMedium))
                        },
                        label = "tab_content",
                    ) { tab ->
                        when (tab) {
                            VeloTab.HOME -> HomeScreen(
                                repository = repository,
                                cache = cache,
                                accountAvatarUrl = selectedAccount?.avatarUrl,
                                isSignedIn = isSignedIn,
                                refreshKey = refreshKey,
                                onSearchClick = { overlay = OverlayRoute.Search },
                                onAccountClick = { selectedTab = VeloTab.LIBRARY },
                                onVideoClick = openVideo,
                                onChannelClick = openChannel,
                                bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                            )

                            VeloTab.SHORTS -> ShortsScreen(
                                repository = repository,
                                cache = cache,
                                onBack = { selectedTab = VeloTab.HOME },
                                onOpenFullPlayer = { card ->
                                    activeWatchId = card.id
                                    activeWatchCard = card
                                    centerStageMode = false
                                    watchDragY = 0f
                                    watchExpanded = true
                                },
                                onChannelClick = openChannel,
                                bottomPadding = PaddingValues(bottom = 0.dp),
                            )

                            VeloTab.SUBS -> SubscriptionsScreen(
                                repository = repository,
                                cache = cache,
                                isSignedIn = isSignedIn,
                                refreshKey = refreshKey,
                                onSignInClick = { showSignInDialog = true },
                                onVideoClick = openVideo,
                                onChannelClick = openChannel,
                                bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                            )

                            VeloTab.LIBRARY -> LibraryScreen(
                                repository = repository,
                                cache = cache,
                                accounts = accounts,
                                isSignedIn = isSignedIn,
                                refreshKey = refreshKey,
                                onSignInClick = { showSignInDialog = true },
                                onSignOutClick = {
                                    repository.signOut()
                                    cache.clearAccountData()
                                    refreshAccounts()
                                    refreshKey++
                                },
                                onSelectAccount = { acc ->
                                    acc.rawAccount?.let {
                                        repository.selectAccount(it)
                                        cache.clearAccountData()
                                        refreshAccounts()
                                        refreshKey++
                                    }
                                },
                                onSettingsClick = { overlay = OverlayRoute.Settings },
                                onVideoClick = openVideo,
                                bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                            )
                        }
                    }
                }
            }

            // Persistent MiniPlayer + Floating Expressive Nav Bar
            val isOnShorts = overlay == OverlayRoute.None && selectedTab == VeloTab.SHORTS
            val showChrome = !watchExpanded && overlay !is OverlayRoute.Settings && !isOnShorts

            AnimatedVisibility(
                visible = showChrome,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = 400f),
                ) + fadeIn(spring(stiffness = Spring.StiffnessMedium)),
                exit = slideOutVertically(
                    targetOffsetY = { it },
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                ) + fadeOut(spring(stiffness = Spring.StiffnessHigh)),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                Column {
                    AnimatedVisibility(
                        visible = nowPlaying.videoId != null,
                        enter = slideInVertically(
                            initialOffsetY = { it / 2 },
                            animationSpec = spring(dampingRatio = 0.68f, stiffness = 420f),
                        ) + fadeIn(),
                        exit = slideOutVertically(
                            targetOffsetY = { it / 2 },
                            animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        ) + fadeOut(),
                    ) {
                        MiniPlayerBar(
                            nowPlaying = nowPlaying,
                            onOpen = {
                                nowPlaying.videoId?.let {
                                    activeWatchId = it
                                    watchDragY = 0f
                                    watchExpanded = true
                                }
                            },
                            onTogglePlay = { playback.togglePlayPause() },
                            onClose = {
                                isFullscreen = false
                                watchExpanded = false
                                playback.stop()
                            },
                        )
                    }
                    ExpressiveFloatingNavBar(
                        tabs = activeTabs,
                        selectedTab = selectedTab,
                        onSelect = { tab ->
                            overlay = OverlayRoute.None
                            selectedTab = tab
                        },
                    )
                }
            }
        }

        // 2. SINGLE PERSISTENT VIDEO SURFACE AT ROOT LEVEL (OMX.qcom SAFE!)
        // Moves, scales, and fades in 1:1 LOCKSTEP with WatchOverlay — zero ghost video stuck at top!
        val surfaceSizeModifier = when {
            isInPipMode || isFullscreen -> Modifier.fillMaxSize().background(Color.Black)
            centerStageMode -> Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()
            else -> Modifier.fillMaxWidth().statusBarsPadding().aspectRatio(16f / 9f).background(Color.Black)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .zIndex(if (isSurfaceVisible) 1f else -1f)
                .graphicsLayer {
                    if (!isInPipMode && !isFullscreen) {
                        val travel = (size.height - 130.dp.toPx()).coerceAtLeast(0f)
                        translationY = (1f - expandProgress) * travel
                        scaleX = watchScale
                        scaleY = watchScale
                        alpha = (expandProgress / 0.22f).coerceIn(0f, 1f)
                    } else {
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = 1f
                    }
                }
                .clip(RoundedCornerShape(watchCorner))
                .background(
                    if (isInPipMode || isFullscreen || centerStageMode) Color.Black
                    else if (isSurfaceVisible) MaterialTheme.colorScheme.background
                    else Color.Transparent
                ),
        ) {
            Box(
                modifier = surfaceSizeModifier,
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            keepScreenOn = true
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            player = playback.player
                        }
                    },
                    update = { view ->
                        if (view.player !== playback.player) {
                            view.player = playback.player
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Watch Controls & Details layered INSIDE the exact same transformed container!
            val wId = activeWatchId
            if (!isInPipMode && isSurfaceVisible && wId != null) {
                WatchOverlay(
                    videoId = wId,
                    fallbackCard = activeWatchCard,
                    repository = repository,
                    cache = cache,
                    playback = playback,
                    nowPlaying = nowPlaying,
                    centerStageMode = centerStageMode,
                    isFullscreen = isFullscreen,
                    onCenterStageChange = { centerStageMode = it },
                    onFullscreenChange = { isFullscreen = it },
                    onDragYChange = { watchDragY = it },
                    onMinimize = {
                        isFullscreen = false
                        watchDragY = 0f
                        watchExpanded = false
                    },
                    onEnterPip = onEnterPip,
                    onVideoClick = openVideo,
                    onChannelClick = openChannel,
                )
            }
        }
    }

    if (showSignInDialog) {
        DeviceCodeSignInDialog(
            repository = repository,
            onDismiss = { showSignInDialog = false },
            onSignedIn = {
                cache.clearAccountData()
                refreshAccounts()
                refreshKey++
            },
        )
    }
}
