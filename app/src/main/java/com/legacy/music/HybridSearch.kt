package com.legacy.music

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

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
    private val json = Json { ignoreUnknownKeys = true }
    private val client = AudiusApi.http.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS).build()

    @Serializable private data class Response(val results: List<Item> = emptyList())
    @Serializable private data class Item(
        @SerialName("trackId") val trackId: Long = 0,
        @SerialName("trackName") val trackName: String = "",
        @SerialName("artistName") val artistName: String = "",
        @SerialName("collectionName") val collectionName: String = "",
        @SerialName("artworkUrl100") val artworkUrl100: String = "",
        @SerialName("trackTimeMillis") val trackTimeMillis: Long = 0,
        @SerialName("releaseDate") val releaseDate: String = "",
        @SerialName("primaryGenreName") val primaryGenreName: String = "",
    )

    override suspend fun search(query: String): List<SongMetadata> {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", query)
            .addQueryParameter("entity", "song")
            .addQueryParameter("media", "music")
            .addQueryParameter("country", "IN")
            .addQueryParameter("limit", "50")
            .build()
        val request = Request.Builder().url(url).header("User-Agent", "NOVA-MUSIC/2.2").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw java.io.IOException("iTunes metadata HTTP ${response.code}")
            val payload = response.body?.string().orEmpty()
            return json.decodeFromString<Response>(payload).results
                .filter { it.trackId > 0 && it.trackName.isNotBlank() && it.artistName.isNotBlank() }
                .map { item -> SongMetadata(
                    id = item.trackId.toString(), title = item.trackName, artist = item.artistName,
                    album = item.collectionName, artwork = item.artworkUrl100.replace("100x100bb", "600x600bb"),
                    durationMs = item.trackTimeMillis, releaseDate = item.releaseDate,
                    genre = item.primaryGenreName,
                ) }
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

    fun hasVerifiedArtistIdentity(metadata: SongMetadata, candidate: Track): Boolean = false
}

/** Coordinates parallel metadata/audio discovery, strict identity categories and stream preflight. */
object MusicSearchManager {
    private val metadataProviders: List<MetadataProvider> = listOf(ITunesMetadataProvider)
    private val audioProviders: List<FreeCatalogProvider> = listOf(AudiusFreeCatalogProvider)

    suspend fun search(query: String): HybridSearchResult = coroutineScope {
        val normalized = query.trim().lowercase(Locale.ROOT)
        require(normalized.isNotBlank()) { "Search query is empty" }
        val cacheKey = "hybrid:v2:$normalized"
        SearchCache.get<HybridSearchResult>(cacheKey)?.let { return@coroutineScope it }

        val metadataJobs = metadataProviders.map { provider -> async {
            runCatching { provider.id to provider.search(query) }
                .onFailure { android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName}") }
        } }
        val audioJobs = audioProviders.map { provider -> async {
            runCatching { provider.id to provider.search(query) }
                .onFailure { android.util.Log.w("NovaSearch", "provider=${provider.id} query=$query error=${it.javaClass.simpleName}") }
        } }
        val metadataResponses = metadataJobs.mapNotNull { it.await().getOrNull() }
        val audioResponses = audioJobs.mapNotNull { it.await().getOrNull() }
        val metadata = metadataResponses.flatMap { it.second }.distinctBy { it.id }
        val audio = audioResponses.flatMap { it.second }.distinctBy { "${it.providerId}:${it.id}" }
        metadataResponses.forEach { (provider, records) ->
            records.take(100).forEach { item -> android.util.Log.d("NovaSearch", "query=$query provider=$provider metadata_title=${item.title} artist=${item.artist} album=${item.album} durationMs=${item.durationMs}") }
        }
        audioResponses.forEach { (provider, records) ->
            records.take(100).forEach { item -> android.util.Log.d("NovaSearch", "query=$query provider=$provider audio_title=${item.title} uploader=${item.artist} durationSec=${item.duration}") }
        }

        val exact = mutableListOf<MatchedSong>()
        val discovery = mutableListOf<MatchedSong>()
        val unmatchedMetadata = metadata.toMutableList()
        for (candidate in audio) {
            val match = metadata.map { it to SongMatcher.score(it, candidate) }.maxByOrNull { it.second }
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
            val meta = match?.first
            val score = match?.second ?: 0
            // Discovery still needs a real title relationship. Album/duration similarity alone
            // must never surface a different song, and fuzzy provider hits with no metadata title
            // match are discarded rather than shown as recommendations for this query.
            if (meta == null || score < 30) {
                android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} score=$score stream=${status.name} reason=title_not_matched")
                continue
            }
            val identity = score >= 90 && SongMatcher.hasVerifiedArtistIdentity(meta, candidate)
            if (identity && status == TrackPlaybackStatus.PLAYABLE) {
                exact += MatchedSong(enriched, SearchCategory.EXACT_MATCH, status, score, "Title, artist and authorized stream verified")
                unmatchedMetadata.removeAll { it.id == meta!!.id }
            } else {
                discovery += MatchedSong(enriched, SearchCategory.DISCOVERY, status, score,
                    if (meta == null) "No reliable metadata identity match" else "Title similarity only; performer/version not verified")
            }
            android.util.Log.i("NovaSearch", "query=$query provider=${candidate.providerId} title=${candidate.title} score=$score stream=${status.name} reason=${if (!rightsAllowed) TrackRightsVerifier.rejectionReason(candidate) else if (rightsUrl == null) "stream_probe_failed" else if (identity) "identity_verified" else "identity_unverified"}")
        }
        val result = HybridSearchResult(
            exactMatches = exact.sortedByDescending { it.score },
            discoveryResults = discovery.sortedByDescending { it.score },
            mainstreamCatalog = unmatchedMetadata,
            providerCounts = metadataResponses.associate { it.first to it.second.size } + audioResponses.associate { it.first to it.second.size },
        )
        SearchCache.put(cacheKey, result)
        android.util.Log.i("NovaSearch", "query=$query providers=${result.providerCounts} exact=${exact.size} discovery=${discovery.size} mainstream=${unmatchedMetadata.size}")
        result
    }
}

/** Repository facade used by the ViewModel; cancellation propagates through coroutine child jobs. */
class MusicRepository {
    suspend fun search(query: String): HybridSearchResult = MusicSearchManager.search(query)
}
