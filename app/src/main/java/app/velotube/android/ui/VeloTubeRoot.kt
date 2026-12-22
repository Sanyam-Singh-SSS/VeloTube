package app.velotube.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import app.velotube.android.ui.screens.WatchScreen
import kotlinx.coroutines.delay

sealed interface OverlayRoute {
    data object None : OverlayRoute
    data object Search : OverlayRoute
    data object Settings : OverlayRoute
    data class Channel(val channelId: String, val name: String) : OverlayRoute
}

@Composable
fun VeloTubeRoot(
    repository: YouTubeRepository,
    preferencesStore: PreferencesStore,
    playback: PlaybackStateHolder,
    isInPipMode: Boolean,
    initialVideoId: String?,
    onEnterPip: () -> Unit,
) {
    val settings by preferencesStore.state.collectAsState()
    val nowPlaying by playback.state.collectAsState()

    val cache = remember { AppStateCache() }

    var selectedTab by remember { mutableStateOf(VeloTab.HOME) }
    var overlay by remember { mutableStateOf<OverlayRoute>(OverlayRoute.None) }

    // Keep Watch player state separate so minimizing animates cleanly into the MiniPlayer pill!
    var watchExpanded by remember { mutableStateOf(false) }
    var activeWatchId by remember { mutableStateOf<String?>(null) }
    var activeWatchCard by remember { mutableStateOf<VideoCard?>(null) }

    var showSignInDialog by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var accounts by remember { mutableStateOf<List<AccountInfo>>(emptyList()) }
    var isSignedIn by remember { mutableStateOf(false) }

    fun refreshAccounts() {
        isSignedIn = repository.isSignedIn()
        accounts = repository.getAccounts()
    }

    LaunchedEffect(Unit) {
        refreshAccounts()
        if (!initialVideoId.isNullOrBlank()) {
            activeWatchId = initialVideoId
            activeWatchCard = null
            watchExpanded = true
        }
    }

    // Lightweight 400ms ticker for seekbar + SponsorBlock auto-skip
    LaunchedEffect(playback.player, settings.sponsorBlockEnabled) {
        while (true) {
            playback.tick(settings.sponsorBlockEnabled)
            delay(400L)
        }
    }

    BackHandler(enabled = watchExpanded || overlay != OverlayRoute.None || selectedTab != VeloTab.HOME) {
        when {
            watchExpanded -> watchExpanded = false
            overlay != OverlayRoute.None -> overlay = OverlayRoute.None
            else -> selectedTab = VeloTab.HOME
        }
    }

    val openVideo: (VideoCard) -> Unit = { card ->
        if (card.isChannel) {
            watchExpanded = false
            overlay = OverlayRoute.Channel(card.channelId ?: card.id, card.title)
        } else {
            activeWatchId = card.id
            activeWatchCard = card
            watchExpanded = true
        }
    }

    val openChannel: (String, String) -> Unit = { cid, name ->
        watchExpanded = false
        overlay = OverlayRoute.Channel(cid, name)
    }

    val activeTabs = remember(settings.showShortsTab) {
        if (settings.showShortsTab) VeloTab.entries
        else VeloTab.entries.filterNot { it == VeloTab.SHORTS }
    }

    val selectedAccount = accounts.firstOrNull { it.isSelected } ?: accounts.firstOrNull()
    val bottomChromeHeight = if (nowPlaying.videoId != null) 152.dp else 86.dp

    if (isInPipMode) {
        val watchId = activeWatchId ?: nowPlaying.videoId
        if (watchId != null) {
            WatchScreen(
                videoId = watchId,
                fallbackCard = activeWatchCard,
                repository = repository,
                playback = playback,
                nowPlaying = nowPlaying,
                isInPipMode = true,
                onMinimize = { watchExpanded = false },
                onEnterPip = onEnterPip,
                onVideoClick = openVideo,
                onChannelClick = openChannel,
            )
            return
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Primary Content Layer (tabs & non-watch overlays)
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
                            onOpenFullPlayer = openVideo,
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
        // Auto-hides on Shorts (and when Watch player is expanded or Settings is open)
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
                                watchExpanded = true
                            }
                        },
                        onTogglePlay = { playback.togglePlayPause() },
                        onClose = { playback.stop() },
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

        // Animated Full Watch Player Overlay (springs smoothly down into the MiniPlayer pill!)
        AnimatedVisibility(
            visible = watchExpanded && activeWatchId != null,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f),
            ) + scaleIn(
                initialScale = 0.92f,
                animationSpec = spring(dampingRatio = 0.80f, stiffness = 360f),
            ) + fadeIn(spring(stiffness = Spring.StiffnessMedium)),
            exit = slideOutVertically(
                targetOffsetY = { (it * 0.85f).toInt() },
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
            ) + scaleOut(
                targetScale = 0.84f,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
            ) + fadeOut(spring(stiffness = Spring.StiffnessMedium)),
        ) {
            val wId = activeWatchId
            if (wId != null) {
                WatchScreen(
                    videoId = wId,
                    fallbackCard = activeWatchCard,
                    repository = repository,
                    playback = playback,
                    nowPlaying = nowPlaying,
                    isInPipMode = false,
                    onMinimize = { watchExpanded = false },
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
