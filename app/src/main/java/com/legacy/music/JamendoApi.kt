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

@Serializable
private data class AResponse(val data: List<ATrack> = emptyList())

@Serializable
private data class AUser(val name: String = "")

@Serializable
private data class AArtwork(
    @SerialName("150x150") val small: String? = null,
    @SerialName("480x480") val medium: String? = null,
    @SerialName("1000x1000") val large: String? = null,
)

@Serializable
private data class ATrack(
    val id: String,
    val title: String = "",
    val user: AUser = AUser(),
    val artwork: AArtwork? = null,
    @SerialName("is_streamable") val isStreamable: Boolean = true,
)

/**
 * Free music source: Audius (koi API key / client id nahi chahiye).
 * Naam JamendoApi isliye rakha hai taaki baaki code me kuch change na karna pade.
 */
object JamendoApi {
    val http = OkHttpClient()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private const val BASE = "https://api.audius.co/v1"
    private const val APP = "NovaMusic"

    suspend fun popular(): List<Track> = fetch("tracks/trending", mapOf("time" to "week"))

    /** India feed: Hindi, Punjabi, Bollywood, Desi hip hop... sab ka mix. */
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
    suspend fun search(q: String): List<Track> = fetch("tracks/search", mapOf("query" to q))

    private suspend fun fetch(path: String, extra: Map<String, String>): List<Track> =
        withContext(Dispatchers.IO) {
            val url = "$BASE/$path".toHttpUrl().newBuilder()
                .addQueryParameter("app_name", APP)
                .addQueryParameter("limit", "30")
                .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
                .build()
            http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) error("Audius HTTP ${r.code}")
                json.decodeFromString<AResponse>(r.body!!.string()).data
                    .filter { it.isStreamable }
                    .map {
                        val stream = "$BASE/tracks/${it.id}/stream?app_name=$APP"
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
