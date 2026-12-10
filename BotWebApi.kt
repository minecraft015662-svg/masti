package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Public, read-only bridge to the existing NOVA Discord website. */
object BotWebApi {
    private val BASE = WebpanelConfig.URL.trimEnd('/')
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    @Serializable private data class PlaylistResponse(val playlists: List<BotPlaylistDto> = emptyList())
    @Serializable private data class PlaylistSongsResponse(val playlist: BotPlaylistInfo? = null, val songs: List<BotSongDto> = emptyList())
    @Serializable data class MatchResponse(
        val playable: Boolean = false, val url: String = "", val provider: String = "", val id: String = "",
        val title: String = "", val artist: String = "", val image: String = "", val duration: Int = 0,
    )

    /** Fresh playlist info (name, cover, banner) sent together with the songs. */
    @Serializable data class BotPlaylistInfo(
        val id: String = "", val name: String = "",
        @SerialName("cover_url") val coverUrl: String = "", @SerialName("bg_url") val bgUrl: String = "",
        val official: Boolean = false, @SerialName("owner_verified") val ownerVerified: Boolean = false,
        @SerialName("owner_name") val ownerName: String = "",
    )
    @Serializable private data class SearchResponse(val results: List<BotSongDto> = emptyList())
    @Serializable private data class ResolveResponse(val playable: Boolean = false, val url: String = "", val error: String = "")

    @Serializable data class BotPlaylistDto(
        val id: String, val code: String, @SerialName("owner_id") val ownerId: String,
        @SerialName("owner_name") val ownerName: String = "Discord user",
        @SerialName("avatar_url") val avatarUrl: String = "", val name: String,
        val description: String = "", @SerialName("is_public") val isPublic: Boolean = true,
        @SerialName("cover_url") val coverUrl: String = "", @SerialName("bg_url") val bgUrl: String = "",
        val official: Boolean = false, @SerialName("owner_verified") val ownerVerified: Boolean = false,
        val count: Int = 0, val source: String = "discord",
    ) {
        fun toPlaylist(): Playlist {
            val appId = if (source == "supabase") "webpanel:$code" else id

            // Keep this call aligned with the current Playlist constructor.
            // The model accepts 9 arguments; source and code are represented
            // through appId above rather than additional constructor arguments.
            return Playlist(
                id = appId,
                ownerId = ownerId,
                ownerName = ownerName,
                name = name,
                isPublic = isPublic,
                coverUrl = coverUrl,
                bgUrl = bgUrl,
                official = official,
                ownerVerified = ownerVerified,
            )
        }
    }

    @Serializable data class BotSongDto(
        val id: String = "", val title: String = "Unknown song", val author: String = "",
        val art: String = "", val uri: String = "", val duration: Int = 0,
        val artist: String = "", val image: String = "",
        @SerialName("track_id") val trackId: String = "", val provider: String = "", val playable: Boolean = false,
    ) {
        val displayArtist: String get() = author.ifBlank { artist }
        val displayArt: String get() = art.ifBlank { image }
    }

    private suspend fun get(path: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(BASE + path).header("Accept", "application/json")
            .header("User-Agent", "NOVA-MUSIC-Android/3.0").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("NOVA website HTTP ${response.code}")
            response.body?.string()?.takeIf { it.isNotBlank() } ?: throw IOException("NOVA website returned an empty response")
        }
    }

    suspend fun publicPlaylists(): List<Playlist> = runCatching {
        json.decodeFromString<PlaylistResponse>(get("/api/app/public-playlists")).playlists.map { it.toPlaylist() }
    }.getOrElse { android.util.Log.w("BotWebApi", "Public playlists unavailable: ${it.message}"); emptyList() }

    /** Playlist info (cover/banner) + songs in one request. */
    suspend fun playlistDetail(codeOrId: String): Pair<BotPlaylistInfo?, List<BotSongDto>> {
        val key = codeOrId.removePrefix("webpanel:").removePrefix("discord:")
        require(key.matches(Regex("(?:[a-zA-Z0-9]{4,12}|[0-9a-fA-F-]{36})"))) { "Invalid public playlist ID" }
        val r = json.decodeFromString<PlaylistSongsResponse>(get("/api/app/playlist/$key"))
        return r.playlist to r.songs
    }

    suspend fun playlistSongs(codeOrId: String): List<BotSongDto> = playlistDetail(codeOrId).second

    /** Asks the webpanel for a licensed, streamable copy of a song (Audius / Jamendo). Null = none available. */
    suspend fun match(title: String, artist: String, durationSec: Int): MatchResponse? = runCatching {
        val url = (BASE + "/api/app/match").toHttpUrl().newBuilder()
            .addQueryParameter("title", title.take(120)).addQueryParameter("artist", artist.take(120))
            .addQueryParameter("duration", durationSec.coerceAtLeast(0).toString()).build()
        json.decodeFromString<MatchResponse>(get(url.encodedPath + "?" + url.encodedQuery))
            .takeIf { it.playable && it.id.isNotBlank() && it.provider in setOf("audius", "jamendo") }
    }.getOrNull()

    /** All Audius audio URLs are freshly resolved by the website backend, not by the Android client. */
    suspend fun resolveStream(provider: String, trackId: String): String? {
        require(provider in setOf("audius", "jamendo")) { "Unsupported provider" }
        require(trackId.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "Invalid track ID" }
        val url = (BASE + "/api/app/resolve").toHttpUrl().newBuilder()
            .addQueryParameter("provider", provider).addQueryParameter("id", trackId).build()
        val response = json.decodeFromString<ResolveResponse>(get(url.encodedPath + "?" + url.encodedQuery))
        return response.url.takeIf { response.playable && it.startsWith("https://") }
    }

    suspend fun resolveAudius(trackId: String): String? = resolveStream("audius", trackId)

    suspend fun search(query: String): List<BotSongDto> {
        val url = (BASE + "/api/app/search").toHttpUrl().newBuilder().addQueryParameter("q", query.take(100)).build()
        val path = url.encodedPath + "?" + url.encodedQuery
        return json.decodeFromString<SearchResponse>(get(path)).results
    }
}
