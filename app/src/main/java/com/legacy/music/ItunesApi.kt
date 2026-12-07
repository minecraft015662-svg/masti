package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

@Serializable
private data class ItunesResponse(val results: List<ItunesItem> = emptyList())

@Serializable
private data class ItunesItem(
    val trackId: Long = 0,
    val trackName: String = "",
    val artistName: String = "",
    val collectionName: String = "",
    val artworkUrl100: String = "",
    val previewUrl: String = "",
)

/**
 * Apple's public iTunes Search API (free, no key). It knows the Indian catalogue very well, so it is used to find
 * the RIGHT song, artist and album. Apple only allows 30-second previews, so these tracks are labelled as previews
 * in the UI. Full-length songs still come from Audius.
 */
object ItunesApi {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun search(query: String): List<Track> = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", query)
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("country", "IN")
            .addQueryParameter("limit", "25")
            .build()
        AudiusApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("iTunes HTTP ${r.code}")
            json.decodeFromString<ItunesResponse>(r.body!!.string()).results
                .filter { it.previewUrl.isNotBlank() && it.trackName.isNotBlank() && it.trackId != 0L }
                .map {
                    Track(
                        id = "itn_${it.trackId}",
                        title = it.trackName,
                        artist = it.artistName,
                        image = it.artworkUrl100.replace("100x100", "400x400"),
                        audioUrl = it.previewUrl,
                        downloadUrl = "",
                        downloadAllowed = false,
                        album = it.collectionName,
                    )
                }
        }
    }
}
