package app.velotube.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Login
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.velotube.android.data.FeedSection
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.ExpressiveLoader
import app.velotube.android.ui.components.ExpressiveVideoCard
import coil.compose.AsyncImage

@Composable
fun SubscriptionsScreen(
    repository: YouTubeRepository,
    cache: app.velotube.android.data.AppStateCache,
    isSignedIn: Boolean,
    refreshKey: Int,
    onSignInClick: () -> Unit,
    onVideoClick: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val channels = cache.subsChannels
    val sections = cache.subsSections
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(isSignedIn, refreshKey) {
        if (!isSignedIn) {
            cache.subsChannels = emptyList()
            cache.subsSections = emptyList()
            cache.subsLoaded = false
            return@LaunchedEffect
        }
        if (cache.subsLoaded) return@LaunchedEffect
        isLoading = true
        runCatching { repository.loadSubscriptions() }
            .onSuccess { (ch, sec) ->
                ch.forEach { c ->
                    val cid = c.channelId ?: c.id
                    val thumb = c.thumbnailUrl
                    if (cid.isNotBlank() && !thumb.isNullOrBlank()) {
                        cache.channelAvatars[cid] = thumb
                    }
                }
                cache.subsChannels = ch
                cache.subsSections = sec
                cache.subsLoaded = true
            }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Text(
            text = "Subscriptions",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
        )

        when {
            !isSignedIn -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .clip(RoundedCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Subscriptions,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = "Sign in to see your channels",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Connect your Google account using SmartTube's device code to sync subscriptions, watch history, and playlists.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onSignInClick,
                        shape = RoundedCornerShape(20.dp),
                    ) {
                        Icon(Icons.Rounded.Login, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sign in with Google")
                    }
                }
            }

            isLoading -> {
                ExpressiveLoader(
                    modifier = Modifier.fillMaxSize(),
                    message = "Loading subscriptions...",
                )
            }

            else -> {
                val videos = sections.flatMap { it.items }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (channels.isNotEmpty()) {
                        item(key = "channels_row") {
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                itemsIndexed(channels, key = { i, c -> "${c.id}-$i" }) { _, ch ->
                                    Column(
                                        modifier = Modifier
                                            .width(68.dp)
                                            .clickable {
                                                ch.channelId?.let { onChannelClick(it, ch.title) }
                                                    ?: onChannelClick(ch.id, ch.title)
                                            },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        ) {
                                            AsyncImage(
                                                model = ch.thumbnailUrl,
                                                contentDescription = ch.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = ch.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    itemsIndexed(videos, key = { i, v -> "${v.id}-$i" }) { _, video ->
                        ExpressiveVideoCard(
                            video = video,
                            onClick = { onVideoClick(video) },
                            onChannelClick = video.channelId?.let { cid ->
                                { onChannelClick(cid, video.channelName) }
                            },
                            modifier = Modifier.padding(horizontal = 14.dp),
                        )
                    }
                }
            }
        }
    }
}
