package app.velotube.android.data

import androidx.compose.runtime.Immutable
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.oauth.Account

@Immutable
data class VideoCard(
    val id: String,
    val title: String,
    val channelName: String,
    val channelId: String?,
    val channelAvatarUrl: String? = null,
    val subtitle: String,
    val thumbnailUrl: String?,
    val durationMs: Long,
    val badgeText: String?,
    val isLive: Boolean,
    val isShorts: Boolean,
    val isChannel: Boolean,
    val isPlaylist: Boolean,
    val percentWatched: Int,
    val playlistId: String?,
    val rawItem: MediaItem? = null,
)

@Immutable
data class FeedSection(
    val title: String,
    val items: List<VideoCard>,
    val rawGroup: MediaGroup? = null,
)

@Immutable
data class ChapterData(
    val title: String,
    val startMs: Long,
    val thumbnailUrl: String?,
)

@Immutable
data class StreamQualityOption(
    val label: String,
    val height: Int,
    val url: String = "",
    val audioUrl: String? = null,
    val mimeType: String = "",
    val isDash: Boolean = false,
    val groupIndex: Int = -1,
    val trackIndex: Int = -1,
    val fps: Int = 0,
    val isSelected: Boolean = false,
)

@Immutable
data class VideoDetail(
    val videoId: String,
    val title: String,
    val author: String,
    val authorAvatarUrl: String?,
    val channelId: String?,
    val subscriberCount: String?,
    val viewCount: String?,
    val likeCount: String?,
    val dislikeCount: String?,
    val publishedDate: String?,
    val description: String,
    val isSubscribed: Boolean,
    val likeStatus: Int, // 0 none, 1 like, 2 dislike
    val isLive: Boolean,
    val durationMs: Long,
    val commentsKey: String?,
    val chapters: List<ChapterData>,
    val suggestions: List<VideoCard>,
    val sponsorSegments: List<SponsorSegmentData>,
    val hlsUrl: String?,
    val dashUrl: String?,
    val hasMpdStream: Boolean,
    val qualities: List<StreamQualityOption>,
    val defaultStreamUrl: String?,
    val defaultAudioUrl: String? = null,
    val mpdXml: String? = null,
    val firstComment: CommentData? = null,
    val nextVideo: VideoCard?,
)

@Immutable
data class SponsorSegmentData(
    val startMs: Long,
    val endMs: Long,
    val category: String,
    val action: String,
) {
    val label: String
        get() = when (category) {
            "sponsor" -> "Sponsor"
            "intro" -> "Intro"
            "outro" -> "Outro"
            "interaction" -> "Reminder"
            "selfpromo" -> "Self-promo"
            "music_offtopic" -> "Non-music"
            "preview" -> "Preview"
            "filler" -> "Filler"
            else -> category.replaceFirstChar { it.uppercase() }
        }
}

@Immutable
data class CommentData(
    val id: String,
    val authorName: String,
    val authorPhoto: String?,
    val message: String,
    val publishedDate: String?,
    val likeCount: String?,
    val replyCount: String?,
    val isLiked: Boolean,
    val nestedCommentsKey: String?,
)

@Immutable
data class CommentsPage(
    val comments: List<CommentData>,
    val nextKey: String?,
)

@Immutable
data class AccountInfo(
    val id: Int,
    val name: String,
    val email: String,
    val avatarUrl: String?,
    val isSelected: Boolean,
    val rawAccount: Account? = null,
)

@Immutable
data class SignInCodeState(
    val code: String = "",
    val url: String = "https://www.google.com/device",
    val isLoading: Boolean = false,
    val error: String? = null,
    val success: Boolean = false,
)

@Immutable
data class ChannelInfo(
    val channelId: String,
    val name: String,
    val avatarUrl: String? = null,
    val bannerUrl: String? = null,
    val subscriberCount: String? = null,
    val description: String? = null,
    val sections: List<FeedSection>,
)

fun formatDuration(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}
