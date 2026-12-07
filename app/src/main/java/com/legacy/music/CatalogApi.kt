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
}
