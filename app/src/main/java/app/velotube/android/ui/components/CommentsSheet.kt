package app.velotube.android.ui.components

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.velotube.android.data.CommentData
import app.velotube.android.data.YouTubeRepository
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * Reusable comments panel with automatic infinite-scroll pagination and nested replies.
 * Used in both WatchOverlay and ShortsScreen.
 */
@Composable
fun CommentsSheetContent(
    commentsKey: String?,
    repository: YouTubeRepository,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var comments by remember(commentsKey) { mutableStateOf<List<CommentData>>(emptyList()) }
    var nextKey by remember(commentsKey) { mutableStateOf<String?>(null) }
    var isLoading by remember(commentsKey) { mutableStateOf(true) }
    var isLoadingMore by remember(commentsKey) { mutableStateOf(false) }
    var repliesMap by remember(commentsKey) { mutableStateOf<Map<String, List<CommentData>>>(emptyMap()) }

    LaunchedEffect(commentsKey) {
        if (commentsKey.isNullOrBlank()) {
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        val page = repository.getComments(commentsKey)
        comments = page.comments
        nextKey = page.nextKey
        isLoading = false
    }

    // Automatic infinite scroll when reaching within 3 items of the bottom
    val shouldLoadMore by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore, nextKey, isLoading) {
        val k = nextKey
        if (shouldLoadMore && !k.isNullOrBlank() && !isLoadingMore && !isLoading) {
            isLoadingMore = true
            try {
                val more = runCatching { repository.getComments(k) }.getOrNull()
                if (more != null) {
                    val existingIds = comments.mapTo(mutableSetOf()) { it.id }
                    val added = more.comments.filterNot { it.id in existingIds }
                    comments = comments + added
                    nextKey = if (more.nextKey == k || added.isEmpty()) null else more.nextKey
                } else {
                    nextKey = null
                }
            } finally {
                isLoadingMore = false
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Text(
            text = "Comments",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        when {
            isLoading -> {
                ExpressiveLoader(modifier = Modifier.fillMaxSize(), message = "Loading comments...")
            }

            comments.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No comments yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            else -> {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(comments, key = { i, c -> "${c.id}-$i" }) { _, c ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.Top) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                ) {
                                    AsyncImage(
                                        model = c.authorPhoto,
                                        contentDescription = c.authorName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = listOfNotNull(c.authorName, c.publishedDate).joinToString(" • "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = c.message,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (!c.nestedCommentsKey.isNullOrBlank()) {
                                        TextButton(
                                            onClick = {
                                                val rKey = c.nestedCommentsKey ?: return@TextButton
                                                scope.launch {
                                                    val rep = repository.getComments(rKey)
                                                    repliesMap = repliesMap + (c.id to rep.comments)
                                                }
                                            },
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = c.replyCount?.let { "$it replies" } ?: "View replies",
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                    repliesMap[c.id]?.forEach { r ->
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainer,
                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                        ) {
                                            Column(modifier = Modifier.padding(10.dp)) {
                                                Text(
                                                    text = listOfNotNull(r.authorName, r.publishedDate).joinToString(" • "),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                Text(text = r.message, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isLoadingMore) {
                        item(key = "loading_more") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                            }
                        }
                    }
                }
            }
        }
    }
}
