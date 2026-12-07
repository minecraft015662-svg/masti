package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** One song of the official Indian catalog. Only used to understand what the user typed, never played. */
data class CatalogHit(val title: String, val artist: String, val album: String)

@Serializable
private data class CatalogResponse(val results: List<CatalogSong> = emptyList())

@Serializable
private data class CatalogSong(
    val trackName: String = "",
    val artistName: String = "",
    val collectionName: String = "",
)

/**
 * Metadata-only lookup (the public iTunes Search API, Indian storefront, no key needed).
 *
 * Audius is an independent-artist platform and does not carry most label songs, so the search first asks
 * this catalog what the typed words really mean ("295" -> "295 - Sidhu Moose Wala", "Heeriye" ->
 * "Heeriye - Arijit Singh"). The exact title + artist is then searched on Audius and used to rank the
 * results. No preview/audio URL is ever read from here, so the app stays full-length only.
 */
@Serializable
private data class YtResponse(val items: List<YtItem> = emptyList())

@Serializable
private data class YtItem(val snippet: YtSnippet = YtSnippet())

@Serializable
private data class YtSnippet(val title: String = "", val channelTitle: String = "")

object CatalogApi {
    private val client = AudiusApi.http.newBuilder()
        .callTimeout(4, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val cache = ConcurrentHashMap<String, List<CatalogHit>>()

    suspend fun search(raw: String): List<CatalogHit> = withContext(Dispatchers.IO) {
        val term = raw.trim().lowercase()
        if (term.isBlank()) return@withContext emptyList()
        cache[term]?.let { return@withContext it }
        runCatching {
            val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("term", term)
                .addQueryParameter("country", "IN")
                .addQueryParameter("media", "music")
                .addQueryParameter("entity", "song")
                .addQueryParameter("limit", "20")
                .build()
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) error("Catalog HTTP ${r.code}")
                json.decodeFromString<CatalogResponse>(r.body!!.string()).results
                    .filter { it.trackName.isNotBlank() && it.artistName.isNotBlank() }
                    .map { CatalogHit(it.trackName, it.artistName, it.collectionName) }
            }
        }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) { if (cache.size > 80) cache.clear(); cache[term] = it } }
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">")

    /**
     * Song names from YouTube search (metadata only, nothing is played). Used when the catalog does not know
     * the song, which is common for new Punjabi / independent releases. Costs 100 quota units per search,
     * so results are cached and it is only called when needed.
     */
    suspend fun searchYoutube(raw: String): List<CatalogHit> = withContext(Dispatchers.IO) {
        val key = YoutubeConfig.API_KEY
        val term = raw.trim().lowercase()
        if (key.isBlank() || term.length < 2) return@withContext emptyList()
        cache["yt:$term"]?.let { return@withContext it }
        runCatching {
            val url = "https://www.googleapis.com/youtube/v3/search".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet")
                .addQueryParameter("q", term)
                .addQueryParameter("type", "video")
                .addQueryParameter("videoCategoryId", "10")
                .addQueryParameter("regionCode", "IN")
                .addQueryParameter("maxResults", "10")
                .addQueryParameter("key", key)
                .build()
            client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) error("YouTube HTTP ${r.code}")
                json.decodeFromString<YtResponse>(r.body!!.string()).items.mapNotNull { toHit(it.snippet) }
            }
        }.getOrDefault(emptyList()).also { if (it.isNotEmpty()) { if (cache.size > 80) cache.clear(); cache["yt:$term"] = it } }
    }

    /** "295 (Official Audio) | Sidhu Moose Wala | The Kidd" -> 295 / Sidhu Moose Wala. "Artist - Song" works too. */
    private fun toHit(sn: YtSnippet): CatalogHit? {
        val clean = unescape(sn.title).replace(Regex("\\(.*?\\)|\\[.*?\\]"), " ").replace(Regex("\\s+"), " ").trim()
        val channel = unescape(sn.channelTitle).removeSuffix(" - Topic").trim()
        val bar = clean.split("|").map { it.trim() }.filter { it.isNotEmpty() }
        val dash = clean.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        val (title, artist) = when {
            bar.size >= 2 -> bar[0] to bar[1]
            dash.size >= 2 -> dash[1] to dash[0]
            else -> clean to channel
        }
        if (title.isBlank() || artist.isBlank()) return null
        return CatalogHit(title, artist, "")
    }

    /** What is trending on YouTube Music in India right now (1 quota unit). Names only, nothing is played. */
    suspend fun youtubeChart(): List<CatalogHit> = withContext(Dispatchers.IO) {
        val key = YoutubeConfig.API_KEY
        if (key.isBlank()) return@withContext emptyList()
        fun load(withCategory: Boolean): List<CatalogHit> {
            val url = "https://www.googleapis.com/youtube/v3/videos".toHttpUrl().newBuilder()
                .addQueryParameter("part", "snippet")
                .addQueryParameter("chart", "mostPopular")
                .addQueryParameter("regionCode", "IN")
                .apply { if (withCategory) addQueryParameter("videoCategoryId", "10") }
                .addQueryParameter("maxResults", "50")
                .addQueryParameter("key", key)
                .build()
            return client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) error("YouTube HTTP ${r.code}")
                json.decodeFromString<YtResponse>(r.body!!.string()).items.mapNotNull { toHit(it.snippet) }
            }
        }
        runCatching { load(true) }.getOrDefault(emptyList()).ifEmpty { runCatching { load(false) }.getOrDefault(emptyList()) }
    }
}
