package app.velotube.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.velotube.android.data.FeedSection
import app.velotube.android.data.HomeCategory
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.AccountAvatarChip
import app.velotube.android.ui.components.ExpressiveCategoryBar
import app.velotube.android.ui.components.ExpressiveLoader
import app.velotube.android.ui.components.ExpressiveVideoCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    repository: YouTubeRepository,
    cache: app.velotube.android.data.AppStateCache,
    accountAvatarUrl: String?,
    isSignedIn: Boolean,
    refreshKey: Int,
    onSearchClick: () -> Unit,
    onAccountClick: () -> Unit,
    onVideoClick: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val scope = rememberCoroutineScope()
    val selectedCategory = cache.selectedHomeCategory
    val sections = cache.homeSections[selectedCategory].orEmpty()
    var isLoading by remember { mutableStateOf(sections.isEmpty()) }
    var isRefreshing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    suspend fun fetchFeed(category: HomeCategory, refresh: Boolean = false) {
        if (!refresh && !cache.homeSections[category].isNullOrEmpty()) {
            isLoading = false
            return
        }
        if (refresh) isRefreshing = true else isLoading = true
        errorMessage = null
        try {
            val loaded = repository.loadHome(category)
            if (loaded.isNotEmpty()) {
                cache.homeSections[category] = loaded
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (err: Throwable) {
            errorMessage = err.message ?: "Unable to load feed. Check your connection."
        }
        isLoading = false
        isRefreshing = false
    }

    LaunchedEffect(selectedCategory, refreshKey) {
        fetchFeed(selectedCategory)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        // Expressive top header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(34.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "VeloTube",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = onSearchClick,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.width(8.dp))
            AccountAvatarChip(
                avatarUrl = accountAvatarUrl,
                isSignedIn = isSignedIn,
                onClick = onAccountClick,
            )
        }

        ExpressiveCategoryBar(
            selected = selectedCategory,
            onSelect = { cache.selectedHomeCategory = it },
        )

        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = { scope.launch { fetchFeed(selectedCategory, refresh = true) } },
            modifier = Modifier.weight(1f),
        ) {
            when {
                isLoading && sections.isEmpty() -> {
                    ExpressiveLoader(
                        modifier = Modifier.fillMaxSize(),
                        message = "Loading ${selectedCategory.label.lowercase()}...",
                    )
                }

                (errorMessage != null || sections.isEmpty()) -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = errorMessage ?: "No videos returned yet. Tap retry to refresh.",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = { scope.launch { fetchFeed(selectedCategory) } },
                            shape = RoundedCornerShape(18.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Retry")
                        }
                    }
                }

                else -> {
                    val flatItems = remember(sections) {
                        buildList<Any> {
                            sections.forEachIndexed { sIdx, sec ->
                                if (sec.title.isNotBlank() && sIdx > 0) {
                                    add("HEADER:${sec.title}")
                                }
                                addAll(sec.items)
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 14.dp,
                            end = 14.dp,
                            top = 4.dp,
                            bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(
                            items = flatItems,
                            key = { index, item ->
                                when (item) {
                                    is VideoCard -> "${item.id}-$index"
                                    else -> "hdr-$item-$index"
                                }
                            },
                        ) { _, entry ->
                            when (entry) {
                                is String -> {
                                    Text(
                                        text = entry.removePrefix("HEADER:"),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        modifier = Modifier.padding(
                                            start = 6.dp,
                                            top = 8.dp,
                                            bottom = 2.dp,
                                        ),
                                    )
                                }

                                is VideoCard -> {
                                    ExpressiveVideoCard(
                                        video = entry,
                                        channelAvatarUrl = entry.channelAvatarUrl
                                            ?: entry.channelId?.let { cache.channelAvatars[it] },
                                        onClick = { onVideoClick(entry) },
                                        onChannelClick = entry.channelId?.let { cid ->
                                            { onChannelClick(cid, entry.channelName) }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
