package app.velotube.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
    data class Watch(val videoId: String, val card: VideoCard? = null) : OverlayRoute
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

    var selectedTab by remember { mutableStateOf(VeloTab.HOME) }
    var overlay by remember { mutableStateOf<OverlayRoute>(OverlayRoute.None) }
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
            overlay = OverlayRoute.Watch(initialVideoId)
        }
    }

    // Lightweight 400ms ticker for seekbar + SponsorBlock auto-skip
    LaunchedEffect(playback.player, settings.sponsorBlockEnabled) {
        while (true) {
            playback.tick(settings.sponsorBlockEnabled)
            delay(400L)
        }
    }

    // Handle system Back cleanly
    BackHandler(enabled = overlay != OverlayRoute.None || selectedTab != VeloTab.HOME) {
        when {
            overlay != OverlayRoute.None -> overlay = OverlayRoute.None
            else -> selectedTab = VeloTab.HOME
        }
    }

    val openVideo: (VideoCard) -> Unit = { card ->
        if (card.isChannel) {
            overlay = OverlayRoute.Channel(card.channelId ?: card.id, card.title)
        } else {
            overlay = OverlayRoute.Watch(card.id, card)
        }
    }

    val openChannel: (String, String) -> Unit = { cid, name ->
        overlay = OverlayRoute.Channel(cid, name)
    }

    val activeTabs = remember(settings.showShortsTab) {
        if (settings.showShortsTab) VeloTab.entries
        else VeloTab.entries.filterNot { it == VeloTab.SHORTS }
    }

    val selectedAccount = accounts.firstOrNull { it.isSelected } ?: accounts.firstOrNull()
    val bottomChromeHeight = if (nowPlaying.videoId != null) 152.dp else 86.dp

    // In PiP mode show pure video
    if (isInPipMode) {
        val watchId = (overlay as? OverlayRoute.Watch)?.videoId ?: nowPlaying.videoId
        if (watchId != null) {
            WatchScreen(
                videoId = watchId,
                fallbackCard = (overlay as? OverlayRoute.Watch)?.card,
                repository = repository,
                playback = playback,
                nowPlaying = nowPlaying,
                isInPipMode = true,
                onMinimize = { overlay = OverlayRoute.None },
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
        // Primary Content Layer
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

            is OverlayRoute.Watch -> {
                WatchScreen(
                    videoId = current.videoId,
                    fallbackCard = current.card,
                    repository = repository,
                    playback = playback,
                    nowPlaying = nowPlaying,
                    isInPipMode = false,
                    onMinimize = { overlay = OverlayRoute.None },
                    onEnterPip = onEnterPip,
                    onVideoClick = openVideo,
                    onChannelClick = openChannel,
                )
            }

            OverlayRoute.None -> {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "tab_content",
                ) { tab ->
                    when (tab) {
                        VeloTab.HOME -> HomeScreen(
                            repository = repository,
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
                            onOpenFullPlayer = openVideo,
                            onChannelClick = openChannel,
                            bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                        )

                        VeloTab.SUBS -> SubscriptionsScreen(
                            repository = repository,
                            isSignedIn = isSignedIn,
                            refreshKey = refreshKey,
                            onSignInClick = { showSignInDialog = true },
                            onVideoClick = openVideo,
                            onChannelClick = openChannel,
                            bottomPadding = PaddingValues(bottom = bottomChromeHeight),
                        )

                        VeloTab.LIBRARY -> LibraryScreen(
                            repository = repository,
                            accounts = accounts,
                            isSignedIn = isSignedIn,
                            refreshKey = refreshKey,
                            onSignInClick = { showSignInDialog = true },
                            onSignOutClick = {
                                repository.signOut()
                                refreshAccounts()
                                refreshKey++
                            },
                            onSelectAccount = { acc ->
                                acc.rawAccount?.let {
                                    repository.selectAccount(it)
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
        val showChrome = overlay !is OverlayRoute.Watch && overlay !is OverlayRoute.Settings
        if (showChrome) {
            Column(
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                MiniPlayerBar(
                    nowPlaying = nowPlaying,
                    onOpen = {
                        nowPlaying.videoId?.let { overlay = OverlayRoute.Watch(it) }
                    },
                    onTogglePlay = { playback.togglePlayPause() },
                    onClose = { playback.stop() },
                )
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

    if (showSignInDialog) {
        DeviceCodeSignInDialog(
            repository = repository,
            onDismiss = { showSignInDialog = false },
            onSignedIn = {
                refreshAccounts()
                refreshKey++
            },
        )
    }
}
