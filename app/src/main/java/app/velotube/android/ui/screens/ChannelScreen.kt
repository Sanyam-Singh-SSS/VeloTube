package app.velotube.android.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.velotube.android.data.ChannelAvatarCache
import app.velotube.android.data.ChannelInfo
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.ExpressiveLoader
import app.velotube.android.ui.components.ExpressiveVideoCard
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

private enum class ChannelTab(val label: String) {
    HOME("Home"),
    VIDEOS("Videos"),
    SHORTS("Shorts"),
    LIVE("Live"),
    PLAYLISTS("Playlists"),
}

private enum class VideoSort(val label: String) {
    LATEST("Latest"),
    POPULAR("Popular"),
    OLDEST("Oldest"),
}

private fun parseApproxViews(subtitle: String): Long {
    val match = Regex("([\\d.,]+)\\s*([KkMmBb]?)\\s*view", RegexOption.IGNORE_CASE).find(subtitle)
        ?: return 0L
    val num = match.groupValues[1].replace(",", "").toDoubleOrNull() ?: return 0L
    val mult = when (match.groupValues[2].uppercase()) {
        "K" -> 1_000.0
        "M" -> 1_000_000.0
        "B" -> 1_000_000_000.0
        else -> 1.0
    }
    return (num * mult).toLong()
}

@Composable
fun ChannelScreen(
    channelId: String,
    fallbackName: String,
    repository: YouTubeRepository,
    onBack: () -> Unit,
    onVideoClick: (VideoCard) -> Unit,
    bottomPadding: PaddingValues,
) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<ChannelInfo?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isSubscribed by remember { mutableStateOf(false) }
    var selectedTab by remember { mutableStateOf(ChannelTab.HOME) }
    var videoSort by remember { mutableStateOf(VideoSort.LATEST) }

    LaunchedEffect(channelId) {
        isLoading = true
        info = runCatching { repository.loadChannel(channelId, fallbackName) }.getOrNull()
        isLoading = false
    }

    val sections = info?.sections.orEmpty()
    val allItems = remember(sections) {
        sections.flatMap { it.items }.distinctBy { it.id }
    }
    val videosList = remember(allItems) {
        allItems.filter { !it.isShorts && !it.isPlaylist && !it.isChannel && !it.isLive }
    }
    val shortsList = remember(allItems) {
        allItems.filter { it.isShorts }
    }
    val liveList = remember(allItems) {
        allItems.filter { it.isLive }
    }
    val playlistsList = remember(allItems) {
        allItems.filter { it.isPlaylist }
    }

    val availableTabs = remember(videosList, shortsList, liveList, playlistsList) {
        buildList {
            add(ChannelTab.HOME)
            if (videosList.isNotEmpty()) add(ChannelTab.VIDEOS)
            if (shortsList.isNotEmpty()) add(ChannelTab.SHORTS)
            if (liveList.isNotEmpty()) add(ChannelTab.LIVE)
            if (playlistsList.isNotEmpty()) add(ChannelTab.PLAYLISTS)
        }
    }

    val sortedVideos = remember(videosList, videoSort) {
        when (videoSort) {
            VideoSort.LATEST -> videosList
            VideoSort.POPULAR -> videosList.sortedByDescending { parseApproxViews(it.subtitle) }
            VideoSort.OLDEST -> videosList.reversed()
        }
    }

    val avatarUrl = info?.avatarUrl ?: ChannelAvatarCache.get(channelId, fallbackName)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = info?.name ?: fallbackName,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (isLoading) {
            ExpressiveLoader(
                modifier = Modifier.fillMaxSize(),
                message = "Loading channel...",
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 14.dp,
                    end = 14.dp,
                    bottom = bottomPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Channel Banner + Header Card (official YouTube style)
                item {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            val banner = info?.bannerUrl
                            if (!banner.isNullOrBlank()) {
                                AsyncImage(
                                    model = banner,
                                    contentDescription = "$fallbackName banner",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(112.dp),
                                )
                            }
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!avatarUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = avatarUrl,
                                        contentDescription = fallbackName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Text(
                                        text = fallbackName.firstOrNull()?.uppercaseChar()?.toString() ?: "C",
                                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = info?.name ?: fallbackName,
                                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = buildString {
                                        if (!info?.subscriberCount.isNullOrBlank()) {
                                            append(info?.subscriberCount)
                                            append(" • ")
                                        }
                                        append("${allItems.size} items")
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isSubscribed) {
                                FilledTonalButton(
                                    onClick = {
                                        isSubscribed = false
                                        scope.launch { repository.setSubscribe(channelId, false) }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Text("Subscribed")
                                }
                            } else {
                                Button(
                                    onClick = {
                                        isSubscribed = true
                                        scope.launch { repository.setSubscribe(channelId, true) }
                                    },
                                    shape = RoundedCornerShape(18.dp),
                                ) {
                                    Text("Subscribe")
                                }
                            }
                        }
                    }
                }
            }

                // Classic YouTube Expressive Tabs
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        availableTabs.forEach { tab ->
                            val selected = selectedTab == tab
                            val bg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                animationSpec = spring(),
                                label = "ch_tab_bg",
                            )
                            val fg by animateColorAsState(
                                targetValue = if (selected) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface,
                                animationSpec = spring(),
                                label = "ch_tab_fg",
                            )
                            Surface(
                                shape = RoundedCornerShape(if (selected) 14.dp else 20.dp),
                                color = bg,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(if (selected) 14.dp else 20.dp))
                                    .clickable { selectedTab = tab },
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = fg,
                                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                                )
                            }
                        }
                    }
                }

                when (selectedTab) {
                    ChannelTab.HOME -> {
                        sections.forEach { sec ->
                            if (sec.title.isNotBlank()) {
                                item {
                                    Text(
                                        text = sec.title,
                                        style = MaterialTheme.typography.titleLarge,
                                        modifier = Modifier.padding(start = 6.dp, top = 6.dp),
                                    )
                                }
                            }
                            itemsIndexed(sec.items, key = { i, v -> "h-${v.id}-$i" }) { _, video ->
                                ExpressiveVideoCard(
                                    video = video,
                                    channelAvatarUrl = avatarUrl,
                                    onClick = { onVideoClick(video) },
                                )
                            }
                        }
                    }

                    ChannelTab.VIDEOS -> {
                        // Sort Chips (Latest, Popular, Oldest)
                        item {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                            ) {
                                VideoSort.entries.forEach { sort ->
                                    val selected = videoSort == sort
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surfaceContainerLow,
                                        modifier = Modifier.clickable { videoSort = sort },
                                    ) {
                                        Text(
                                            text = sort.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                        )
                                    }
                                }
                            }
                        }
                        itemsIndexed(sortedVideos, key = { i, v -> "v-${v.id}-$i" }) { _, video ->
                            ExpressiveVideoCard(
                                video = video,
                                channelAvatarUrl = avatarUrl,
                                onClick = { onVideoClick(video) },
                            )
                        }
                    }

                    ChannelTab.SHORTS -> {
                        val rows = shortsList.chunked(2)
                        itemsIndexed(rows, key = { i, _ -> "sr-$i" }) { _, pair ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { short ->
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(9f / 16f)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                            .clickable { onVideoClick(short) },
                                    ) {
                                        AsyncImage(
                                            model = short.thumbnailUrl,
                                            contentDescription = short.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .align(Alignment.BottomCenter)
                                                .background(Color(0x99000000))
                                                .padding(10.dp),
                                        ) {
                                            Text(
                                                text = short.title,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    ChannelTab.LIVE -> {
                        itemsIndexed(liveList, key = { i, v -> "l-${v.id}-$i" }) { _, video ->
                            ExpressiveVideoCard(
                                video = video,
                                channelAvatarUrl = avatarUrl,
                                onClick = { onVideoClick(video) },
                            )
                        }
                    }

                    ChannelTab.PLAYLISTS -> {
                        itemsIndexed(playlistsList, key = { i, v -> "p-${v.id}-$i" }) { _, playlist ->
                            ExpressiveVideoCard(
                                video = playlist,
                                channelAvatarUrl = avatarUrl,
                                onClick = { onVideoClick(playlist) },
                            )
                        }
                    }
                }
            }
        }
    }
}
