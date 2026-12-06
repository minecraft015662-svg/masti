package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

@Serializable
private data class LrcItem(
    val trackName: String = "",
    val artistName: String = "",
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
)

/** One line of lyrics. timeMs = -1 when the lyrics are not time-synced. */
data class LyricLine(val timeMs: Long, val text: String)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean)

/** Free lyrics from lrclib.net (no API key). Synced lyrics highlight in time with the music. */
object LyricsApi {
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val cache = HashMap<String, Lyrics?>()

    suspend fun get(title: String, artist: String): Lyrics? = withContext(Dispatchers.IO) {
        val key = "$title|$artist"
        if (cache.containsKey(key)) return@withContext cache[key]
        val result = runCatching { fetch(title, artist) }.getOrNull()
        cache[key] = result
        result
    }

    private fun clean(s: String): String =
        s.replace(Regex("\\(.*?\\)|\\[.*?]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun fetch(title: String, artist: String): Lyrics? {
        val queries = listOf(clean(title) to clean(artist), clean(title) to "")
        for ((t, a) in queries) {
            val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", t)
                .apply { if (a.isNotBlank()) addQueryParameter("artist_name", a) }
                .build()
            val body = AudiusApi.http.newCall(Request.Builder().url(url).header("User-Agent", "NovaMusic/1.0").build())
                .execute().use { r -> if (r.isSuccessful) r.body?.string() else null } ?: continue
            val items = json.decodeFromString<List<LrcItem>>(body)
            val hit = items.firstOrNull { !it.syncedLyrics.isNullOrBlank() }
                ?: items.firstOrNull { !it.plainLyrics.isNullOrBlank() }
                ?: continue
            hit.syncedLyrics?.takeIf { it.isNotBlank() }?.let { parseSynced(it) }?.let { if (it.isNotEmpty()) return Lyrics(it, true) }
            hit.plainLyrics?.takeIf { it.isNotBlank() }?.let { txt ->
                return Lyrics(txt.lines().map { LyricLine(-1, it.trim()) }, false)
            }
        }
        return null
    }

    private val stamp = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")

    private fun parseSynced(raw: String): List<LyricLine> {
        val out = ArrayList<LyricLine>()
        for (line in raw.lines()) {
            val m = stamp.find(line) ?: continue
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val frac = m.groupValues[3]
            val ms = when {
                frac.isEmpty() -> 0L
                frac.length == 1 -> frac.toLong() * 100
                frac.length == 2 -> frac.toLong() * 10
                else -> frac.take(3).toLong()
            }
            val text = line.substring(m.range.last + 1).trim()
            out.add(LyricLine(min * 60_000 + sec * 1000 + ms, text))
        }
        return out.sortedBy { it.timeMs }
    }
}
