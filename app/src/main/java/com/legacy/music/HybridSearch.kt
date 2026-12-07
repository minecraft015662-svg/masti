package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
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

        val primary = searchCountry(cleanQuery, "IN")
        if (primary.isNotEmpty()) {
            android.util.Log.i("NovaSearch", "provider=itunes country=IN query=$cleanQuery results=${primary.size}")
            primary
        } else {
            // Some tracks are not indexed in every storefront. A US fallback is metadata-only
            // and still does not provide any right to stream the recording.
            val fallback = searchCountry(cleanQuery, "US")
            android.util.Log.i("NovaSearch", "provider=itunes country=US fallback=true query=$cleanQuery results=${fallback.size}")
            fallback
        }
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
                .map { item ->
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
    @Suppress("UNCHECKED_CAST") fun <T : Any> get(key: String, ttlMs: Long = 180_000): T? =
        values[key]?.takeIf { System.currentTimeMillis() - it.at < ttlMs }?.value as? T
    fun <T : Any> put(key: String, value: T) { values[key] = Entry(System.currentTimeMillis(), value) }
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
        if (!TrackRightsVerifier.canAttemptAudius(track)) return null
        return AudiusFreeCatalogProvider.resolvePlayback(track)
    }
}

/** Identity scoring is independent of stream permission and never treats uploader as performer proof. */
object SongMatcher {
    private fun norm(s: String) = s.lowercase(Locale.ROOT)
        .replace(Regex("[^\\p{L}\\p{N} ]"), " ").replace(Regex("\\s+"), " ").trim()

    fun score(metadata: SongMetadata, candidate: Track): Int {
        val wantedTitle = norm(metadata.title)
        val gotTitle = norm(candidate.title)
        val title = when {
            wantedTitle == gotTitle -> 65
            wantedTitle.isNotBlank() && (gotTitle.contains(wantedTitle) || wantedTitle.contains(gotTitle)) -> 30
            else -> 0
        }
        // Audius user.name is the uploader/creator account. It is intentionally NOT compared
        // as the singer/artist identity. No performer field is exposed by this mapping today.
        val album = if (metadata.album.isNotBlank() && norm(metadata.album) == norm(candidate.album)) 15 else 0
        val duration = if (metadata.durationMs > 0 && candidate.duration > 0) {
            val delta = kotlin.math.abs(metadata.durationMs / 1000.0 - candidate.duration)
            if (delta <= 3) 10 else if (delta <= 10) 5 else 0
        } else 0
        val version = if (candidate.versionLabel == "Remix") -40 else 0
        return (title + album + duration + version).coerceIn(0, 100)
    }

    /** A fallback title-only relevance check used only when metadata discovery itself is unavailable. */
    fun scoreQueryTitle(query: String, candidateTitle: String): Int {
        val q = norm(query)
        val title = norm(candidateTitle)
        if (q.isBlank() || title.isBlank()) return 0
        if (q == title) return 80
        if (q.length >= 4 && (title.contains(q) || q.contains(title))) return 60
        val tokens = q.split(" ").filter { it.length >= 2 }.distinct()
        if (tokens.isEmpty()) return 0
        val matched = tokens.count { token -> title.split(" ").any { it == token || (token.length >= 4 && it.startsWith(token)) } }
        val ratio = matched.toDouble() / tokens.size
        return when {
            ratio >= 0.80 -> 50
            ratio >= 0.60 -> 35
            else -> 0
        }
    }

    fun hasVerifiedArtistIdentity(metadata: SongMetadata, candidate: Track): Boolean = false
}

/** Coordinates parallel metadata/audio discovery, strict identity categories and stream preflight. */
object MusicSearchManager {
    private val metadataProviders: List<MetadataProvider> = listOf(ITunesMetadataProvider)
    private val audioProviders: List<FreeCatalogProvider> = listOf(AudiusFreeCatalogProvider)

    suspend fun search(query: String): HybridSearchResult = coroutineScope {
        val normalized = query.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        require(normalized.isNotBlank()) { "Search query is empty" }
        // v3 intentionally invalidates the previous empty-result cache entries.
        val cacheKey = "hybrid:v3:$normalized"
        SearchCache.get<HybridSearchResult>(cacheKey)?.let { return@coroutineScope it }

        val metadataJobs = metadataProviders.map { provider -> async {
            val result = runCatching { provider.id to provider.search(query) }
            result.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName} message=${it.message}")
            }
        } }
        val audioJobs = audioProviders.map { provider -> async {
            val result = runCatching { provider.id to provider.search(query) }
            result.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName} message=${it.message}")
            }
        } }
        val metadataResults = metadataJobs.map { it.await() }
        val audioResults = audioJobs.map { it.await() }
        val metadataResponses = metadataResults.mapNotNull { it.getOrNull() }
        val audioResponses = audioResults.mapNotNull { it.getOrNull() }
        val providerErrors = buildMap {
            metadataResults.forEachIndexed { index, result ->
                result.exceptionOrNull()?.let { put(metadataProviders[index].id, it.javaClass.simpleName) }
            }
            audioResults.forEachIndexed { index, result ->
                result.exceptionOrNull()?.let { put(audioProviders[index].id, it.javaClass.simpleName) }
            }
        }
        val metadata = metadataResponses.flatMap { it.second }.distinctBy { it.id }
        val audio = audioResponses.flatMap { it.second }.distinctBy { "${it.providerId}:${it.id}" }

        metadataResponses.forEach { (provider, records) ->
            android.util.Log.i("NovaSearch", "query=$query provider=$provider result_count=${records.size}")
            records.take(100).forEach { item ->
                android.util.Log.d("NovaSearch", "query=$query provider=$provider metadata_title=${item.title} artist=${item.artist} album=${item.album} durationMs=${item.durationMs}")
            }
        }
        audioResponses.forEach { (provider, records) ->
            android.util.Log.i("NovaSearch", "query=$query provider=$provider result_count=${records.size}")
            records.take(100).forEach { item ->
                android.util.Log.d("NovaSearch", "query=$query provider=$provider audio_title=${item.title} uploader=${item.artist} durationSec=${item.duration}")
            }
        }

        val exact = mutableListOf<MatchedSong>()
        val discovery = mutableListOf<MatchedSong>()
        val unmatchedMetadata = metadata.toMutableList()
        // Rank/filter candidates before probing stream URLs. The old ordering probed every
        // returned Audius record (including unrelated titles) and only then discarded it.
        val relevantCandidates = audio.mapNotNull { candidate ->
            val match = metadata.map { it to SongMatcher.score(it, candidate) }.maxByOrNull { it.second }
            val meta = match?.first
            val metadataScore = match?.second ?: 0
            val queryScore = if (meta == null) SongMatcher.scoreQueryTitle(query, candidate.title) else 0
            val relevant = if (meta == null) queryScore >= 45 else metadataScore >= 30
            if (!relevant) {
                android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} score=${if (meta == null) queryScore else metadataScore} reason=title_not_matched")
                null
            } else Triple(candidate, meta, if (meta == null) queryScore else metadataScore)
        }.sortedByDescending { it.third }.take(30)

        for ((candidate, meta, score) in relevantCandidates) {
            val rightsAllowed = TrackRightsVerifier.canAttemptAudius(candidate)
            val rightsUrl = if (rightsAllowed) StreamResolver.resolve(candidate) else null
            val status = when {
                rightsUrl != null -> TrackPlaybackStatus.PLAYABLE
                !rightsAllowed -> TrackPlaybackStatus.RESTRICTED
                candidate.providerId == "audius" -> TrackPlaybackStatus.UNAVAILABLE
                else -> TrackPlaybackStatus.UNVERIFIED
            }
            val enriched = candidate.copy(
                audioUrl = rightsUrl.orEmpty(), downloadUrl = if (candidate.downloadAllowed) rightsUrl.orEmpty() else "",
                playbackStatus = status.name,
                originalRecordingVerified = false,
            )
            // Uploader identity is never used as singer identity. Exact Match requires independent
            // performer evidence plus a permitted and reachable stream.
            val identity = meta != null && score >= 90 && SongMatcher.hasVerifiedArtistIdentity(meta, candidate)
            if (identity && status == TrackPlaybackStatus.PLAYABLE) {
                exact += MatchedSong(enriched, SearchCategory.EXACT_MATCH, status, score, "Title, artist and authorized stream verified")
                unmatchedMetadata.removeAll { it.id == meta!!.id }
            } else {
                discovery += MatchedSong(enriched, SearchCategory.DISCOVERY, status, score,
                    if (meta == null) "Title-only discovery; metadata identity unavailable" else "Title similarity only; performer/version not verified")
            }
            android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} score=$score stream=${status.name} reason=${if (!rightsAllowed) TrackRightsVerifier.rejectionReason(candidate) else if (rightsUrl == null) "stream_probe_failed" else if (identity) "identity_verified" else "identity_unverified"}")
        }
        val result = HybridSearchResult(
            exactMatches = exact.sortedByDescending { it.score },
            discoveryResults = discovery.sortedByDescending { it.score },
            mainstreamCatalog = unmatchedMetadata,
            providerCounts = metadataResponses.associate { it.first to it.second.size } + audioResponses.associate { it.first to it.second.size },
            providerErrors = providerErrors,
        )
        // Do not persist an empty result or a partial response where a provider failed. Otherwise
        // a transient outage hides valid results for the cache TTL and prevents that provider retry.
        if (providerErrors.isEmpty() && (metadata.isNotEmpty() || audio.isNotEmpty())) SearchCache.put(cacheKey, result)
        android.util.Log.i("NovaSearch", "query=$query providers=${result.providerCounts} provider_errors=${result.providerErrors} exact=${exact.size} discovery=${discovery.size} mainstream=${unmatchedMetadata.size}")
        result
    }
}

/** Repository facade used by the ViewModel; cancellation propagates through coroutine child jobs. */
class MusicRepository {
    suspend fun search(query: String): HybridSearchResult = MusicSearchManager.search(query)
}
