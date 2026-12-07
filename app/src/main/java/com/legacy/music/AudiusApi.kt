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
    @SerialName("play_count") val playCount: Long = 0,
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

    private fun norm(s: String): String =
        s.lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    /** Higher = better match: exact title first, then title/artist containing the words, then popularity. */
    private fun score(t: Track, q: String, tokens: List<String>): Double {
        val title = norm(t.title)
        val hay = "$title ${norm(t.artist)}"
        var s = 0.0
        when {
            title == q -> s += 100.0
            title.startsWith(q) -> s += 70.0
            title.contains(q) -> s += 55.0
            hay.contains(q) -> s += 40.0
        }
        val words = hay.split(" ")
        val matched = tokens.count { fuzzyHas(hay, words, it) }
        s += 40.0 * matched / tokens.size
        if (matched == tokens.size) s += 20.0
        return s + kotlin.math.ln(1.0 + t.plays) * 1.5
    }

    private fun edit(a: String, b: String): Int {
        if (a == b) return 0
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    /** A word matches when it is inside the text, or is one or two typos away from a word of the text. */
    private fun fuzzyHas(hay: String, words: List<String>, token: String): Boolean {
        // Whole word, or the start of a word (the last word is often still being typed)
        if (words.any { it == token || it.startsWith(token) }) return true
        // Inside a longer word only for longer tokens, so "pal" does not match "Pallavi" or "Capital"
        if (token.length >= 5 && hay.contains(token)) return true
        if (token.length < 4) return false
        val allowed = if (token.length >= 7) 2 else 1
        return words.any { w -> kotlin.math.abs(w.length - token.length) <= allowed && edit(w, token) <= allowed }
    }

    private fun matchedTokens(t: Track, tokens: List<String>): Int {
        val hay = "${norm(t.title)} ${norm(t.artist)}"
        val words = hay.split(" ")
        return tokens.count { fuzzyHas(hay, words, it) }
    }

    /** Hindi / Punjabi names are spelled in many ways (hasen = haseen), so also try the common spellings. */
    private fun spellings(tokens: List<String>): List<String> {
        val q = tokens.joinToString(" ")
        val out = linkedSetOf<String>()
        listOf("e" to "ee", "a" to "aa", "o" to "oo", "i" to "ee", "u" to "oo", "ee" to "e", "aa" to "a", "oo" to "u")
            .forEach { (from, to) -> if (q.contains(from)) out.add(q.replaceFirst(from, to)) }
        out.remove(q)
        return out.take(4)
    }

    /**
     * Search with our own ranking: songs whose title or artist really match the words come first,
     * and unrelated songs are hidden. Results of "relevant" and "popular" sorting are merged.
     */
    suspend fun search(raw: String): List<Track> = coroutineScope {
        val q = norm(raw)
        val tokens = q.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@coroutineScope emptyList()

        suspend fun run(query: String, sort: String) =
            runCatching { fetch("tracks/search", mapOf("query" to query, "sort_method" to sort, "limit" to "50")) }

        val first = listOf(async { run(raw.trim(), "relevant") }, async { run(raw.trim(), "popular") }).awaitAll()
        if (first.all { it.isFailure }) throw first.first().exceptionOrNull() ?: IllegalStateException("Search failed")
        var pool = first.flatMap { it.getOrDefault(emptyList()) }

        // Few real matches (for example a long query with several song names): search the words separately too
        val strong = pool.count { matchedTokens(it, tokens) == tokens.size }
        if (strong < 8) {
            val parts = (spellings(tokens) + (if (tokens.size > 1) listOf(tokens.take(2).joinToString(" ")) + tokens else emptyList()))
                .distinct().take(6)
            pool = pool + parts.map { p -> async { run(p, "relevant") } }.awaitAll().flatMap { it.getOrDefault(emptyList()) }
        }

        val unique = pool.distinctBy { it.id }
        val distinct = tokens.distinct()

        // 1) Songs whose title/artist contain the typed words in the same order ("pal pal" -> "Pal Pal Dil Ke Paas")
        val phraseHits = unique.filter { " ${norm(it.title)} ${norm(it.artist)} ".contains(" $q ") }
        // 2) Otherwise songs that contain every typed word (whole words, small typos allowed,
        //    the last word may still be half typed)
        val result = phraseHits.ifEmpty { unique.filter { strictCount(it, distinct) == distinct.size } }
        // Nothing real matched: show nothing instead of unrelated songs.
        result.sortedByDescending { score(it, q, tokens) }.take(60)
    }

    /** Number of typed words found in the song. Only the last word may be a beginning of a word ("pal" for "palak"). */
    private fun strictCount(t: Track, tokens: List<String>): Int {
        val words = "${norm(t.title)} ${norm(t.artist)}".split(" ")
        return tokens.withIndex().count { (i, token) ->
            if (token in words) return@count true
            if (i == tokens.lastIndex && words.any { it.startsWith(token) }) return@count true
            if (token.length < 4) return@count false
            val allowed = if (token.length >= 7) 2 else 1
            words.any { w -> kotlin.math.abs(w.length - token.length) <= allowed && edit(w, token) <= allowed }
        }
    }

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
            .apply {
                if ("limit" !in extra) addQueryParameter("limit", "30")
                extra.forEach { (k, v) -> addQueryParameter(k, v) }
            }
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
                        plays = it.playCount,
                    )
                }
        }
    }
}
