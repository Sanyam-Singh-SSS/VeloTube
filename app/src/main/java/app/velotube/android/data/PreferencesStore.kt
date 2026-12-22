package app.velotube.android.data

import android.content.Context
import android.content.SharedPreferences
import app.velotube.android.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class VideoCodec(val label: String, val shortLabel: String) {
    H264("H.264 (AVC)", "H.264"),
    VP9("VP9", "VP9"),
    AV1("AV1", "AV1"),
    AUTO("Auto", "Auto"),
}

enum class HomeFeedSource(val label: String, val description: String) {
    WEB("YouTube Web", "Use recommendations from youtube.com (default)"),
    TV("YouTube TV", "Use recommendations from YouTube on TV"),
}

data class SettingsState(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val amoledDark: Boolean = true,
    val dynamicColor: Boolean = true,
    val sponsorBlockEnabled: Boolean = true,
    val skipIntroOutro: Boolean = true,
    val deArrowEnabled: Boolean = true,
    val backgroundPlayback: Boolean = true,
    val autoPip: Boolean = false,
    val preferredQualityHeight: Int = 720,
    val preferredCodec: VideoCodec = VideoCodec.H264,
    val homeFeedSource: HomeFeedSource = HomeFeedSource.WEB,
    val autoplayNext: Boolean = true,
    val showShortsTab: Boolean = true,
)

class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("velotube_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private fun load(): SettingsState {
        val themeStr = prefs.getString("theme_mode", ThemeMode.DARK.name) ?: ThemeMode.DARK.name
        val themeMode = runCatching { ThemeMode.valueOf(themeStr) }.getOrDefault(ThemeMode.DARK)
        val codecStr = prefs.getString("preferred_codec", VideoCodec.H264.name) ?: VideoCodec.H264.name
        val codec = runCatching { VideoCodec.valueOf(codecStr) }.getOrDefault(VideoCodec.H264)
        val srcStr = prefs.getString("home_feed_source", HomeFeedSource.WEB.name) ?: HomeFeedSource.WEB.name
        val homeSrc = runCatching { HomeFeedSource.valueOf(srcStr) }.getOrDefault(HomeFeedSource.WEB)
        return SettingsState(
            themeMode = themeMode,
            amoledDark = prefs.getBoolean("amoled_dark", true),
            dynamicColor = prefs.getBoolean("dynamic_color", true),
            sponsorBlockEnabled = prefs.getBoolean("sponsor_block", true),
            skipIntroOutro = prefs.getBoolean("skip_intro_outro", true),
            deArrowEnabled = prefs.getBoolean("dearrow", true),
            backgroundPlayback = prefs.getBoolean("background_playback", true),
            autoPip = prefs.getBoolean("auto_pip", false),
            preferredQualityHeight = prefs.getInt("preferred_quality", 720),
            preferredCodec = codec,
            homeFeedSource = homeSrc,
            autoplayNext = prefs.getBoolean("autoplay_next", true),
            showShortsTab = prefs.getBoolean("show_shorts_tab", true),
        )
    }

    fun update(transform: (SettingsState) -> SettingsState) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putString("theme_mode", next.themeMode.name)
            .putBoolean("amoled_dark", next.amoledDark)
            .putBoolean("dynamic_color", next.dynamicColor)
            .putBoolean("sponsor_block", next.sponsorBlockEnabled)
            .putBoolean("skip_intro_outro", next.skipIntroOutro)
            .putBoolean("dearrow", next.deArrowEnabled)
            .putBoolean("background_playback", next.backgroundPlayback)
            .putBoolean("auto_pip", next.autoPip)
            .putInt("preferred_quality", next.preferredQualityHeight)
            .putString("preferred_codec", next.preferredCodec.name)
            .putString("home_feed_source", next.homeFeedSource.name)
            .putBoolean("autoplay_next", next.autoplayNext)
            .putBoolean("show_shorts_tab", next.showShortsTab)
            .apply()
    }
}
