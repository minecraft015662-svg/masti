package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/** Jamendo: free, legal full-length streams (independent artists, Creative Commons). */
object JamendoApi {
    private val cache = ConcurrentHashMap<String, List<Track>>()
    private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull.orEmpty()

    suspend fun search(query: String, limit: Int = 30): List<Track> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty() || JamendoConfig.CLIENT_ID.startsWith("PASTE")) return@withContext emptyList()
        cache[q.lowercase()]?.let { return@withContext it }
        val url = "https://api.jamendo.com/v3.0/tracks/".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", JamendoConfig.CLIENT_ID)
            .addQueryParameter("format", "json")
            .addQueryParameter("limit", limit.toString())
            .addQueryParameter("search", q)
            .addQueryParameter("audioformat", "mp32")
            .addQueryParameter("imagesize", "300")
            .addQueryParameter("order", "popularity_total")
            .build()
        val tracks = AudiusApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "Jamendo HTTP ${r.code}" }
            val results = Json.parseToJsonElement(r.body!!.string()).jsonObject["results"] as? JsonArray ?: JsonArray(emptyList())
            results.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val audio = o.s("audio")
                if (audio.isBlank() || !audio.startsWith("https://")) return@mapNotNull null
                // Title must match the query: an artist-name hit (e.g. "Pal Zoltan") is not the song
                if (SongMatcher.scoreQueryTitle(q, o.s("name")) < 55) return@mapNotNull null
                Track(
                    id = "jamendo_${o.s("id")}",
                    title = o.s("name"),
                    artist = o.s("artist_name"),
                    image = o.s("image").ifBlank { o.s("album_image") },
                    audioUrl = audio,
                    album = o.s("album_name"),
                    duration = o.s("duration").toIntOrNull() ?: 0,
                    providerId = "jamendo",
                    attribution = "Jamendo",
                    attributionUrl = o.s("shareurl"),
                    providerTermsUrl = "https://www.jamendo.com/legal/terms-of-use",
                    licenseNotice = "Streamed via the Jamendo API.",
                    providerLicense = o.s("license_ccurl"),
                    playbackStatus = TrackPlaybackStatus.PLAYABLE.name,
                )
            }
        }
        if (tracks.isNotEmpty()) cache[q.lowercase()] = tracks
        tracks
    }
}
