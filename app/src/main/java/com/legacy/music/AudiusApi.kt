package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
private data class AudiusResponse(val data: List<AudiusTrack> = emptyList())

@Serializable
private data class AudiusHosts(val data: List<String> = emptyList())

@Serializable
private data class AudiusUser(val name: String = "")

@Serializable
private data class AudiusArtwork(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null,
)

@Serializable
private data class AudiusTrack(
    val id: String,
    val title: String = "",
    val user: AudiusUser = AudiusUser(),
    val artwork: AudiusArtwork? = null,
    @SerialName("is_streamable") val isStreamable: Boolean = true,
)

/**
 * Music source: Audius. Every track is streamed in FULL length (no 30-second previews),
 * no API key is needed and there are no ads.
 *
 * If the main host is down, the client automatically discovers and switches to another Audius node.
 */
object AudiusApi {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private const val APP = "NovaMusic"
    private const val DEFAULT_HOST = "https://api.audius.co"

    @Volatile
    private var host: String = DEFAULT_HOST

    /** Full-length stream URL for a track id. */
    fun streamUrl(id: String): String = "$host/v1/tracks/$id/stream?app_name=$APP"

    suspend fun trending(time: String = "week"): List<Track> =
        fetch("tracks/trending", mapOf("time" to time))

    suspend fun search(q: String): List<Track> =
        fetch("tracks/search", mapOf("query" to q))

    /** Indian feed: a mix of Hindi, Punjabi, Bollywood, desi hip hop and more. */
    suspend fun india(): List<Track> = coroutineScope {
        val queries = listOf("hindi", "punjabi", "bollywood", "desi hip hop", "bhojpuri", "tamil", "telugu")
        val lists = queries.map { q ->
            async {
                runCatching { fetch("tracks/search", mapOf("query" to q, "sort_method" to "popular")) }
                    .getOrDefault(emptyList())
            }
        }.awaitAll()
        val out = ArrayList<Track>()
        var i = 0
        while (out.size < 40 && lists.any { i < it.size }) {
            lists.forEach { l -> l.getOrNull(i)?.let { out.add(it) } }
            i++
        }
        out.distinctBy { it.id }
    }

    // Short memory cache: the same list is not downloaded again for 5 minutes (faster Home and Search)
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Track>>>()
    private const val CACHE_MS = 5 * 60 * 1000L

    private suspend fun fetch(path: String, extra: Map<String, String>): List<Track> {
        val key = path + extra.toSortedMap().toString()
        cache[key]?.let { (time, list) -> if (System.currentTimeMillis() - time < CACHE_MS && list.isNotEmpty()) return list }
        val fresh = fetchNetwork(path, extra)
        if (fresh.isNotEmpty()) {
            if (cache.size > 60) cache.clear()
            cache[key] = System.currentTimeMillis() to fresh
        }
        return fresh
    }

    private suspend fun fetchNetwork(path: String, extra: Map<String, String>): List<Track> =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null

            // 1) the host that worked last time, then the default host
            for (h in listOf(host, DEFAULT_HOST).distinct()) {
                try {
                    val r = request(h, path, extra)
                    host = h
                    return@withContext r
                } catch (e: Exception) {
                    lastError = e
                }
            }
            // 2) discover other nodes and try a few of them
            val nodes = runCatching { discoverHosts() }.getOrDefault(emptyList())
            for (h in nodes.shuffled().take(3)) {
                try {
                    val r = request(h, path, extra)
                    host = h
                    return@withContext r
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IllegalStateException("Audius is unreachable")
        }

    private fun discoverHosts(): List<String> {
        http.newCall(Request.Builder().url(DEFAULT_HOST).build()).execute().use { r ->
            if (!r.isSuccessful) return emptyList()
            return json.decodeFromString<AudiusHosts>(r.body!!.string()).data
        }
    }

    private fun request(h: String, path: String, extra: Map<String, String>): List<Track> {
        val url = "$h/v1/$path".toHttpUrl().newBuilder()
            .addQueryParameter("app_name", APP)
            .addQueryParameter("limit", "30")
            .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("Audius HTTP ${r.code}")
            return json.decodeFromString<AudiusResponse>(r.body!!.string()).data
                .filter { it.isStreamable }
                .map {
                    val stream = "$h/v1/tracks/${it.id}/stream?app_name=$APP"
                    Track(
                        id = it.id,
                        title = it.title,
                        artist = it.user.name,
                        image = it.artwork?.medium ?: it.artwork?.small ?: it.artwork?.large ?: "",
                        audioUrl = stream,
                        downloadUrl = stream,
                        downloadAllowed = true,
                    )
                }
        }
    }
}
