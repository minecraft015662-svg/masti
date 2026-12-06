package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

@Serializable
private data class ISong(
    val trackId: Long = 0,
    val trackName: String = "",
    val artistName: String = "",
    val artworkUrl100: String = "",
    val previewUrl: String? = null,
)

@Serializable
private data class IResp(val results: List<ISong> = emptyList())

/**
 * Apple iTunes Search API (India store). Free, official, koi key nahi.
 * Ye sirf 30 second ke preview deta hai (poore gaane ka license nahi hai), isliye download band hai.
 */
object ItunesApi {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    suspend fun search(term: String, limit: Int = 25): List<Track> = withContext(Dispatchers.IO) {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("country", "IN")
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", limit.toString())
            .build()
        JamendoApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) error("iTunes HTTP ${r.code}")
            json.decodeFromString<IResp>(r.body!!.string()).results
                .filter { !it.previewUrl.isNullOrBlank() }
                .map {
                    Track(
                        id = "it_${it.trackId}",
                        title = it.trackName,
                        artist = "${it.artistName} • 30s preview",
                        image = it.artworkUrl100.replace("100x100bb", "400x400bb"),
                        audioUrl = it.previewUrl ?: "",
                        downloadUrl = "",
                        downloadAllowed = false,
                    )
                }
        }
    }
}
