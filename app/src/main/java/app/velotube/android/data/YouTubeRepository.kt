package app.velotube.android.data

import android.util.Log
import com.liskovsoft.mediaserviceinterfaces.ServiceManager
import com.liskovsoft.mediaserviceinterfaces.data.MediaGroup
import com.liskovsoft.mediaserviceinterfaces.data.MediaItem
import com.liskovsoft.mediaserviceinterfaces.data.MediaItemFormatInfo
import com.liskovsoft.mediaserviceinterfaces.data.SponsorSegment
import com.liskovsoft.mediaserviceinterfaces.oauth.Account
import com.liskovsoft.mediaserviceinterfaces.oauth.SignInCode
import com.liskovsoft.youtubeapi.service.YouTubeServiceManager
import io.reactivex.disposables.Disposable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

enum class HomeCategory(val label: String) {
    HOME("For you"),
    TRENDING("Trending"),
    MUSIC("Music"),
    GAMING("Gaming"),
    NEWS("News"),
    SPORTS("Sports"),
    LIVE("Live"),
}

class YouTubeRepository(private val preferencesStore: PreferencesStore) {
    private val service: ServiceManager by lazy { YouTubeServiceManager.instance() }

    private fun MediaItem.toVideoCard(): VideoCard {
        val rawTitle = title.orEmpty().trim()
        val authorName = author.orEmpty().ifBlank {
            secondTitle?.toString()?.substringBefore(" • ").orEmpty()
        }
        val subtitleText = secondTitle?.toString().orEmpty().ifBlank { authorName }
        val isShortFlag = isShorts ||
            badgeText.equals("SHORTS", ignoreCase = true) ||
            (rawTitle.contains("#shorts", ignoreCase = true) && durationMs in 1L..62_000L)
        return VideoCard(
            id = videoId ?: playlistId ?: channelId ?: id.toString(),
            title = rawTitle,
            channelName = authorName,
            channelId = channelId,
            channelAvatarUrl = if (type == MediaItem.TYPE_CHANNEL) {
                cardImageUrl?.also { ChannelAvatarCache.put(channelId ?: id.toString(), authorName.ifBlank { rawTitle }, it) }
            } else {
                ChannelAvatarCache.get(channelId, authorName)
            },
            subtitle = subtitleText,
            thumbnailUrl = cardImageUrl?.takeIf { it.isNotBlank() }
                ?: backgroundImageUrl?.takeIf { it.isNotBlank() },
            durationMs = durationMs,
            badgeText = badgeText,
            isLive = isLive,
            isShorts = isShortFlag,
            isChannel = type == MediaItem.TYPE_CHANNEL,
            isPlaylist = type == MediaItem.TYPE_PLAYLIST,
            percentWatched = percentWatched,
            playlistId = playlistId,
            rawItem = this,
        )
    }

    private fun VideoCard.isValidFeedCard(): Boolean {
        return id.isNotBlank() &&
            title.isNotBlank() &&
            !title.equals("Untitled", ignoreCase = true) &&
            !thumbnailUrl.isNullOrBlank()
    }

    private fun List<MediaGroup>?.toFeedSections(): List<FeedSection> {
        if (this.isNullOrEmpty()) return emptyList()
        return mapNotNull { group ->
            val items = group.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                ?.filter { it.isValidFeedCard() }
                .orEmpty()
            if (items.isEmpty()) null
            else FeedSection(
                title = group.title.orEmpty(),
                items = items,
                rawGroup = group,
            )
        }
    }

    private fun MediaGroup?.toSingleSection(fallbackTitle: String = ""): FeedSection? {
        if (this == null) return null
        val items = mediaItems
            ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
            ?.filter { it.isValidFeedCard() }
            .orEmpty()
        if (items.isEmpty()) return null
        return FeedSection(
            title = title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            items = items,
            rawGroup = this,
        )
    }

    private suspend fun applyDeArrowIfEnabled(sections: List<FeedSection>): List<FeedSection> {
        if (!preferencesStore.state.value.deArrowEnabled) return sections
        val videoIds = sections.flatMap { it.items }
            .filter { !it.isChannel && !it.isPlaylist && it.id.length in 6..16 }
            .map { it.id }
            .distinct()
            .take(30)
        if (videoIds.isEmpty()) return sections

        return runCatching {
            val overrides = mutableMapOf<String, Pair<String?, String?>>()
            service.mediaItemService.getDeArrowDataObserve(videoIds)
                .blockingIterable()
                .forEach { data ->
                    if (data?.videoId != null) {
                        overrides[data.videoId] = data.title to data.thumbnailUrl
                    }
                }
            if (overrides.isEmpty()) return sections
            sections.map { section ->
                section.copy(
                    items = section.items.map { item ->
                        val ov = overrides[item.id] ?: return@map item
                        item.copy(
                            title = ov.first?.takeIf { it.isNotBlank() } ?: item.title,
                            thumbnailUrl = ov.second?.takeIf { it.isNotBlank() } ?: item.thumbnailUrl,
                        )
                    }
                )
            }
        }.getOrElse { sections }
    }

    private fun Throwable.hasNetworkCause(): Boolean {
        var cur: Throwable? = this
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is java.io.IOException) return true
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun io.reactivex.Observable<List<MediaGroup>>.collectFirstNonEmpty(): List<MediaGroup> {
        val collected = mutableListOf<MediaGroup>()
        runCatching {
            this.take(3).blockingIterable().forEach { batch ->
                val valid = batch.orEmpty().filterNotNull().filter { !it.isEmpty }
                if (valid.isNotEmpty()) {
                    collected.addAll(valid)
                    if (collected.size >= 2) return collected
                }
            }
        }
        return collected
    }

    suspend fun loadHome(category: HomeCategory): List<FeedSection> = withContext(Dispatchers.IO) {
        val useWeb = preferencesStore.state.value.homeFeedSource == HomeFeedSource.WEB
        com.liskovsoft.youtubeapi.browse.v2.BrowseConfig.setUseWebHome(useWeb)

        val raw = when (category) {
            HomeCategory.HOME -> {
                val home = runCatching { service.contentService.home.orEmpty() }.getOrDefault(emptyList())
                val nonEmpty = home.filterNotNull().filter { !it.isEmpty }
                if (nonEmpty.isNotEmpty()) {
                    nonEmpty
                } else {
                    // Fallback to Rx stream / Trending / Recommended so guest mode always has videos
                    service.contentService.homeObserve.collectFirstNonEmpty()
                        .ifEmpty { service.contentService.trendingObserve.collectFirstNonEmpty() }
                        .ifEmpty { listOfNotNull(runCatching { service.contentService.recommended }.getOrNull()) }
                }
            }
            HomeCategory.TRENDING -> service.contentService.trendingObserve.collectFirstNonEmpty()
            HomeCategory.MUSIC -> service.contentService.musicObserve.collectFirstNonEmpty()
            HomeCategory.GAMING -> service.contentService.gamingObserve.collectFirstNonEmpty()
            HomeCategory.NEWS -> service.contentService.newsObserve.collectFirstNonEmpty()
            HomeCategory.SPORTS -> service.contentService.sportsObserve.collectFirstNonEmpty()
            HomeCategory.LIVE -> service.contentService.liveObserve.collectFirstNonEmpty()
        }
        val sections = raw.toFeedSections()
        applyDeArrowIfEnabled(sections)
    }

    suspend fun loadShortsGroup(): Pair<List<VideoCard>, MediaGroup?> = withContext(Dispatchers.IO) {
        runCatching {
            val group = service.contentService.shortsObserve.blockingFirst()
            val items = group?.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                ?.filter { it.id.isNotBlank() && !it.isChannel && !it.isPlaylist }
                .orEmpty()
            items to group
        }.getOrDefault(emptyList<VideoCard>() to null)
    }

    suspend fun loadMoreShorts(lastGroup: MediaGroup?): Pair<List<VideoCard>, MediaGroup?> = withContext(Dispatchers.IO) {
        if (lastGroup != null) {
            val continued = runCatching { service.contentService.continueGroup(lastGroup) }.getOrNull()
            val items = continued?.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                ?.filter { it.id.isNotBlank() && !it.isChannel && !it.isPlaylist }
                .orEmpty()
            if (items.isNotEmpty()) return@withContext items to continued
        }
        // Fallback: fetch a fresh batch so Shorts scrolling NEVER stops
        loadShortsGroup()
    }

    suspend fun getShortMetadata(videoId: String): Pair<String?, String?> = withContext(Dispatchers.IO) {
        runCatching {
            val meta = service.mediaItemService.getMetadata(videoId)
            val likes = meta?.likeCount?.takeIf { it.isNotBlank() }
            val cKey = meta?.commentsKey
            likes to cKey
        }.getOrDefault(null to null)
    }

    suspend fun continueGroup(group: MediaGroup): FeedSection? = withContext(Dispatchers.IO) {
        runCatching {
            service.contentService.continueGroup(group).toSingleSection(group.title.orEmpty())
        }.getOrNull()
    }

    suspend fun loadShorts(): List<VideoCard> = withContext(Dispatchers.IO) {
        runCatching {
            service.contentService.shortsObserve.blockingFirst()
                ?.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                ?.filter { it.id.isNotBlank() && !it.isChannel && !it.isPlaylist }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    suspend fun loadSubscriptions(): Pair<List<VideoCard>, List<FeedSection>> = withContext(Dispatchers.IO) {
        val channels = runCatching {
            service.contentService.subscribedChannelsObserve.blockingFirst()
                ?.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                .orEmpty()
        }.getOrDefault(emptyList())

        val feedSection = runCatching {
            service.contentService.subscriptionsObserve.blockingFirst().toSingleSection("Latest")
        }.getOrNull()

        channels to listOfNotNull(feedSection)
    }

    suspend fun loadHistory(): FeedSection? = withContext(Dispatchers.IO) {
        runCatching {
            service.contentService.historyObserve.blockingFirst().toSingleSection("History")
        }.getOrNull()
    }

    suspend fun loadPlaylists(): List<FeedSection> = withContext(Dispatchers.IO) {
        runCatching {
            service.contentService.playlistRowsObserve.blockingFirst(emptyList()).toFeedSections()
        }.getOrDefault(emptyList())
    }

    suspend fun search(query: String): List<FeedSection> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        service.contentService.getSearchObserve(q).blockingFirst(emptyList()).toFeedSections()
    }

    suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        runCatching {
            service.contentService.getSearchTags(q).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun fetchChannelBanner(channelId: String): String? {
        return try {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(6, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            val body = org.json.JSONObject()
                .put(
                    "context",
                    org.json.JSONObject().put(
                        "client",
                        org.json.JSONObject()
                            .put("clientName", "MWEB")
                            .put("clientVersion", "2.20251015.01.00")
                            .put("hl", "en")
                    )
                )
                .put("browseId", channelId)
            val media = okhttp3.MediaType.Companion.run { "application/json; charset=utf-8".toMediaType() }
            val req = okhttp3.Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/browse?prettyPrint=false")
                .post(okhttp3.RequestBody.Companion.run { body.toString().toRequestBody(media) })
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = resp.body?.string().orEmpty()
                val match = Regex("https://yt3\\.googleusercontent\\.com/[^\"\\\\]+w\\d+[^\"\\\\]*").find(json)
                    ?: Regex("https://lh3\\.googleusercontent\\.com/[^\"\\\\]+").find(json)
                match?.value?.replace("\\u003d", "=")?.replace("\\/", "/")
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun loadChannel(channelId: String, fallbackName: String = "Channel"): ChannelInfo =
        withContext(Dispatchers.IO) {
            coroutineScope {
                val bannerDeferred = async { fetchChannelBanner(channelId) }
                val raw = service.contentService.getChannelObserve(channelId).blockingFirst(emptyList())
                val sections = raw.toFeedSections()
                val avatar = ChannelAvatarCache.get(channelId, fallbackName)
                    ?: ChannelAvatarCache.fetchAvatar(channelId, fallbackName)
                val banner = bannerDeferred.await()
                ChannelInfo(
                    channelId = channelId,
                    name = fallbackName,
                    avatarUrl = avatar,
                    bannerUrl = banner,
                    sections = sections,
                )
            }
        }

    suspend fun loadPlaylistItems(item: MediaItem): List<VideoCard> = withContext(Dispatchers.IO) {
        runCatching {
            service.contentService.getGroup(item)
                ?.mediaItems
                ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                .orEmpty()
        }.getOrDefault(emptyList())
    }

    fun currentPreferredHeight(): Int = preferencesStore.state.value.preferredQualityHeight
    fun currentPreferredCodec(): VideoCodec = preferencesStore.state.value.preferredCodec

    /**
     * Fast stream-only loader (MeeTube-style): calls ONLY getFormatInfo so ExoPlayer starts
     * buffering immediately while metadata, SponsorBlock, suggestions, and top comment load async.
     */
    suspend fun loadVideoStreamFast(videoId: String): VideoDetail? = withContext(Dispatchers.IO) {
        val formatInfo: MediaItemFormatInfo = runCatching {
            service.mediaItemService.getFormatInfo(videoId)
        }.onFailure {
            Log.e("VeloTubeRepo", "getFormatInfo failed for $videoId", it)
        }.getOrNull() ?: return@withContext null

        buildVideoDetail(videoId = videoId, formatInfo = formatInfo, metadata = null, sponsorSegments = emptyList())
    }

    suspend fun loadTopComment(commentsKey: String): CommentData? = withContext(Dispatchers.IO) {
        runCatching {
            service.commentsService.getCommentsObserve(commentsKey).blockingFirst()
                ?.comments?.firstOrNull { !it.isEmpty }
                ?.let { c ->
                    CommentData(
                        id = c.id ?: "top-0",
                        authorName = c.authorName.orEmpty().ifBlank { "User" },
                        authorPhoto = c.authorPhoto,
                        message = c.message.orEmpty(),
                        publishedDate = c.publishedDate,
                        likeCount = c.likeCount,
                        replyCount = c.replyCount,
                        isLiked = c.isLiked,
                        nestedCommentsKey = c.nestedCommentsKey,
                    )
                }
        }.getOrNull()
    }

    suspend fun loadVideoDetail(videoId: String, existingStream: VideoDetail? = null): VideoDetail =
        withContext(Dispatchers.IO) {
            coroutineScope {
            val settings = preferencesStore.state.value
            val metadataDeferred = async {
                runCatching { service.mediaItemService.getMetadata(videoId) }.getOrNull()
            }
            val sponsorDeferred = async {
                if (settings.sponsorBlockEnabled) {
                    val categories = buildSet {
                        add(SponsorSegment.CATEGORY_SPONSOR)
                        add(SponsorSegment.CATEGORY_SELF_PROMO)
                        add(SponsorSegment.CATEGORY_INTERACTION)
                        if (settings.skipIntroOutro) {
                            add(SponsorSegment.CATEGORY_INTRO)
                            add(SponsorSegment.CATEGORY_OUTRO)
                            add(SponsorSegment.CATEGORY_PREVIEW_RECAP)
                        }
                    }
                    runCatching {
                        service.mediaItemService.getSponsorSegments(videoId, categories)
                            ?.map {
                                SponsorSegmentData(
                                    startMs = it.startMs,
                                    endMs = it.endMs,
                                    category = it.category.orEmpty(),
                                    action = it.action.orEmpty(),
                                )
                            }.orEmpty()
                    }.getOrDefault(emptyList())
                } else emptyList()
            }
            val formatInfo = if (existingStream == null) {
                runCatching { service.mediaItemService.getFormatInfo(videoId) }
                    .onFailure { Log.e("VeloTubeRepo", "getFormatInfo failed for $videoId", it) }
                    .getOrNull()
            } else null

            val metadata = metadataDeferred.await()
            val sponsorSegments = sponsorDeferred.await()

            val detail = if (existingStream != null) {
                val suggestions = metadata?.suggestions
                    ?.flatMap { it.mediaItems.orEmpty() }
                    ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
                    ?.filter { it.isValidFeedCard() && it.id != videoId }
                    .orEmpty()
                val chapters = metadata?.chapters?.map {
                    ChapterData(
                        title = it.title.orEmpty(),
                        startMs = it.startTimeMs,
                        thumbnailUrl = it.cardImageUrl,
                    )
                }.orEmpty()
                existingStream.copy(
                    title = metadata?.title?.takeIf { it.isNotBlank() } ?: existingStream.title,
                    author = metadata?.author?.takeIf { it.isNotBlank() } ?: existingStream.author,
                    authorAvatarUrl = metadata?.authorImageUrl ?: existingStream.authorAvatarUrl,
                    channelId = metadata?.channelId ?: existingStream.channelId,
                    subscriberCount = metadata?.subscriberCount,
                    viewCount = metadata?.viewCount ?: existingStream.viewCount,
                    likeCount = metadata?.likeCount,
                    dislikeCount = metadata?.dislikeCount?.takeIf { it.isNotBlank() },
                    publishedDate = metadata?.publishedDate ?: existingStream.publishedDate,
                    description = metadata?.description ?: existingStream.description,
                    isSubscribed = metadata?.isSubscribed == true,
                    likeStatus = metadata?.likeStatus ?: 0,
                    durationMs = (metadata?.durationMs ?: 0L).takeIf { it > 0 } ?: existingStream.durationMs,
                    commentsKey = metadata?.commentsKey,
                    chapters = chapters,
                    suggestions = suggestions,
                    sponsorSegments = sponsorSegments,
                    nextVideo = metadata?.nextVideo?.let { runCatching { it.toVideoCard() }.getOrNull() },
                )
            } else {
                buildVideoDetail(videoId, formatInfo, metadata, sponsorSegments)
            }

            if (!detail.authorAvatarUrl.isNullOrBlank()) {
                ChannelAvatarCache.put(detail.channelId, detail.author, detail.authorAvatarUrl)
            }
            detail
            }
        }

    private fun buildVideoDetail(
        videoId: String,
        formatInfo: MediaItemFormatInfo?,
        metadata: com.liskovsoft.mediaserviceinterfaces.data.MediaItemMetadata?,
        sponsorSegments: List<SponsorSegmentData>,
    ): VideoDetail {
        val settings = preferencesStore.state.value
        val dislikeCount = runCatching {
            metadata?.dislikeCount?.takeIf { it.isNotBlank() }
        }.getOrNull()

        val preferredCodec = settings.preferredCodec
        val preferredHeight = settings.preferredQualityHeight

        fun String.matchesCodec(codec: VideoCodec): Boolean {
            val lower = this.lowercase()
            return when (codec) {
                VideoCodec.H264 -> lower.contains("avc") || lower.contains("mp4")
                VideoCodec.VP9 -> lower.contains("vp9") || lower.contains("vp09")
                VideoCodec.AV1 -> lower.contains("av01") || lower.contains("av1")
                VideoCodec.AUTO -> true
            }
        }

        // Capture SmartTube MPD manifest XML FIRST (MeeTube primary DASH playback path!)
        val hasHighResAdaptive = formatInfo?.adaptiveFormats?.any {
            it.mimeType.orEmpty().startsWith("video/", ignoreCase = true) &&
                (it.height >= 480 || it.qualityLabel.orEmpty().contains(Regex("480|720|1080|1440|2160")))
        } == true
        val mpdXml: String? = if (formatInfo?.containsDashFormats() == true || hasHighResAdaptive) {
            runCatching {
                formatInfo.createMpdStream()?.bufferedReader()?.use { it.readText() }
                    ?.takeIf { it.contains("<MPD") }
            }.getOrNull()
        } else null

        // Pick best audio stream from adaptiveFormats (prefer AAC/mp4a for OMX.qcom hardware stability)
        val bestAudioUrl: String? = formatInfo?.adaptiveFormats
            ?.filter { fmt ->
                !fmt.url.isNullOrBlank() && fmt.mimeType.orEmpty().startsWith("audio/", ignoreCase = true)
            }
            ?.sortedWith(
                compareByDescending<com.liskovsoft.mediaserviceinterfaces.data.MediaFormat> {
                    it.mimeType.orEmpty().contains("mp4a", ignoreCase = true)
                }.thenByDescending {
                    it.bitrate?.toLongOrNull() ?: 0L
                }
            )
            ?.firstOrNull()
            ?.url

        fun parseHeight(fmtHeight: Int, qualityLabel: String?): Int {
            if (fmtHeight > 0) return fmtHeight
            val match = Regex("(\\d{3,4})p").find(qualityLabel.orEmpty())
            return match?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        }

        // Extract adaptive video formats for fallback/display before ExoPlayer parses the MPD
        val adaptiveQualities = buildList {
            formatInfo?.adaptiveFormats?.forEach { fmt ->
                val url = fmt.url ?: return@forEach
                val mime = fmt.mimeType.orEmpty()
                if (!mime.startsWith("video/", ignoreCase = true)) return@forEach
                val h = parseHeight(fmt.height, fmt.qualityLabel)
                if (h <= 0) return@forEach
                val baseLabel = fmt.qualityLabel?.takeIf { it.isNotBlank() } ?: "${h}p"
                val codecTag = when {
                    mime.contains("avc", ignoreCase = true) -> "H.264"
                    mime.contains("vp9", ignoreCase = true) || mime.contains("vp09", ignoreCase = true) -> "VP9"
                    mime.contains("av01", ignoreCase = true) -> "AV1"
                    else -> ""
                }
                val label = if (codecTag.isNotEmpty() && !baseLabel.contains(codecTag, ignoreCase = true)) {
                    "$baseLabel · $codecTag"
                } else baseLabel
                add(
                    StreamQualityOption(
                        label = label,
                        height = h,
                        url = url,
                        audioUrl = bestAudioUrl,
                        mimeType = mime,
                        isDash = true,
                    )
                )
            }
        }

        // Progressive formats (usually 360p MP4 H.264) as universal fallback
        val progressiveQualities = buildList {
            formatInfo?.urlFormats?.forEach { fmt ->
                val url = fmt.url ?: return@forEach
                val h = parseHeight(fmt.height, fmt.qualityLabel).takeIf { it > 0 } ?: 360
                val mime = fmt.mimeType.orEmpty()
                val baseLabel = fmt.qualityLabel?.takeIf { it.isNotBlank() } ?: "${h}p"
                val label = "$baseLabel · MP4"
                add(
                    StreamQualityOption(
                        label = label,
                        height = h,
                        url = url,
                        audioUrl = null,
                        mimeType = mime,
                        isDash = false,
                    )
                )
            }
        }

        val qualities = (adaptiveQualities + progressiveQualities)
            .distinctBy { it.label }
            .sortedWith(
                compareByDescending<StreamQualityOption> { it.mimeType.matchesCodec(preferredCodec) }
                    .thenByDescending { it.height }
            )

        val hlsUrl = formatInfo?.hlsManifestUrl?.takeIf { it.isNotBlank() }
        val dashUrl = formatInfo?.dashManifestUrl?.takeIf { it.isNotBlank() }
        val hasMpdStream = mpdXml != null || formatInfo?.containsDashFormats() == true

        val codecMatches = qualities.filter { it.mimeType.matchesCodec(preferredCodec) }
        val pool = codecMatches.ifEmpty { qualities }
        val chosenOption = pool.firstOrNull { it.height == preferredHeight }
            ?: pool.firstOrNull { it.height <= preferredHeight }
            ?: pool.firstOrNull()

        val suggestions = metadata?.suggestions
            ?.flatMap { it.mediaItems.orEmpty() }
            ?.mapNotNull { runCatching { it.toVideoCard() }.getOrNull() }
            ?.filter { it.isValidFeedCard() && it.id != videoId }
            .orEmpty()

        val chapters = metadata?.chapters?.map {
            ChapterData(
                title = it.title.orEmpty(),
                startMs = it.startTimeMs,
                thumbnailUrl = it.cardImageUrl,
            )
        }.orEmpty()

        return VideoDetail(
            videoId = videoId,
            title = metadata?.title?.takeIf { it.isNotBlank() }
                ?: formatInfo?.title.orEmpty().ifBlank { "Untitled" },
            author = metadata?.author?.takeIf { it.isNotBlank() }
                ?: formatInfo?.author.orEmpty(),
            authorAvatarUrl = metadata?.authorImageUrl,
            channelId = metadata?.channelId ?: formatInfo?.channelId,
            subscriberCount = metadata?.subscriberCount,
            viewCount = metadata?.viewCount ?: formatInfo?.viewCount,
            likeCount = metadata?.likeCount,
            dislikeCount = dislikeCount,
            publishedDate = metadata?.publishedDate ?: formatInfo?.uploadDate,
            description = metadata?.description ?: formatInfo?.description.orEmpty(),
            isSubscribed = metadata?.isSubscribed == true,
            likeStatus = metadata?.likeStatus ?: 0,
            isLive = metadata?.isLive == true || formatInfo?.isLive == true,
            durationMs = (metadata?.durationMs ?: 0L).takeIf { it > 0 }
                ?: formatInfo?.mediaDurationMs ?: 0L,
            commentsKey = metadata?.commentsKey,
            chapters = chapters,
            suggestions = suggestions,
            sponsorSegments = sponsorSegments,
            hlsUrl = hlsUrl,
            dashUrl = dashUrl,
            hasMpdStream = hasMpdStream,
            qualities = qualities,
            defaultStreamUrl = chosenOption?.url ?: hlsUrl ?: dashUrl,
            defaultAudioUrl = chosenOption?.audioUrl,
            mpdXml = mpdXml,
            firstComment = null,
            nextVideo = metadata?.nextVideo?.let { runCatching { it.toVideoCard() }.getOrNull() },
        )
    }

    suspend fun getChannelAvatar(channelId: String): String? = withContext(Dispatchers.IO) {
        ChannelAvatarCache.fetchAvatar(channelId, null)
    }

    suspend fun getQuickStreamUrl(videoId: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val info = service.mediaItemService.getFormatInfo(videoId) ?: return@runCatching null
            val settings = preferencesStore.state.value
            val preferred = settings.preferredQualityHeight
            val codec = settings.preferredCodec
            val allFormats = info.urlFormats
                ?.filter { !it.url.isNullOrBlank() }
                ?.sortedByDescending { it.height }
                .orEmpty()
            val codecFiltered = allFormats.filter { fmt ->
                val m = fmt.mimeType.orEmpty().lowercase()
                when (codec) {
                    VideoCodec.H264 -> m.contains("avc") || m.contains("mp4")
                    VideoCodec.VP9 -> m.contains("vp9") || m.contains("vp09")
                    VideoCodec.AV1 -> m.contains("av01") || m.contains("av1")
                    VideoCodec.AUTO -> true
                }
            }
            val pool = codecFiltered.ifEmpty { allFormats }
            val chosen = pool.firstOrNull { it.height == preferred }?.url
                ?: pool.firstOrNull { it.height <= preferred }?.url
                ?: pool.firstOrNull()?.url
            chosen ?: info.hlsManifestUrl?.takeIf { it.isNotBlank() }
                ?: info.dashManifestUrl?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    suspend fun getComments(key: String): CommentsPage = withContext(Dispatchers.IO) {
        runCatching {
            val group = service.commentsService.getCommentsObserve(key).blockingFirst()
            val list = group?.comments?.filterNot { it.isEmpty }?.mapIndexed { idx, c ->
                CommentData(
                    id = c.id ?: "$idx-${c.authorName}",
                    authorName = c.authorName.orEmpty().ifBlank { "User" },
                    authorPhoto = c.authorPhoto,
                    message = c.message.orEmpty(),
                    publishedDate = c.publishedDate,
                    likeCount = c.likeCount,
                    replyCount = c.replyCount,
                    isLiked = c.isLiked,
                    nestedCommentsKey = c.nestedCommentsKey,
                )
            }.orEmpty()
            CommentsPage(comments = list, nextKey = group?.nextCommentsKey)
        }.getOrDefault(CommentsPage(emptyList(), null))
    }

    suspend fun setLike(videoId: String, like: Boolean, currentlyLiked: Boolean) =
        withContext(Dispatchers.IO) {
            runCatching {
                val item = SimpleMediaItemStub(videoId)
                if (like) {
                    if (currentlyLiked) service.mediaItemService.removeLike(item)
                    else service.mediaItemService.setLike(item)
                } else {
                    service.mediaItemService.setDislike(item)
                }
            }
        }

    suspend fun setSubscribe(channelId: String, subscribe: Boolean) = withContext(Dispatchers.IO) {
        runCatching {
            if (subscribe) service.mediaItemService.subscribe(channelId)
            else service.mediaItemService.unsubscribe(channelId)
        }
    }

    suspend fun reportHistoryPosition(videoId: String, positionSec: Float) =
        withContext(Dispatchers.IO) {
            if (isSignedIn()) {
                runCatching { service.mediaItemService.updateHistoryPosition(videoId, positionSec) }
            }
        }

    // --- Account & SmartTube Device-Code Sign-In ---

    fun isSignedIn(): Boolean = runCatching { service.signInService.isSigned }.getOrDefault(false)

    fun addOnAccountChangeListener(onChange: () -> Unit) {
        runCatching {
            service.signInService.addOnAccountChange { onChange() }
        }
    }

    fun getAccounts(): List<AccountInfo> = runCatching {
        val selected = service.signInService.selectedAccount
        service.signInService.accounts.orEmpty().filterNot { it.isEmpty }.map { acc ->
            AccountInfo(
                id = acc.id,
                name = acc.name.orEmpty().ifBlank { "Google Account" },
                email = acc.email.orEmpty(),
                avatarUrl = acc.avatarImageUrl,
                isSelected = selected != null && selected.id == acc.id,
                rawAccount = acc,
            )
        }
    }.getOrDefault(emptyList())

    fun selectAccount(account: Account) {
        runCatching {
            service.signInService.selectAccount(account)
            service.invalidateCache()
        }
    }

    fun removeAccount(account: Account) {
        runCatching {
            service.signInService.removeAccount(account)
            service.invalidateCache()
        }
    }

    fun signOut() {
        runCatching {
            val selected = service.signInService.selectedAccount
            if (selected != null) {
                service.signInService.removeAccount(selected)
            } else {
                service.signInService.accounts.orEmpty().forEach {
                    service.signInService.removeAccount(it)
                }
            }
            service.invalidateCache()
        }
    }

    fun startDeviceCodeSignIn(
        onCode: (String, String) -> Unit,
        onComplete: () -> Unit,
        onError: (Throwable) -> Unit,
    ): Disposable {
        return service.signInService.signInObserve()
            .subscribeOn(Schedulers.io())
            .retry { attempts, err ->
                attempts <= 2 && err.hasNetworkCause()
            }
            .observeOn(io.reactivex.android.schedulers.AndroidSchedulers.mainThread())
            .subscribe(
                { code -> onCode(code, "https://yt.be/activate") },
                { err -> onError(err) },
                {
                    service.invalidateCache()
                    onComplete()
                },
            )
    }

    private class SimpleMediaItemStub(private val vid: String) : MediaItem {
        override fun getType() = MediaItem.TYPE_VIDEO
        override fun isLive() = false
        override fun isUpcoming() = false
        override fun isShorts() = false
        override fun getPercentWatched() = 0
        override fun getStartTimeSeconds() = 0
        override fun getAuthor() = null
        override fun getFeedbackToken() = null
        override fun getFeedbackToken2() = null
        override fun getFeedbackEndpoint() = null
        override fun getPlaylistId() = null
        override fun getPlaylistIndex() = 0
        override fun getParams() = null
        override fun getReloadPageKey() = null
        override fun hasNewContent() = false
        override fun getId() = vid.hashCode()
        override fun getTitle() = null
        override fun getSecondTitle() = null
        override fun getVideoId() = vid
        override fun getContentType() = null
        override fun getDurationMs() = 0L
        override fun getBadgeText() = null
        override fun getProductionDate() = null
        override fun getPublishedDate() = 0L
        override fun getCardImageUrl() = null
        override fun getBackgroundImageUrl() = null
        override fun getWidth() = 0
        override fun getHeight() = 0
        override fun getChannelId() = null
        override fun getVideoPreviewUrl() = null
        override fun getAudioChannelConfig() = null
        override fun getPurchasePrice() = null
        override fun getRentalPrice() = null
        override fun getRatingStyle() = 0
        override fun getRatingScore() = 0.0
        override fun isMovie() = false
        override fun hasUploads() = false
        override fun getClickTrackingParams() = null
        override fun getSearchQuery() = null
    }
}
