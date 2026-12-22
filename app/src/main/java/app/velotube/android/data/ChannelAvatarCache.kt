package app.velotube.android.data

import android.content.Context
import android.content.SharedPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Fast channel avatar resolver & persistent cache (mirrors MeeTube's ChannelAvatars.java).
 *
 * SmartTube's TV browse feeds do not include channel thumbnails on video cards, so we resolve
 * unknown avatars via an anonymous MWEB channel search (~12 KB, no TV auth headers) keyed by
 * channelId and channelName, and persist them in SharedPreferences across app launches.
 */
object ChannelAvatarCache {
    private const val PREFS_NAME = "velotube_channel_avatars"
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val memory = ConcurrentHashMap<String, String>()
    private val missing = ConcurrentHashMap.newKeySet<String>()
    private val inflight = ConcurrentHashMap.newKeySet<String>()

    @Volatile
    private var prefs: SharedPreferences? = null

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val p = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    prefs = p
                    p.all.forEach { (k, v) ->
                        if (v is String && v.startsWith("http")) {
                            memory[k] = v
                        }
                    }
                }
            }
        }
    }

    private fun idKey(channelId: String): String = "id:$channelId"
    private fun nameKey(channelName: String): String = "name:${channelName.trim().lowercase()}"

    fun get(channelId: String?, channelName: String?): String? {
        if (!channelId.isNullOrBlank()) {
            memory[idKey(channelId)]?.let { return it }
            memory[channelId]?.let { return it }
        }
        if (!channelName.isNullOrBlank()) {
            memory[nameKey(channelName)]?.let { return it }
        }
        return null
    }

    fun put(channelId: String?, channelName: String?, url: String?) {
        if (url.isNullOrBlank()) return
        val normalized = if (url.startsWith("//")) "https:$url" else url
        if (!normalized.startsWith("http")) return
        val editor = prefs?.edit()
        if (!channelId.isNullOrBlank()) {
            val k = idKey(channelId)
            memory[k] = normalized
            memory[channelId] = normalized
            editor?.putString(k, normalized)
            missing.remove(channelId)
        }
        if (!channelName.isNullOrBlank()) {
            val k = nameKey(channelName)
            memory[k] = normalized
            editor?.putString(k, normalized)
            missing.remove(channelName.trim().lowercase())
        }
        editor?.apply()
    }

    /**
     * Blocking lookup (call on Dispatchers.IO). Returns found avatar URL or null.
     * Supports videoId fallback via YouTube oEmbed (MeeTube ChannelAvatars.byVideo pattern).
     */
    fun fetchAvatar(channelId: String?, channelName: String?, videoId: String? = null): String? {
        get(channelId, channelName)?.let { return it }

        val validId = channelId?.takeIf { it.startsWith("UC") }
        val cleanName = channelName?.trim()?.takeIf { it.isNotEmpty() }
        val query = validId ?: cleanName
        val lookupKey = validId ?: cleanName?.lowercase() ?: videoId?.let { "vid:$it" } ?: return null

        if (missing.contains(lookupKey)) return null
        if (!inflight.add(lookupKey)) return null

        return try {
            val found = if (query != null) {
                searchChannelAvatar(query, validId, cleanName)
            } else null

            val resolved = found ?: if (!videoId.isNullOrBlank()) {
                fetchViaOembed(videoId, cleanName)
            } else null

            if (!resolved.isNullOrBlank()) {
                put(validId, cleanName, resolved)
                resolved
            } else {
                missing.add(lookupKey)
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            inflight.remove(lookupKey)
        }
    }

    private fun fetchViaOembed(videoId: String, fallbackName: String?): String? {
        return try {
            val req = Request.Builder()
                .url("https://www.youtube.com/oembed?format=json&url=https://www.youtube.com/watch?v=$videoId")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val json = JSONObject(resp.body?.string().orEmpty())
                val authorUrl = json.optString("author_url", "")
                val authorName = json.optString("author_name", "").ifBlank { fallbackName.orEmpty() }
                val path = android.net.Uri.parse(authorUrl).path.orEmpty()
                when {
                    path.startsWith("/channel/UC") -> {
                        val cid = path.removePrefix("/channel/")
                        searchChannelAvatar(cid, cid, authorName)
                    }
                    path.startsWith("/@") -> {
                        searchChannelAvatar(path.removePrefix("/"), null, authorName.ifBlank { null })
                    }
                    authorName.isNotBlank() -> {
                        searchChannelAvatar(authorName, null, authorName)
                    }
                    else -> null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun searchChannelAvatar(query: String, channelId: String?, name: String?): String? {
        return try {
            val body = JSONObject()
                .put(
                    "context",
                    JSONObject().put(
                        "client",
                        JSONObject()
                            .put("clientName", "MWEB")
                            .put("clientVersion", "2.20251015.01.00")
                            .put("hl", "en")
                    )
                )
                .put("query", query)
                .put("params", "EgIQAg==") // Channels only

            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .post(body.toString().toRequestBody(JSON_MEDIA))
                .build()

            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val text = resp.body?.string().orEmpty()
                if (text.isBlank()) return null
                findChannelAvatar(JSONObject(text), channelId, name)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun findChannelAvatar(node: Any?, channelId: String?, name: String?): String? {
        when (node) {
            is JSONObject -> {
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val value = node.opt(key)
                    if (key.endsWith("hannelRenderer") && value is JSONObject) {
                        avatarIfMatch(value, channelId, name)?.let { return it }
                    } else {
                        findChannelAvatar(value, channelId, name)?.let { return it }
                    }
                }
            }
            is JSONArray -> {
                for (i in 0 until node.length()) {
                    findChannelAvatar(node.opt(i), channelId, name)?.let { return it }
                }
            }
        }
        return null
    }

    private fun avatarIfMatch(channel: JSONObject, channelId: String?, name: String?): String? {
        val match = if (channelId != null) {
            channelId == channel.optString("channelId")
        } else {
            val titleObj = channel.optJSONObject("title")
            val sb = StringBuilder(titleObj?.optString("simpleText", "").orEmpty())
            val runs = titleObj?.optJSONArray("runs")
            if (runs != null) {
                for (i in 0 until runs.length()) {
                    sb.append(runs.optJSONObject(i)?.optString("text", "").orEmpty())
                }
            }
            name != null && sb.toString().trim().equals(name.trim(), ignoreCase = true)
        }
        if (!match) return null

        val thumbs = channel.optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: return null
        if (thumbs.length() == 0) return null
        val url = thumbs.optJSONObject(thumbs.length() - 1)?.optString("url", "").orEmpty()
        return when {
            url.startsWith("//") -> "https:$url".replaceFirst(Regex("=s\\d+-"), "=s176-")
            url.startsWith("http") -> url.replaceFirst(Regex("=s\\d+-"), "=s176-")
            else -> null
        }
    }
}
