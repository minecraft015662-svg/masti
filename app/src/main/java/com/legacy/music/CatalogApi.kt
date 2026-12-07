package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Metadata-only hit from a public storefront catalog. Never used as an audio source. */
data class CatalogHit(val title: String, val artist: String, val album: String, val officialUrl: String = "")

@Serializable
private data class CatalogResponse(val results: List<CatalogSong> = emptyList())

@Serializable
private data class CatalogSong(
    val trackName: String = "",
    val artistName: String = "",
    val collectionName: String = "",
    val trackViewUrl: String = "",
)

/**
 * Public iTunes Search API metadata lookup. No API key, account, subscription, preview URL,
 * or audio data is used. Several storefronts broaden coverage for Indian and international music.
 */
object CatalogApi {
    private val client = AudiusApi.http.newBuilder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val cache = ConcurrentHashMap<String, Pair<Long, List<CatalogHit>>>()
    private const val CACHE_MS = 15 * 60 * 1000L
    private val storefronts = listOf("IN", "US", "GB", "KR", "CA", "AU")

    suspend fun search(raw: String): List<CatalogHit> = withContext(Dispatchers.IO) {
        val term = raw.trim()
        val key = term.lowercase()
        if (key.isBlank() || key.length < 2) return@withContext emptyList()
        cache[key]?.let { (at, value) -> if (System.currentTimeMillis() - at < CACHE_MS) return@withContext value }

        val found = coroutineScope {
            storefronts.map { country -> async {
                runCatching {
                    val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                        .addQueryParameter("term", term)
                        .addQueryParameter("country", country)
                        .addQueryParameter("media", "music")
                        .addQueryParameter("entity", "song")
                        .addQueryParameter("limit", "35")
                        .build()
                    client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                        if (!r.isSuccessful) error("Catalog HTTP ${r.code}")
                        json.decodeFromString<CatalogResponse>(r.body?.string().orEmpty()).results
                            .filter { it.trackName.isNotBlank() && it.artistName.isNotBlank() }
                            .map { CatalogHit(it.trackName, it.artistName, it.collectionName, it.trackViewUrl) }
                    }
                }.getOrDefault(emptyList())
            } }.awaitAll().flatten()
        }
        val unique = found.distinctBy { normalize(it.title) + "|" + normalize(it.artist) }
            .sortedByDescending { hit -> relevance(hit, term) }
            .take(80)
        if (cache.size > 250) cache.clear()
        cache[key] = System.currentTimeMillis() to unique
        unique
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase()
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ")
        .replace(Regex("\\s+"), " ").trim()

    private fun relevance(hit: CatalogHit, query: String): Int {
        val q = normalize(query)
        val title = normalize(hit.title)
        val artist = normalize(hit.artist)
        return when {
            title == q -> 100
            "$title $artist" == q || "$artist $title" == q -> 95
            title.startsWith(q) -> 85
            title.contains(q) -> 75
            artist == q -> 65
            "$title $artist".contains(q) || "$artist $title".contains(q) -> 55
            else -> 0
        }
    }
}
