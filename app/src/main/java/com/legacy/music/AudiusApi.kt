package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

@Serializable
private data class AudiusResponse(val data: List<AudiusTrack> = emptyList())

@Serializable
private data class AudiusHosts(val data: List<String> = emptyList())

@Serializable
private data class AudiusUser(val name: String = "", val location: String? = null)

@Serializable
private data class AudiusUsersResponse(val data: List<AudiusArtist> = emptyList())

@Serializable
private data class AudiusPlaylistsResponse(val data: List<AudiusPlaylist> = emptyList())

@Serializable
private data class AudiusArtist(
    val name: String = "",
    val handle: String = "",
    @SerialName("profile_picture") val picture: AudiusArtwork? = null,
    @SerialName("follower_count") val followers: Long = 0,
    @SerialName("track_count") val trackCount: Long = 0,
)

@Serializable
private data class AudiusPlaylist(
    val id: String = "",
    @SerialName("playlist_name") val name: String = "",
    val artwork: AudiusArtwork? = null,
    val user: AudiusUser = AudiusUser(),
    @SerialName("is_album") val isAlbum: Boolean = false,
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("total_play_count") val plays: Long = 0,
)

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
    // Audius API versions have represented this flag as either a JSON boolean or a string.
    @SerialName("is_streamable") val isStreamable: JsonElement? = null,
    @SerialName("is_stream_gated") val isStreamGated: Boolean = false,
    @SerialName("is_unlisted") val isUnlisted: Boolean = false,
    @SerialName("allowed_api_keys") val allowedApiKeys: List<String> = emptyList(),
    @SerialName("access_authorities") val accessAuthorities: List<String> = emptyList(),
    @SerialName("stream_conditions") val streamConditions: JsonElement? = null,
    @SerialName("is_downloadable") val isDownloadable: Boolean = false,
    @SerialName("remix_of") val remixOf: JsonElement? = null,
    val license: String? = null,
    val permalink: String = "",
    @SerialName("play_count") val playCount: Long = 0,
    val genre: String? = null,
    val tags: String? = null,
    val duration: Int = 0,
    @SerialName("release_date") val releaseDate: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
)

/**
 * Music source: Audius. Every track is streamed in FULL length (no 30-second previews),
 * no API key is needed and there are no ads.
 *
 * If the main host is down, the client automatically discovers and switches to another Audius node.
 */
object AudiusApi {
    private fun JsonElement?.isExplicitTrue(): Boolean {
        val primitive = this as? JsonPrimitive ?: return false
        return primitive.booleanOrNull ?: primitive.content.equals("true", ignoreCase = true)
    }

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private const val APP = "NovaMusic"
    private const val DEFAULT_HOST = "https://api.audius.co"
    private const val HOST_CACHE_MS = 10 * 60 * 1000L

    // This cache stores only a list of discovered nodes. No request changes a global active host.
    @Volatile private var discoveredCache: Pair<Long, List<String>> = 0L to emptyList()

    private fun streamUrl(hostForThisTrack: String, id: String): String =
        "$hostForThisTrack/v1/tracks/$id/stream?app_name=$APP"

    /** Resolve a new, verified stream URL for a failed queue item using independent Audius nodes. */
    suspend fun resolveAlternativeStream(track: Track, failedUrl: String): String? = withContext(Dispatchers.IO) {
        if (!track.id.matches(Regex("[A-Za-z0-9_-]+"))) return@withContext null
        val client = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
        for (node in candidateHosts()) {
            val candidate = streamUrl(node, track.id)
            if (candidate == failedUrl) continue
            try {
                val request = Request.Builder().url(candidate).header("Range", "bytes=0-0").get().build()
                client.newCall(request).execute().use { response ->
                    // Audius may answer 200 or 206; auth/gate and missing-track errors are never treated as playable.
                    if (response.isSuccessful && (response.code == 200 || response.code == 206)) return@withContext candidate
                }
            } catch (_: Exception) { /* try the next official node */ }
        }
        null
    }

    /** Probe a public stream with a one-byte range request before starting playback. */
    suspend fun resolvePlayableStream(track: Track): String? = withContext(Dispatchers.IO) {
        if (track.providerId != "audius" || !track.id.matches(Regex("[A-Za-z0-9_-]+"))) return@withContext null
        val preferred = track.audioUrl.takeIf { it.startsWith("https://") }
        val candidates = (listOfNotNull(preferred) + candidateHosts().map { streamUrl(it, track.id) }).distinct()
        val probeClient = http.newBuilder().callTimeout(12, TimeUnit.SECONDS).build()
        for (url in candidates) {
            try {
                val req = Request.Builder().url(url).header("Range", "bytes=0-0").get().build()
                probeClient.newCall(req).execute().use { response ->
                    if (response.isSuccessful && (response.code == 200 || response.code == 206)) return@withContext url
                }
            } catch (_: Exception) { /* try next official Audius node */ }
        }
        null
    }

    suspend fun trending(time: String = "week"): List<Track> =
        fetch("tracks/trending", mapOf("time" to time))

    // ---------- Text helpers: Hindi / Punjabi script, spelling variants ----------

    private val indicRange = Regex("[\\u0900-\\u0A7F]")

    private val devaCons = arrayOf(
        "k", "kh", "g", "gh", "ng", "ch", "chh", "j", "jh", "ny", "t", "th", "d", "dh", "n", "t", "th", "d", "dh", "n", "n",
        "p", "ph", "b", "bh", "m", "y", "r", "r", "l", "l", "l", "v", "sh", "sh", "s", "h",
    ) // U+0915..U+0939
    private val devaNukta = arrayOf("q", "kh", "g", "j", "d", "dh", "f", "y") // U+0958..U+095F

    private fun devaVowel(c: Int): String = when (c) {
        0x0904, 0x0905, 0x0906 -> "a"
        0x0907, 0x0908 -> "i"
        0x0909, 0x090A -> "u"
        0x090B -> "ri"
        0x090D, 0x090E, 0x090F -> "e"
        0x0910 -> "ai"
        0x0911, 0x0912, 0x0913 -> "o"
        0x0914 -> "au"
        else -> ""
    }

    private fun devaMatra(c: Int): String = when (c) {
        0x093E -> "a"
        0x093F, 0x0940 -> "i"
        0x0941, 0x0942 -> "u"
        0x0943 -> "ri"
        0x0945, 0x0946, 0x0947 -> "e"
        0x0948 -> "ai"
        0x0949, 0x094A, 0x094B -> "o"
        0x094C -> "au"
        else -> ""
    }

    /** Devanagari (Hindi) and Gurmukhi (Punjabi) to Latin letters, so "पल पल" finds "Pal Pal". Other text is unchanged. */
    private fun translit(s: String): String {
        if (!indicRange.containsMatchIn(s)) return s
        // Gurmukhi (U+0A00..) has the same layout as Devanagari (U+0900..): shift it down
        fun ch(k: Int): Int {
            if (k >= s.length) return -1
            val c = s[k].code
            return if (c in 0x0A00..0x0A7F) c - 0x100 else c
        }
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = ch(i)
            if (c in 0x0915..0x0939 || c in 0x0958..0x095F) {
                sb.append(if (c <= 0x0939) devaCons[c - 0x0915] else devaNukta[c - 0x0958])
                var j = i + 1
                if (ch(j) == 0x093C) j++ // nukta
                val n = ch(j)
                when {
                    n == 0x094D -> j++ // virama: no vowel
                    n in 0x093E..0x094C -> {} // a vowel sign follows
                    n in 0x0900..0x097F -> sb.append('a') // inside the word the consonant carries "a"
                    // end of the word: the last "a" is not spoken (पल = pal)
                }
                i = j
            } else {
                when {
                    c in 0x0904..0x0914 -> sb.append(devaVowel(c))
                    c in 0x093E..0x094C -> sb.append(devaMatra(c))
                    c == 0x0901 || c == 0x0902 -> sb.append('n')
                    c == 0x0903 -> sb.append('h')
                    c in 0x0966..0x096F -> sb.append(('0'.code + (c - 0x0966)).toChar())
                    c in 0x0900..0x097F -> {} // other signs are skipped
                    else -> sb.append(s[i])
                }
                i++
            }
        }
        return sb.toString()
    }

    private fun norm(s: String): String =
        translit(s).lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    /**
     * Sound-alike key: "haseen" / "hasin" / "haseeen", "heeriye" / "hiriye", "vailly" / "valley" end up (nearly)
     * the same, so different spellings of Hindi / Punjabi words still match.
     */
    private fun phon(w: String): String {
        var x = w.lowercase()
        x = x.replace("ph", "f").replace("w", "v").replace("z", "j").replace("q", "k").replace("x", "ks")
            .replace("ee", "i").replace("ii", "i").replace("ea", "i").replace("oo", "u").replace("uu", "u")
            .replace("aa", "a").replace("ey", "i").replace("ay", "ai")
        x = Regex("(?<=[aeiou])h").replace(x, "") // kahani = kani
        x = x.replace("e", "i").replace("y", "i")
        return Regex("(.)\\1+").replace(x, "$1") // ll -> l, mm -> m
    }

    private fun phonWords(s: String): String = s.split(" ").filter { it.isNotEmpty() }.joinToString(" ") { phon(it) }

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

    /** A word matches when it is inside the text, sounds the same, or is one or two typos away from a word of the text. */
    private fun fuzzyHas(hay: String, words: List<String>, token: String): Boolean {
        if (words.any { it == token || it.startsWith(token) }) return true
        // Inside a longer word only for longer tokens, so "pal" does not match "Pallavi" or "Capital"
        if (token.length >= 5 && hay.contains(token)) return true
        val pt = phon(token)
        if (words.any { phon(it) == pt }) return true
        if (token.length < 4) return false
        val allowed = if (token.length >= 7) 2 else 1
        return words.any { w ->
            (kotlin.math.abs(w.length - token.length) <= allowed && edit(w, token) <= allowed) ||
                (pt.length >= 4 && edit(phon(w), pt) <= 1)
        }
    }

    private fun matchedTokens(t: Track, tokens: List<String>): Int {
        val hay = "${norm(t.title)} ${norm(t.artist)}"
        val words = hay.split(" ")
        return tokens.count { fuzzyHas(hay, words, it) }
    }

    /**
     * True when every typed word is found in the text. Each typed word uses up one word of the text, so
     * "pal pal" needs two words (it is no longer shrunk to a single "pal" that matches "Palak" or "Pallavi").
     * Only the last typed word may be the beginning of a word (still being typed); small typos and other
     * spellings of the same sound are allowed.
     */
    private fun matchesAll(text: String, tokens: List<String>): Boolean {
        val words = text.split(" ").filter { it.isNotEmpty() }.toMutableList()
        for ((i, token) in tokens.withIndex()) {
            val pt = phon(token)
            var idx = words.indexOfFirst { it == token }
            if (idx < 0 && i == tokens.lastIndex) idx = words.indexOfFirst { it.startsWith(token) }
            if (idx < 0) idx = words.indexOfFirst { phon(it) == pt }
            if (idx < 0 && i == tokens.lastIndex && pt.length >= 3) idx = words.indexOfFirst { phon(it).startsWith(pt) }
            if (idx < 0 && token.length >= 4) {
                val allowed = if (token.length >= 7) 2 else 1
                idx = words.indexOfFirst { w ->
                    (kotlin.math.abs(w.length - token.length) <= allowed && edit(w, token) <= allowed) ||
                        (pt.length >= 4 && edit(phon(w), pt) <= 1)
                }
            }
            if (idx < 0) return false
            words.removeAt(idx)
        }
        return true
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

    // ---------- Official catalog (metadata only): what did the user really mean? ----------

    // ---------- Ranking ----------

    /** "pal pal afusic" / "afusic pal pal": the title is the exact title and the rest of the words are in the artist. */
    private fun titleArtistPair(title: String, artist: String, tokens: List<String>): Boolean {
        val aw = artist.split(" ")
        fun inArtist(l: List<String>) = l.isNotEmpty() && l.all { w -> aw.any { it == w || it.startsWith(w) || phon(it) == phon(w) } }
        for (k in 1 until tokens.size) {
            if (title == tokens.take(k).joinToString(" ") && inArtist(tokens.drop(k))) return true
            if (title == tokens.takeLast(k).joinToString(" ") && inArtist(tokens.dropLast(k))) return true
        }
        return false
    }

    /**
     * Higher = better. Order: exact title + artist, exact title, matching artist, similar songs.
     * Indian songs get a head start, so an Indian exact match always beats an international exact match;
     * popularity only orders songs that match equally well (its weight is capped).
     */
    private fun score(t: Track, q: String, tokens: List<String>): Double {
        val title = norm(t.title)
        val artist = norm(t.artist)
        val hay = "$title $artist"
        var s = 0.0
        when {
            title == q -> s += 200.0
            title.startsWith("$q ") -> s += 140.0
            " $title ".contains(" $q ") -> s += 110.0
            title.contains(q) -> s += 80.0
            " $hay ".contains(" $q ") -> s += 60.0
            phon(title) == phon(q) -> s += 190.0 // same sound, other spelling
        }
        if (artist == q) s += 50.0
        if (titleArtistPair(title, artist, tokens)) s += 260.0
        val words = hay.split(" ")
        val matched = tokens.count { fuzzyHas(hay, words, it) }
        s += 25.0 * matched / tokens.size
        if (matched == tokens.size) s += 15.0
        if (t.indian) s += 60.0
        s += 20.0 * freshness(t) // new songs win only between songs that match equally well
        return s + minOf(kotlin.math.ln(1.0 + t.plays) * 3.0, 40.0)
    }

    private fun parseTime(s: String?): Long {
        if (s.isNullOrBlank()) return 0
        return runCatching { java.time.Instant.parse(s).toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(s.trim().replace(' ', 'T').substringBefore('.').let { if (it.endsWith("Z")) it else it + "Z" }).toEpochMilli() }
            .getOrDefault(0)
    }

    /** 0..1: 1 for a song from the last month, falling to 0 after about two years. */
    private fun freshness(t: Track): Double {
        if (t.released <= 0) return 0.0
        val days = (System.currentTimeMillis() - t.released) / 86_400_000.0
        return (1.0 - days / 730.0).coerceIn(0.0, 1.0)
    }

    /** Same song uploaded twice (or from two nodes): keep the best copy. */
    private fun mergeDuplicates(list: List<Track>): List<Track> =
        list.groupBy { phon(norm(it.title.substringBefore("(").substringBefore("["))) + "|" + phonWords(norm(it.artist)) }
            .values.map { g -> g.maxByOrNull { it.plays } ?: g.first() }

    /** Search result with the official songs that could not be found as a full stream. */
    data class SearchOutcome(val tracks: List<Track>, val missing: List<String>)

    suspend fun search(raw: String): List<Track> = searchSmart(raw).tracks

    /**
     * Search the Audius public catalog with title/artist matching, Indic transliteration, typo tolerance,
     * duplicate merging and relevance ranking. Only explicitly API-streamable, ungated tracks are returned.
     */
    suspend fun searchSmart(raw: String): SearchOutcome = coroutineScope {
        val q = norm(raw)
        val tokens = q.split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return@coroutineScope SearchOutcome(emptyList(), emptyList())
        // Hindi / Punjabi script is sent as Latin letters, the way most songs are named
        val text = if (indicRange.containsMatchIn(raw)) q else raw.trim()

        // Search the Audius public catalog directly. External catalog links are not playback sources.

        suspend fun run(query: String, sort: String) = runCatching {
            // Audius uses offset/limit pagination. Fetch three pages per query rather than
            // treating the first 50 records as the entire catalog response.
            (0..2).map { page ->
                fetch("tracks/search", mapOf("query" to query, "sort_method" to sort, "limit" to "50", "offset" to (page * 50).toString()))
            }.flatten()
        }

        val first = listOf(async { run(text, "relevant") }, async { run(text, "popular") }).awaitAll()
        // If Audius failed completely, preserve the network error rather than showing empty/fake results.
        if (first.all { it.isFailure }) throw first.first().exceptionOrNull() ?: IllegalStateException("Search failed")
        var pool = first.flatMap { it.getOrDefault(emptyList()) }

        // Search only the provider's own public catalog. No external catalog can create a fake playable row.
        val extra = LinkedHashSet<String>()
        // Few real matches (for example a long query with several song names): search the words separately too
        val strong = pool.count { matchedTokens(it, tokens) == tokens.size }
        if (strong < 8) {
            (spellings(tokens) + (if (tokens.size > 1) listOf(tokens.take(2).joinToString(" ")) + tokens else emptyList()))
                .forEach { extra.add(it) }
        }
        extra.remove(text)
        if (extra.isNotEmpty()) {
            pool = pool + extra.take(7).map { p -> async { run(p, "relevant") } }.awaitAll().flatMap { it.getOrDefault(emptyList()) }
        }

        val unique = pool.distinctBy { it.id }

        // 1) Songs whose title/artist contain the typed words in the same order ("pal pal" -> "Pal Pal Dil Ke Paas")
        val phraseHits = unique.filter { " ${norm(it.title)} ${norm(it.artist)} ".contains(" $q ") }
        // 2) Otherwise songs that contain every typed word (whole words, other spellings and small typos allowed,
        //    the last word may still be half typed)
        var result = phraseHits.ifEmpty { unique.filter { matchesAll("${norm(it.title)} ${norm(it.artist)}", tokens) } }
        val scored = mergeDuplicates(result).map { it to score(it, q, tokens) }.sortedByDescending { it.second }

        // International songs only when they are really relevant: if an Indian song matches every word,
        // foreign songs stay only when their title matches the typed words as a whole.
        val hasIndianMatch = scored.any { (t, _) -> t.indian && matchedTokens(t, tokens) == tokens.size }
        val finalList = scored.filter { (t, sc) -> !hasIndianMatch || t.indian || sc >= 110.0 }.map { it.first }.take(100)

        SearchOutcome(finalList, emptyList())
    }


    // ---------- Autoplay: songs that fit the song that is playing (no random mix) ----------

    private fun tagList(t: Track): List<String> =
        t.tags.split(",").map { norm(it) }.filter { it.length >= 3 && it !in setOf("music", "song", "songs", "new", "official") }

    /**
     * Songs similar to [base], best first and always in the same order:
     * 1) more songs of the same artist (most played first), 2) Audius' own "related tracks",
     * 3) songs with the same genre / tags, 4) only if still too few: the Indian mix when the song is Indian.
     * Songs of another language than the playing one are skipped.
     */
    suspend fun similarTo(base: Track, limit: Int = 20): List<Track> = coroutineScope {
        val baseArtist = norm(base.artist)
        val related = async { runCatching { fetch("full/tracks/${base.id}/related", mapOf("limit" to "25")) }.getOrDefault(emptyList()) }
        val sameArtist = async {
            runCatching { search(base.artist.trim()) }.getOrDefault(emptyList())
                .filter { norm(it.artist) == baseArtist }.sortedByDescending { it.plays }
        }
        val byTag = async {
            val terms = (tagList(base).take(2) + listOf(base.genre).filter { it.isNotBlank() && !it.equals("all music", true) }).distinct().take(3)
            terms.map { term ->
                async { runCatching { fetch("tracks/search", mapOf("query" to term, "sort_method" to "popular", "limit" to "20")) }.getOrDefault(emptyList()) }
            }.awaitAll().flatMap { it }
        }
        val ordered = sameArtist.await().take(4) + related.await() + byTag.await()
        var out = ordered.filter { it.id != base.id }.distinctBy { it.id }
        // Same language as the playing song (a Hindi song should not continue with an English one)
        out = if (base.indian) out.filter { it.indian } else out
        if (out.size < 6 && base.indian) out = (out + indiaExplore().filter { it.id != base.id }).distinctBy { it.id }
        out.take(limit)
    }

    // ---------- Artists and albums for the Search screen ----------

    private fun art(a: AudiusArtwork?): String = a?.medium ?: a?.small ?: a?.large ?: ""

    /** Real artist accounts whose name matches the search, most followed first. */
    suspend fun searchArtists(raw: String): List<ArtistHit> {
        val tokens = norm(raw).split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val body = rawGet("users/search", mapOf("query" to raw.trim(), "limit" to "20"))
        return json.decodeFromString<AudiusUsersResponse>(body).data
            .filter { it.name.isNotBlank() && it.trackCount > 0 }
            .filter { matchesAll(norm(it.name), tokens) }
            .sortedByDescending { it.followers }
            .take(8)
            .map { ArtistHit(it.name, art(it.picture), it.followers) }
    }

    /** Albums AND playlists whose name or artist matches the search (albums first, then most played). */
    suspend fun searchAlbums(raw: String): List<AlbumHit> {
        val tokens = norm(raw).split(" ").filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val body = rawGet("playlists/search", mapOf("query" to raw.trim(), "limit" to "30"))
        return json.decodeFromString<AudiusPlaylistsResponse>(body).data
            .filter { it.trackCount > 0 && it.id.isNotBlank() && it.name.isNotBlank() }
            .filter { matchesAll("${norm(it.name)} ${norm(it.user.name)}", tokens) }
            .sortedWith(compareByDescending<AudiusPlaylist> { norm(it.name) == norm(raw) }
                .thenByDescending { it.isAlbum }
                .thenByDescending { it.plays })
            .take(10)
            .map { AlbumHit(it.id, it.name, it.user.name, art(it.artwork), it.trackCount, it.isAlbum) }
    }

    /** The songs inside an album. */
    suspend fun albumTracks(id: String): List<Track> = fetch("playlists/$id/tracks", mapOf("limit" to "50"))

    /** Plain GET with the same host fallback as the song requests; returns the JSON text. */
    private suspend fun rawGet(path: String, extra: Map<String, String>): String = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (h in candidateHosts()) {
            try {
                val url = "$h/v1/$path".toHttpUrl().newBuilder()
                    .addQueryParameter("app_name", APP)
                    .apply { extra.forEach { (k, v) -> addQueryParameter(k, v) } }
                    .build()
                val text = http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) error("Audius HTTP ${r.code}")
                    r.body!!.string()
                }
                return@withContext text
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Audius is unreachable")
    }

    // ---------- Indian-only feeds (Home, Search landing, autoplay) ----------
    // Typed searches are NOT filtered: if you search for a foreign song it still shows up.

    private val indianScripts = Regex("[\u0900-\u0D7F]") // Devanagari, Bengali, Gurmukhi, Gujarati, Tamil, Telugu, Kannada, Malayalam

    private val indianWords = setOf(
        "hindi", "punjabi", "bollywood", "desi", "bhojpuri", "haryanvi", "rajasthani", "marathi", "gujarati", "bengali",
        "tamil", "telugu", "kannada", "malayalam", "indian", "india", "ghazal", "qawwali", "bhajan", "aarti", "mantra",
        "kirtan", "sufi", "dil", "pyar", "pyaar", "ishq", "ishk", "mohabbat", "zindagi", "jaan", "sanam", "sajna", "sajan",
        "yaar", "dosti", "nahi", "nahin", "kyun", "tujhe", "tujhse", "tumhe", "aaj", "raat", "jatt", "jatti", "munda",
        "kudi", "gabru", "sohna", "sohni", "bewafa", "judaai", "judai", "channa", "mahiya", "saiyaara", "kesariya",
    )

    private val indianPlaces = listOf(
        "india", "delhi", "mumbai", "bombay", "kolkata", "chennai", "bangalore", "bengaluru", "hyderabad", "pune", "jaipur",
        "lucknow", "chandigarh", "punjab", "haryana", "gujarat", "kerala", "jammu", "kashmir", "uttar pradesh", "maharashtra",
        "bihar", "rajasthan", "ludhiana", "amritsar", "noida", "gurgaon", "gurugram", "bareilly",
    )

    private val indianArtists = listOf(
        "arijit", "diljit", "moose wala", "moosewala", "ap dhillon", "karan aujla", "badshah", "honey singh", "yo yo honey",
        "raftaar", "emiway", "jubin nautiyal", "neha kakkar", "shreya ghoshal", "sonu nigam", "rahman", "pritam", "b praak",
        "guru randhawa", "darshan raval", "armaan malik", "atif aslam", "rahat fateh", "nusrat fateh", "kishore kumar",
        "lata mangeshkar", "mohammed rafi", "mohd rafi", "asha bhosle", "mika singh", "sunidhi", "vishal mishra", "tony kakkar",
        "jassie gill", "ammy virk", "amrinder gill", "gippy grewal", "jasmine sandlas", "mc stan", "seedhe maut", "krsna",
        "hardy sandhu", "babbu maan", "gurdas maan", "udit narayan", "kumar sanu", "alka yagnik", "mohit chauhan", "papon",
        "amit trivedi", "shankar mahadevan", "prateek kuhad", "ritviz", "stebin ben", "payal dev", "kaka", "shubh", "ikka",
    )

    /** True when the song looks Indian: Indian script, Indian language words / tags, an Indian place or a known Indian artist. */
    private fun looksIndian(t: AudiusTrack): Boolean {
        val raw = "${t.title} ${t.user.name} ${t.tags.orEmpty()} ${t.genre.orEmpty()}"
        if (indianScripts.containsMatchIn(raw)) return true
        val hay = " ${norm(raw)} "
        if (indianArtists.any { hay.contains(" $it ") }) return true
        if (hay.split(" ").any { it in indianWords }) return true
        // Whole words only, so "Indiana" is not mistaken for "India"
        val place = " ${norm(t.user.location.orEmpty())} "
        return place.isNotBlank() && indianPlaces.any { place.contains(" $it ") }
    }

    private val languageTerms = listOf("hindi", "punjabi", "bollywood", "desi hip hop", "bhojpuri", "haryanvi", "hindi lofi", "tamil", "telugu")
    private val hitTerms = listOf(
        "arijit singh", "diljit dosanjh", "sidhu moose wala", "ap dhillon", "karan aujla", "badshah", "honey singh",
        "jubin nautiyal", "neha kakkar", "b praak", "guru randhawa", "divine",
    )
    private val exploreTerms = listOf(
        "bollywood hits", "punjabi hits", "hindi songs", "hindi lofi", "desi hip hop", "romantic hindi", "arijit singh", "sidhu moose wala",
    )

    /** Searches every term at the same time, keeps only the Indian songs and mixes the lists so no artist or language takes over. */
    private suspend fun indianMix(terms: List<String>, total: Int): List<Track> = coroutineScope {
        // Popular songs are mostly old, so the newest uploads of every term are loaded too
        val raw = terms.map { q ->
            async {
                val popular = async { runCatching { fetch("tracks/search", mapOf("query" to q, "sort_method" to "popular", "limit" to "25")) }.getOrDefault(emptyList()) }
                val recent = async { runCatching { fetch("tracks/search", mapOf("query" to q, "sort_method" to "recent", "limit" to "40")) }.getOrDefault(emptyList()) }
                (popular.await() + recent.await()).distinctBy { it.id }
            }
        }.awaitAll()
        // New songs first, but a song nobody played is not enough: plays and freshness are added together
        fun rank(l: List<Track>) = l.sortedByDescending { kotlin.math.ln(1.0 + it.plays) + 8.0 * freshness(it) }
        fun mix(lists: List<List<Track>>): List<Track> {
            val out = ArrayList<Track>()
            var i = 0
            while (out.size < total * 2 && lists.any { i < it.size }) {
                lists.forEach { l -> l.getOrNull(i)?.let { out.add(it) } }
                i++
            }
            return out.distinctBy { it.id }.take(total)
        }
        // If the filter removed everything (for example the API changed), still show the songs of the Indian search words
        mix(raw.map { l -> rank(l.filter { it.indian && it.plays >= 20 }) }).ifEmpty { mix(raw.map { rank(it) }) }
    }

    /** Audius-only discovery; no external video/chart catalog is treated as a music source. */
    private suspend fun chartTracks(): List<Track> = emptyList()

    /** Chart songs that can really be played, topped up with Indian songs of Audius when there are too few. */
    private suspend fun chartOr(terms: List<String>, total: Int, order: (List<Track>) -> List<Track> = { it }): List<Track> {
        val c = order(runCatching { chartTracks() }.getOrDefault(emptyList()))
        if (c.size >= 12) return c.take(total)
        return (c + indianMix(terms, total)).distinctBy { it.id }.take(total)
    }

    /** Home feed. */
    suspend fun india(): List<Track> = chartOr(languageTerms, 40)

    /** "Top this month" on Home. */
    suspend fun indiaHits(): List<Track> = chartOr(hitTerms, 30) { l -> l.sortedByDescending { it.plays } }

    /** "Trending now" on the Search tab (before typing) and the source of autoplay songs. */
    suspend fun indiaExplore(): List<Track> = chartOr(exploreTerms, 40) { l -> l.drop(l.size / 3) + l.take(l.size / 3) }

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
            var emptyResponse: List<Track>? = null
            for (node in candidateHosts()) {
                try {
                    // The returned Track keeps the exact node used for this response in its own audioUrl.
                    val result = request(node, path, extra)
                    if (result.isNotEmpty()) return@withContext result
                    emptyResponse = result
                } catch (e: Exception) {
                    lastError = e
                }
            }
            if (emptyResponse != null) return@withContext emptyResponse
            throw lastError ?: IllegalStateException("Audius is unreachable")
        }

    private fun candidateHosts(): List<String> {
        val now = System.currentTimeMillis()
        val (at, cached) = discoveredCache
        val nodes = if (cached.isNotEmpty() && now - at < HOST_CACHE_MS) cached else {
            val fresh = runCatching { discoverHostsNetwork() }.getOrDefault(emptyList())
            if (fresh.isNotEmpty()) discoveredCache = now to fresh
            fresh
        }
        return (listOf(DEFAULT_HOST) + nodes).map { it.trimEnd('/') }
            .filter { it.startsWith("https://") && !it.contains("?") }
            .distinct()
    }

    private fun discoverHostsNetwork(): List<String> {
        val request = Request.Builder().url(DEFAULT_HOST).get().build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            return json.decodeFromString<AudiusHosts>(response.body?.string().orEmpty()).data
                .filter { it.startsWith("https://") }.distinct().take(12)
        }
    }

    private fun request(node: String, path: String, extra: Map<String, String>): List<Track> {
        val url = "$node/v1/$path".toHttpUrl().newBuilder()
            .addQueryParameter("app_name", APP)
            .apply {
                if ("limit" !in extra) addQueryParameter("limit", "30")
                extra.forEach { (k, v) -> addQueryParameter(k, v) }
            }
            .build()
        http.newCall(Request.Builder().url(url).get().build()).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("Audius HTTP ${response.code} from $node")
            val tracks = json.decodeFromString<AudiusResponse>(response.body?.string().orEmpty()).data
            val eligible = tracks.filter {
                it.isStreamable.isExplicitTrue() && !it.isStreamGated && !it.isUnlisted &&
                    it.allowedApiKeys.isEmpty() && it.accessAuthorities.isEmpty() &&
                    (it.streamConditions == null || it.streamConditions is JsonNull ||
                        (it.streamConditions is JsonObject && it.streamConditions.isEmpty()))
            }
            android.util.Log.i("NovaSearch", "provider=audius endpoint=$path node=$node returned=${tracks.size} eligible=${eligible.size} rejected=${tracks.size - eligible.size}")
            tracks.filterNot { it in eligible }.take(80).forEach { item ->
                val reason = when {
                    !item.isStreamable.isExplicitTrue() -> "not_explicitly_streamable"
                    item.isStreamGated -> "stream_gated"
                    item.isUnlisted -> "unlisted"
                    item.allowedApiKeys.isNotEmpty() -> "api_key_restricted"
                    item.accessAuthorities.isNotEmpty() -> "access_authority_restricted"
                    item.streamConditions != null && item.streamConditions !is JsonNull && !(item.streamConditions is JsonObject && item.streamConditions.isEmpty()) -> "stream_conditions_present"
                    else -> "provider_restriction"
                }
                android.util.Log.d("NovaSearch", "provider=audius title=${item.title} status=RESTRICTED reason=$reason")
            }
            return eligible
                .map { item ->
                    val stream = streamUrl(node, item.id)
                    Track(
                        id = item.id,
                        title = item.title,
                        artist = item.user.name,
                        image = item.artwork?.medium ?: item.artwork?.small ?: item.artwork?.large ?: "",
                        audioUrl = stream,
                        downloadUrl = stream,
                        downloadAllowed = item.isDownloadable,
                        plays = item.playCount,
                        indian = looksIndian(item),
                        duration = item.duration,
                        released = parseTime(item.releaseDate ?: item.createdAt),
                        genre = item.genre.orEmpty(),
                        tags = item.tags.orEmpty(),
                        providerId = "audius",
                        attribution = "Audius creator: ${item.user.name}",
                        attributionUrl = item.permalink,
                        providerTermsUrl = "https://audius.co/terms-of-service",
                        licenseNotice = "Audius API streaming is enabled for this track; this is not a blanket redistribution licence.",
                        versionLabel = if (item.remixOf != null && item.remixOf !is JsonNull) "Remix" else "Unverified",
                        playbackStatus = "UNVERIFIED",
                        providerLicense = item.license.orEmpty(),
                    )
                }
        }
    }

}
