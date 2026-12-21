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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Comment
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.velotube.android.data.VideoCard
import app.velotube.android.data.YouTubeRepository
import app.velotube.android.ui.components.ExpressiveLoader
import coil.compose.AsyncImage

@OptIn(UnstableApi::class)
@Composable
fun ShortsScreen(
    repository: YouTubeRepository,
    onOpenFullPlayer: (VideoCard) -> Unit,
    onChannelClick: (String, String) -> Unit,
    bottomPadding: PaddingValues,
) {
    val context = LocalContext.current
    var shorts by remember { mutableStateOf<List<VideoCard>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    val shortsPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
        }
    }

    DisposableEffect(Unit) {
        onDispose { shortsPlayer.release() }
    }

    LaunchedEffect(Unit) {
        isLoading = true
        shorts = repository.loadShorts()
        isLoading = false
    }

    if (isLoading) {
        ExpressiveLoader(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            message = "Loading Shorts...",
        )
        return
    }

    if (shorts.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "No Shorts available right now",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    val pagerState = rememberPagerState(pageCount = { shorts.size })
    var activePageUrl by remember { mutableStateOf<String?>(null) }
    var isPaused by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage, shorts) {
        val current = shorts.getOrNull(pagerState.currentPage) ?: return@LaunchedEffect
        activePageUrl = null
        isPaused = false
        shortsPlayer.stop()
        val url = repository.getQuickStreamUrl(current.id)
        if (url != null) {
            activePageUrl = url
            shortsPlayer.setMediaItem(MediaItem.fromUri(url))
            shortsPlayer.prepare()
            shortsPlayer.playWhenReady = true
        }
    }

    VerticalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) { page ->
        val item = shorts[page]
        val isCurrent = page == pagerState.currentPage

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
            // Thumbnail placeholder underneath
            AsyncImage(
                model = item.thumbnailUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )

            if (isCurrent && activePageUrl != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            player = shortsPlayer
                        }
                    },
                    update = { it.player = shortsPlayer },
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

            // Bottom gradient scrim for readable metadata (cheap linear gradient, zero blur)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0xCC000000))
                        )
                    ),
            )

            // Bottom metadata & right-hand expressive action pills
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomStart)
                    .padding(
                        start = 16.dp,
                        end = 12.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 20.dp,
                    ),
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable {
                            item.channelId?.let { onChannelClick(it, item.channelName) }
                        },
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = item.channelName.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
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
                        label = "Watch",
                        onClick = { onOpenFullPlayer(item) },
                    )
                    ShortActionPill(
                        icon = Icons.Rounded.Comment,
                        label = "Comments",
                        onClick = { onOpenFullPlayer(item) },
                    )
                    ShortActionPill(
                        icon = Icons.Rounded.OpenInFull,
                        label = "Full",
                        onClick = { onOpenFullPlayer(item) },
                    )
                }
            }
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
