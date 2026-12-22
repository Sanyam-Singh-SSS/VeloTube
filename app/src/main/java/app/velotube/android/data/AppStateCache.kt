package app.velotube.android.data

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory session cache so switching between Home, Shorts, Subscriptions, and Library
 * never wipes loaded feeds or forces unnecessary network refreshes.
 * Also tracks the user's last Short index/position and preloaded stream URLs.
 */
@Stable
class AppStateCache {
    // Home feed cached per category
    val homeSections = mutableStateMapOf<HomeCategory, List<FeedSection>>()
    var selectedHomeCategory by mutableStateOf(HomeCategory.HOME)

    // Subscriptions cache
    var subsChannels by mutableStateOf<List<VideoCard>>(emptyList())
    var subsSections by mutableStateOf<List<FeedSection>>(emptyList())
    var subsLoaded by mutableStateOf(false)

    // Library cache
    var historySection by mutableStateOf<FeedSection?>(null)
    var playlistsSections by mutableStateOf<List<FeedSection>>(emptyList())
    var libraryLoaded by mutableStateOf(false)

    // Shorts state + preloaded stream URLs
    var shortsList by mutableStateOf<List<VideoCard>>(emptyList())
    var lastShortsGroup: com.liskovsoft.mediaserviceinterfaces.data.MediaGroup? = null
    var shortsLoaded by mutableStateOf(false)
    var lastShortIndex by mutableIntStateOf(0)
    var lastShortPositionMs by mutableLongStateOf(0L)
    val shortStreamUrls = ConcurrentHashMap<String, String>()
    val shortStreamDetails = ConcurrentHashMap<String, VideoDetail>()

    // Channel logo cache (populated from Subscriptions, VideoDetail, and Channel loads)
    val channelAvatars = ConcurrentHashMap<String, String>()

    // Cached VideoDetail objects so reopening a minimized video never reloads/restarts playback
    val videoDetails = ConcurrentHashMap<String, VideoDetail>()

    fun clearAccountData() {
        homeSections.clear()
        subsChannels = emptyList()
        subsSections = emptyList()
        subsLoaded = false
        historySection = null
        playlistsSections = emptyList()
        libraryLoaded = false
    }
}
