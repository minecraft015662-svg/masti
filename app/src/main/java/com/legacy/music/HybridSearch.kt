package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response as OkHttpResponse
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.concurrent.atomic.AtomicReference

/** A commercial-catalog record. It is metadata only: preview URLs are deliberately not modelled. */
data class SongMetadata(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val artwork: String,
    val durationMs: Long,
    val releaseDate: String,
    val genre: String,
    val language: String = "",
    /** Zero-based position returned by Apple's catalog; this is relevance order, not a popularity metric. */
    val catalogOrder: Int = 0,
)

interface MetadataProvider {
    val id: String
    suspend fun search(query: String): List<SongMetadata>
}

/** Apple iTunes Search API is used strictly for identification and metadata, never playback. */
object ITunesMetadataProvider : MetadataProvider {
    override val id = "itunes-metadata"
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val client = AudiusApi.http.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).build()

    @Serializable private data class ITunesResponse(
        val resultCount: Int? = null,
        val results: List<Item>? = null,
    )
    @Serializable private data class Item(
        @SerialName("kind") val kind: String? = null,
        @SerialName("trackId") val trackId: Long? = null,
        @SerialName("trackName") val trackName: String? = null,
        @SerialName("artistName") val artistName: String? = null,
        @SerialName("collectionName") val collectionName: String? = null,
        @SerialName("artworkUrl100") val artworkUrl100: String? = null,
        @SerialName("trackTimeMillis") val trackTimeMillis: Long? = null,
        @SerialName("releaseDate") val releaseDate: String? = null,
        @SerialName("primaryGenreName") val primaryGenreName: String? = null,
    )

    /**
     * OkHttp execute() is blocking. This method is called by a ViewModel coroutine which normally
     * starts on Dispatchers.Main; doing execute() there throws NetworkOnMainThreadException.
     * Keep the entire request and decode on IO so the error cannot be silently converted into
     * an empty catalog result.
     */
    override suspend fun search(query: String): List<SongMetadata> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        require(cleanQuery.isNotEmpty()) { "iTunes query is blank" }

        // Search the original title+artist phrase and title-shaped prefixes in both storefronts.
        // Running the bounded set concurrently keeps a missing combined-query result from adding
        // multiple sequential HTTP timeouts to the visible search experience.
        val terms = linkedSetOf(cleanQuery)
        val firstWords = cleanQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (firstWords.size >= 2) terms += firstWords.take(2).joinToString(" ")
        if (firstWords.size >= 3) terms += firstWords.first()

        data class Outcome(val term: String, val country: String, val result: Result<List<SongMetadata>>)
        val outcomes = coroutineScope {
            terms.flatMap { term -> listOf("IN", "US").map { country ->
                async {
                    val result = try {
                        Result.success(searchCountry(term, country))
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Result.failure(error)
                    }
                    Outcome(term, country, result)
                }
            } }.map { it.await() }
        }
        outcomes.forEach { outcome ->
            outcome.result.onSuccess { rows ->
                android.util.Log.i("NovaSearch", "provider=itunes country=${outcome.country} query=${outcome.term} results=${rows.size}")
            }.onFailure { error ->
                android.util.Log.w("NovaSearch", "provider=itunes country=${outcome.country} query=${outcome.term} error=${error.javaClass.simpleName} message=${error.message}")
            }
        }
        val successful = outcomes.filter { it.result.isSuccess }
        if (successful.isEmpty()) {
            val firstError = outcomes.firstOrNull()?.result?.exceptionOrNull()
            throw IOException("iTunes metadata search failed in all storefront queries", firstError)
        }

        val collected = linkedMapOf<String, SongMetadata>()
        // Keep the original query first, then title prefixes; trackId deduplication is global across stores.
        successful.sortedBy { terms.indexOf(it.term) }.forEach { outcome ->
            outcome.result.getOrDefault(emptyList()).forEach { item -> collected.putIfAbsent(item.id, item) }
        }
        val ranked = SongMatcher.rankMetadata(cleanQuery, collected.values.toList())
        android.util.Log.i("NovaSearch", "provider=itunes query=$cleanQuery requests=${outcomes.size} merged=${collected.size} relevant=${ranked.size}")
        ranked
    }

    /** Cancellable OkHttp bridge: cancelling a newer search aborts the previous HTTP call. */
    private suspend fun Call.awaitResponse(): OkHttpResponse = suspendCancellableCoroutine { continuation ->
        val deliveredResponse = AtomicReference<OkHttpResponse?>(null)
        continuation.invokeOnCancellation {
            cancel()
            deliveredResponse.getAndSet(null)?.close()
        }
        enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }

            override fun onResponse(call: Call, response: OkHttpResponse) {
                deliveredResponse.set(response)
                if (continuation.isActive) {
                    try {
                        continuation.resume(response)
                    } catch (_: IllegalStateException) {
                        deliveredResponse.getAndSet(null)?.close()
                    }
                } else {
                    deliveredResponse.getAndSet(null)?.close()
                }
            }
        })
    }

    private suspend fun searchCountry(query: String, country: String): List<SongMetadata> {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", query)
            .addQueryParameter("entity", "song")
            .addQueryParameter("media", "music")
            .addQueryParameter("country", country)
            .addQueryParameter("limit", "50")
            .build()
        val request = Request.Builder().url(url)
            .header("User-Agent", "NOVA-MUSIC/3.0")
            .header("Accept", "application/json")
            .get().build()

        client.newCall(request).awaitResponse().use { response ->
            if (!response.isSuccessful) throw IOException("iTunes metadata HTTP ${response.code} country=$country")
            val payload = response.body?.string().orEmpty()
            if (payload.isBlank()) throw IOException("iTunes metadata returned an empty HTTP ${response.code} body")

            val root = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull()
                ?: throw IOException("iTunes metadata response was not a JSON object")
            // HTTP 200 is not enough: Apple must return the documented results array.
            if (root["results"] !is JsonArray) {
                throw IOException("iTunes metadata HTTP 200 response did not contain a results array")
            }
            val decoded = runCatching { json.decodeFromString<ITunesResponse>(payload) }
                .getOrElse { throw IOException("Could not parse iTunes metadata JSON", it) }
            val items = decoded.results
                ?: throw IOException("iTunes metadata results array was null")

            if ((decoded.resultCount ?: items.size) > 0 && items.isEmpty()) {
                throw IOException("iTunes resultCount was nonzero but no records were parsed")
            }
            android.util.Log.d("NovaSearch", "provider=itunes country=$country query=$query resultCount=${decoded.resultCount ?: -1} parsed=${items.size}")

            return items.asSequence()
                .filter { it.trackId != null && it.trackId > 0L }
                .filter { it.kind.isNullOrBlank() || it.kind.equals("song", ignoreCase = true) }
                .filter { !it.trackName.isNullOrBlank() && !it.artistName.isNullOrBlank() }
                .mapIndexed { catalogOrder, item ->
                    val artwork = item.artworkUrl100.orEmpty()
                    SongMetadata(
                        id = item.trackId!!.toString(),
                        title = item.trackName!!.trim(),
                        artist = item.artistName!!.trim(),
                        album = item.collectionName.orEmpty().trim(),
                        artwork = artwork.replace(Regex("\\d+x\\d+bb"), "600x600bb"),
                        durationMs = item.trackTimeMillis?.coerceAtLeast(0L) ?: 0L,
                        releaseDate = item.releaseDate.orEmpty(),
                        genre = item.primaryGenreName.orEmpty(),
                        catalogOrder = catalogOrder,
                    )
                }
                .distinctBy { it.id }
                .toList()
        }
    }
}

interface FreeCatalogProvider : MusicProvider

/** Only Audius is registered as a full-track source until another provider's licence is reviewed. */
object AudiusFreeCatalogProvider : FreeCatalogProvider {
    override val id = "audius"
    override suspend fun search(query: String) = AudiusApi.search(query)
    override suspend fun resolvePlayback(track: Track) = AudiusApi.resolvePlayableStream(track)
}

enum class TrackPlaybackStatus { PLAYABLE, METADATA_ONLY, RESTRICTED, UNAVAILABLE, UNVERIFIED }
enum class SearchCategory { EXACT_MATCH, DISCOVERY, MAINSTREAM_CATALOG }

data class MatchedSong(
    val track: Track,
    val category: SearchCategory,
    val status: TrackPlaybackStatus,
    val score: Int,
    val explanation: String,
)

data class HybridSearchResult(
    val exactMatches: List<MatchedSong>,
    val discoveryResults: List<MatchedSong>,
    val mainstreamCatalog: List<SongMetadata>,
    val providerCounts: Map<String, Int>,
    val providerErrors: Map<String, String> = emptyMap(),
)

/** A query-keyed TTL cache. Failures and empty pages are not cached. */
object SearchCache {
    private data class Entry<T>(val at: Long, val value: T)
    private val values = ConcurrentHashMap<String, Entry<Any>>()
    @Suppress("UNCHECKED_CAST") fun <T : Any> get(key: String, ttlMs: Long = 180_000): T? {
        val entry = values[key] ?: return null
        if (System.currentTimeMillis() - entry.at >= ttlMs) { values.remove(key, entry); return null }
        return entry.value as? T
    }
    fun <T : Any> put(key: String, value: T) {
        if (values.size > 80) values.entries.removeIf { System.currentTimeMillis() - it.value.at > 180_000 }
        values[key] = Entry(System.currentTimeMillis(), value)
    }
    fun clear() = values.clear()
}

/** Rights policy is deliberately conservative. Public URL reachability alone is never enough. */
object TrackRightsVerifier {
    fun canAttemptAudius(track: Track): Boolean {
        if (track.providerId != "audius" || !track.audioUrl.startsWith("https://")) return false
        if (!track.licenseNotice.contains("API streaming is enabled", true)) return false
        // Creative Commons NonCommercial licenses are not enabled in the app because NOVA's
        // monetization status is not established here. Unknown license identifiers remain
        // subject to Audius' creator content license and API opt-in terms.
        val license = track.providerLicense.uppercase(Locale.ROOT)
        if (license.contains("NC") || license.contains("NONCOMMERCIAL")) return false
        return true
    }
    fun rejectionReason(track: Track): String = when {
        track.providerId != "audius" -> "provider_not_approved"
        !track.audioUrl.startsWith("https://") -> "no_provider_stream_url"
        !track.licenseNotice.contains("API streaming is enabled", true) -> "provider_stream_permission_missing"
        track.providerLicense.contains("NC", true) || track.providerLicense.contains("NONCOMMERCIAL", true) -> "noncommercial_license_not_approved"
        else -> "provider_rights_check_failed"
    }
}

object StreamResolver {
    suspend fun resolve(track: Track): String? {
        // The webpanel is the single playback authority. It refreshes provider rights and probes
        // the current stream before returning a URL; stale client-side URLs are never trusted.
        if (track.providerId !in setOf("audius", "jamendo")) return null
        return runCatching { BotWebApi.resolveStream(track.providerId, track.id) }.getOrNull()
    }
}

/**
 * Matching deliberately separates three identities:
 * - iTunes artistName is the catalog's performer/artist metadata.
 * - Audius user.name is the uploader account, not evidence of the singer.
 * - A playable stream is an audio-rights/availability question, not proof of recording identity.
 */
object SongMatcher {
    private fun norm(s: String) = s.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    // Preserve duplicate words: "pal pal" must not collapse into the weaker query "pal".
    private fun tokens(s: String) = norm(s).split(" ").filter { it.isNotBlank() }

    private fun phoneticWord(s: String): String = s.lowercase(Locale.ROOT)
        .replace("ph", "f").replace("w", "v").replace("aa", "a")
        .replace("ee", "i").replace("ii", "i").replace("oo", "u")
        .replace("uu", "u").replace("ey", "i").replace("ay", "ai")
        .replace(Regex("(.)\\1+"), "$1")

    private fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                current[j] = minOf(
                    previous[j] + 1,
                    current[j - 1] + 1,
                    previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1,
                )
            }
            previous = current
        }
        return previous[b.length]
    }

    /** Conservative Indic transliteration/spelling equivalence; short words stay exact-only. */
    private fun sameWord(queryWord: String, catalogWord: String): Boolean {
        if (queryWord == catalogWord) return true
        if (queryWord.length < 4 || catalogWord.length < 4) return false
        if (phoneticWord(queryWord) == phoneticWord(catalogWord)) return true
        val allowed = if (queryWord.length >= 7) 2 else 1
        return kotlin.math.abs(queryWord.length - catalogWord.length) <= allowed &&
            editDistance(queryWord, catalogWord) <= allowed
    }

    private fun allTokensMapTo(queryTokens: List<String>, catalogTokens: List<String>): Boolean {
        val remaining = catalogTokens.toMutableList()
        for ((index, token) in queryTokens.withIndex()) {
            var match = remaining.indexOfFirst { sameWord(token, it) }
            // Allow only a reasonably typed final token to be a prefix; do not turn a one-letter
            // fragment into a broad catalog match.
            if (match < 0 && index == queryTokens.lastIndex && token.length >= 3) {
                match = remaining.indexOfFirst { it.startsWith(token) }
            }
            if (match < 0) return false
            remaining.removeAt(match)
        }
        return true
    }

    /**
     * Relevance score for metadata rows. Every query token must be allocated to the title or the
     * catalog performer, in either title-first or artist-first order. A singer match can never
     * compensate for a missing song-title word (e.g. Brown Sugar is not Brown Munde by AP Dhillon).
     */
    fun metadataScore(query: String, metadata: SongMetadata): Int {
        val q = tokens(query)
        if (q.isEmpty()) return 0
        val title = norm(metadata.title)
        val artist = norm(metadata.artist)
        val titleWords = tokens(title)
        val artistWords = tokens(artist)
        data class Alignment(val titleTokens: List<String>, val artistTokens: List<String>)
        val alignments = mutableListOf<Alignment>()

        for (split in 1..q.size) {
            val titleFirst = q.take(split)
            val artistAfter = q.drop(split)
            if (allTokensMapTo(titleFirst, titleWords) &&
                (artistAfter.isEmpty() || allTokensMapTo(artistAfter, artistWords))) {
                alignments += Alignment(titleFirst, artistAfter)
            }
            if (split < q.size) {
                val artistFirst = q.take(split)
                val titleAfter = q.drop(split)
                if (allTokensMapTo(titleAfter, titleWords) && allTokensMapTo(artistFirst, artistWords)) {
                    alignments += Alignment(titleAfter, artistFirst)
                }
            }
        }
        val best = alignments.maxByOrNull { it.titleTokens.size * 60 + it.artistTokens.size * 55 }
            ?: return 0

        val titleQuery = norm(best.titleTokens.joinToString(" "))
        val exactTitle = titleQuery == title
        val titlePhrase = title.startsWith("$titleQuery ") || title.contains(" $titleQuery ")
        var score = best.titleTokens.size * 60 + best.artistTokens.size * 55
        if (exactTitle) score += 300
        else if (titlePhrase) score += 100
        if (best.artistTokens.isNotEmpty()) score += 100
        score += 50 // all query words were allocated to title/artist
        return score
    }

    /** Preserve Apple relevance order as a deterministic tie-breaker; Apple does not return play counts here. */
    fun rankMetadata(query: String, records: List<SongMetadata>): List<SongMetadata> =
        records.withIndex()
            .map { Triple(it.value, metadataScore(query, it.value), it.index) }
            .filter { it.second >= 55 }
            .sortedWith(compareByDescending<Triple<SongMetadata, Int, Int>> { it.second }
                .thenBy { it.first.catalogOrder }
                .thenBy { it.third })
            .map { it.first }

    /** Compare candidate recording identity only on fields actually supplied by the provider. */
    fun score(metadata: SongMetadata, candidate: Track): Int {
        val wantedTitle = norm(metadata.title)
        val gotTitle = norm(candidate.title)
        val titleScore = when {
            wantedTitle.isBlank() || gotTitle.isBlank() -> 0
            wantedTitle == gotTitle -> 70
            gotTitle.startsWith("$wantedTitle ") || wantedTitle.startsWith("$gotTitle ") -> 50
            gotTitle.contains(wantedTitle) || wantedTitle.contains(gotTitle) -> 35
            else -> {
                val wanted = tokens(wantedTitle)
                val got = tokens(gotTitle).toMutableList()
                var hits = 0
                wanted.forEach { token ->
                    val found = got.indexOfFirst { sameWord(token, it) }
                    if (found >= 0) { hits++; got.removeAt(found) }
                }
                val coverage = if (wanted.isEmpty()) 0.0 else hits.toDouble() / wanted.size
                if (coverage >= 0.8) 30 else 0
            }
        }
        // Only formal DDEX DisplayArtist credits are compared to Apple's performer field.
        // Audius user.name remains uploader metadata and is never used as the singer.
        val creditedArtistMatch = candidate.providerArtistNames.any { norm(it) == norm(metadata.artist) }
        val artistScore = if (creditedArtistMatch) 28 else 0
        val albumScore = if (metadata.album.isNotBlank() && candidate.album.isNotBlank() &&
            norm(metadata.album) == norm(candidate.album)) 12 else 0
        val durationDelta = if (metadata.durationMs > 0 && candidate.duration > 0)
            kotlin.math.abs(metadata.durationMs / 1000.0 - candidate.duration) else null
        // Very large duration differences are a different recording candidate, not an exact identity match.
        if (durationDelta != null && durationDelta > 45.0) return 0
        val durationScore = when {
            durationDelta == null -> 0
            durationDelta <= 3 -> 15
            durationDelta <= 8 -> 8
            durationDelta <= 15 -> 3
            durationDelta <= 30 -> -10
            else -> -25
        }
        val versionPenalty = when (candidate.versionLabel.lowercase(Locale.ROOT)) {
            "remix" -> 45
            "cover" -> 35
            "instrumental", "karaoke" -> 40
            else -> 0
        }
        return (titleScore + artistScore + albumScore + durationScore - versionPenalty).coerceAtLeast(0)
    }

    /** Fallback used only when metadata discovery failed. Match title words only, never creator accounts. */
    fun scoreQueryTitle(query: String, candidateTitle: String): Int {
        val q = norm(query)
        val title = norm(candidateTitle)
        if (q.isBlank() || title.isBlank()) return 0
        if (q == title) return 100
        if (title.startsWith("$q ") || title.contains(" $q ")) return 80
        val queryWords = tokens(q)
        val titleWords = tokens(title).toMutableList()
        if (queryWords.isEmpty()) return 0
        var hits = 0
        queryWords.forEachIndexed { index, token ->
            var match = titleWords.indexOfFirst { sameWord(token, it) }
            if (match < 0 && index == queryWords.lastIndex) match = titleWords.indexOfFirst { it.startsWith(token) }
            if (match >= 0) { hits++; titleWords.removeAt(match) }
        }
        val coverage = hits.toDouble() / queryWords.size
        return when { coverage >= 1.0 -> 70; coverage >= 0.8 -> 55; coverage >= 0.6 -> 35; else -> 0 }
    }

    private fun artistCredits(value: String): Set<String> = value
        .split(Regex("\\s*(?:,|&|\\bfeat\\.?\\b|\\bfeaturing\\b)\\s*", RegexOption.IGNORE_CASE))
        .map { norm(it) }.filter { it.isNotBlank() }.toSet()

    private fun hasFormalArtistCredit(metadataArtist: String, providerArtists: List<String>): Boolean {
        val expected = artistCredits(metadataArtist)
        return expected.isNotEmpty() && providerArtists.any { norm(it) in expected }
    }

    /**
     * Require formal DDEX display-artist credit + a valid recording ISRC + exact title, matching
     * album name, and close full-track duration. Audius TrackResponse does not expose a reliable
     * album title on every track; those candidates remain Discovery until a separate album record
     * is resolved. The generic Audius uploader name is never sufficient.
     */
    fun hasVerifiedArtistIdentity(metadata: SongMetadata, candidate: Track): Boolean {
        val normalizedIsrc = candidate.isrc.uppercase(Locale.ROOT).filter { it.isLetterOrDigit() }
        val validIsrc = normalizedIsrc.matches(Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}"))
        val credited = hasFormalArtistCredit(metadata.artist, candidate.providerArtistNames)
        val exactTitle = norm(metadata.title) == norm(candidate.title)
        val albumMatch = metadata.album.isNotBlank() && candidate.album.isNotBlank() &&
            norm(metadata.album) == norm(candidate.album)
        val durationDelta = if (metadata.durationMs > 0 && candidate.duration > 0)
            kotlin.math.abs(metadata.durationMs / 1000.0 - candidate.duration) else Double.POSITIVE_INFINITY
        val knownAlternative = candidate.versionLabel in setOf("Remix", "Cover", "Instrumental", "Karaoke", "Stem")
        return validIsrc && credited && exactTitle && albumMatch && durationDelta <= 15.0 && !knownAlternative &&
            candidate.coverOriginalSongTitle.isBlank() && candidate.coverOriginalArtist.isBlank()
    }
}

/** Coordinates parallel metadata/audio discovery, strict identity categories and bounded stream preflight. */
object MusicSearchManager {
    private val metadataProviders: List<MetadataProvider> = listOf(ITunesMetadataProvider)
    private val audioProviders: List<FreeCatalogProvider> = listOf(AudiusFreeCatalogProvider)

    suspend fun search(query: String): HybridSearchResult = coroutineScope {
        val normalized = query.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        require(normalized.isNotBlank()) { "Search query is empty" }
        val cacheKey = "hybrid:v5:$normalized"
        SearchCache.get<HybridSearchResult>(cacheKey)?.let { return@coroutineScope it }

        val metadataJobs = metadataProviders.map { provider -> async {
            runCatching { provider.id to provider.search(query) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName} message=${it.message}")
            }
        } }
        val audioJobs = audioProviders.map { provider -> async {
            runCatching { provider.id to provider.search(query) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName} message=${it.message}")
            }
        } }
        val metadataResults = metadataJobs.map { it.await() }
        val audioResults = audioJobs.map { it.await() }
        val metadataRaw = metadataResults.mapNotNull { it.getOrNull() }.flatMap { it.second }.distinctBy { it.id }
        val metadata = SongMatcher.rankMetadata(query, metadataRaw).take(40)

        // If the raw title+artist query did not retrieve any title-relevant tracks, search Audius
        // using the top catalog-confirmed titles. This prevents creator/uploader account text from
        // being used as a singer match while still finding audio uploads for a mainstream song.
        val initialAudio = audioResults.mapNotNull { it.getOrNull() }.flatMap { it.second }
        val hasTitleRelevantAudio = initialAudio.any { candidate ->
            metadata.any { SongMatcher.score(it, candidate) >= 30 }
        }
        val supplementalTitles = if (metadata.isNotEmpty() && !hasTitleRelevantAudio)
            metadata.take(2).map { it.title }.distinctBy { it.lowercase(Locale.ROOT) }
        else emptyList()
        // Lavalink gives title hints only (spelling help); it never supplies audio to the app.
        val nodeTitles = if (metadata.isEmpty() && !hasTitleRelevantAudio) LavalinkNodes.titleHints(query) else emptyList()
        val supplementalAudio = (supplementalTitles + nodeTitles).map { title -> async {
            runCatching { AudiusFreeCatalogProvider.search(title) }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.util.Log.w("NovaSearch", "provider=audius title_query=$title error=${it.javaClass.simpleName}")
            }
        } }.map { it.await() }

        val providerErrors = buildMap {
            metadataResults.forEachIndexed { index, result ->
                result.exceptionOrNull()?.let { put(metadataProviders[index].id, it.javaClass.simpleName) }
            }
            audioResults.forEachIndexed { index, result ->
                result.exceptionOrNull()?.let { put(audioProviders[index].id, it.javaClass.simpleName) }
            }
            supplementalAudio.forEachIndexed { index, result ->
                result.exceptionOrNull()?.let { put("audius_title_${index + 1}", it.javaClass.simpleName) }
            }
        }
        val audio = (audioResults.mapNotNull { it.getOrNull() }.flatMap { it.second } +
            supplementalAudio.mapNotNull { it.getOrNull() }.flatten())
            .distinctBy { "${it.providerId}:${it.id}" }

        android.util.Log.i("NovaSearch", "query=$query provider=itunes result_count=${metadata.size}")
        metadata.take(100).forEach { item ->
            android.util.Log.d("NovaSearch", "query=$query metadata_title=${item.title} artist=${item.artist} album=${item.album} durationMs=${item.durationMs}")
        }
        android.util.Log.i("NovaSearch", "query=$query provider=audius result_count=${audio.size}")
        audio.take(100).forEach { item ->
            android.util.Log.d("NovaSearch", "query=$query audio_title=${item.title} uploader=${item.artist} plays=${item.plays} durationSec=${item.duration}")
        }

        val relevantCandidates = audio.mapNotNull { candidate ->
            val best = metadata.map { it to SongMatcher.score(it, candidate) }.maxByOrNull { it.second }
            val meta = best?.first
            val metadataScore = best?.second ?: 0
            val titleOnlyScore = if (meta == null) SongMatcher.scoreQueryTitle(query, candidate.title) else 0
            val queryScore = SongMatcher.scoreQueryTitle(query, candidate.title)
            val relevant = queryScore >= 55 || metadataScore >= 30
            if (!relevant) {
                android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} score=${metadataScore.coerceAtLeast(titleOnlyScore)} reason=title_not_matched")
                null
            } else Triple(candidate, meta, maxOf(metadataScore, queryScore))
        }.sortedWith(compareByDescending<Triple<Track, SongMetadata?, Int>> { it.third }
            .thenBy { versionPriority(it.first.versionLabel) }
            .thenByDescending { it.first.released }
            .thenByDescending { it.first.plays })
            .take(24)

        // A bounded concurrent preflight avoids serially waiting on 30 individual HTTP timeouts.
        val probeLimit = kotlinx.coroutines.sync.Semaphore(6)
        val probed = relevantCandidates.map { (candidate, meta, score) -> async {
            probeLimit.withPermit {
                val rightsAllowed = TrackRightsVerifier.canAttemptAudius(candidate)
                val rightsUrl = if (rightsAllowed) StreamResolver.resolve(candidate) else null
                val status = when {
                    rightsUrl != null -> TrackPlaybackStatus.PLAYABLE
                    !rightsAllowed -> TrackPlaybackStatus.RESTRICTED
                    else -> TrackPlaybackStatus.UNAVAILABLE
                }
                val identity = meta != null && score >= 90 && SongMatcher.hasVerifiedArtistIdentity(meta, candidate)
                val enriched = candidate.copy(
                    audioUrl = rightsUrl.orEmpty(),
                    downloadUrl = if (candidate.downloadAllowed) rightsUrl.orEmpty() else "",
                    playbackStatus = status.name,
                    versionLabel = if (identity) "Original" else candidate.versionLabel,
                    originalRecordingVerified = identity,
                )
                val row = if (identity && status == TrackPlaybackStatus.PLAYABLE) {
                    MatchedSong(enriched, SearchCategory.EXACT_MATCH, status, score, "Performer identity and authorized stream verified")
                } else {
                    MatchedSong(enriched, SearchCategory.DISCOVERY, status, score,
                        if (meta == null) "Title-only discovery; performer identity is unverified" else "Title/duration relevance only; no matching formal artist/ISRC identity")
                }
                android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} match_score=$score plays=${candidate.plays} stream=${status.name} reason=${if (!rightsAllowed) TrackRightsVerifier.rejectionReason(candidate) else if (rightsUrl == null) "stream_probe_failed" else if (identity) "identity_verified" else "performer_unverified"}")
                row
            }
        } }.map { it.await() }

        val exact = probed.filter { it.category == SearchCategory.EXACT_MATCH }
            .sortedWith(compareByDescending<MatchedSong> { it.score }.thenByDescending { it.track.plays })
        val discovery = probed.filter { it.category == SearchCategory.DISCOVERY }
            .sortedWith(compareByDescending<MatchedSong> { it.score }
                .thenBy { versionPriority(it.track.versionLabel) }
                .thenByDescending { it.track.released }
                .thenByDescending { it.track.plays })
        val counts = buildMap {
            metadataResults.forEachIndexed { index, result -> result.getOrNull()?.let { put(it.first, it.second.size) } }
            audioProviders.forEachIndexed { index, provider ->
                put(provider.id, audio.count { it.providerId == provider.id })
            }
        }
        val result = HybridSearchResult(
            exactMatches = exact,
            discoveryResults = discovery,
            mainstreamCatalog = metadata,
            providerCounts = counts,
            providerErrors = providerErrors,
        )
        if (providerErrors.isEmpty() && (metadata.isNotEmpty() || audio.isNotEmpty())) SearchCache.put(cacheKey, result)
        android.util.Log.i("NovaSearch", "query=$query providers=$counts provider_errors=$providerErrors exact=${exact.size} discovery=${discovery.size} mainstream=${metadata.size}")
        result
    }

    private fun versionPriority(label: String): Int = when (label.lowercase(Locale.ROOT)) {
        "original" -> 0
        "unverified" -> 1
        "cover" -> 2
        "instrumental", "karaoke" -> 3
        "remix" -> 4
        else -> 5
    }
}

/** Repository facade used by the ViewModel; cancellation propagates through coroutine child jobs. */
class MusicRepository {
    suspend fun search(query: String): HybridSearchResult = MusicSearchManager.search(query)
}
