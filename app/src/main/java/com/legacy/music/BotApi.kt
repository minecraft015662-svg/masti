package com.legacy.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** id prefix of a Playlist that really comes from the Discord bot (it is never stored in Supabase). */
const val DISCORD_ID_PREFIX = "discord:"
const val DISCORD_OWNER = "discord"

val Playlist.isDiscord: Boolean get() = ownerId == DISCORD_OWNER
val Track.isDiscordTrack: Boolean get() = providerId == BotApi.SOURCE_ID

@Serializable
data class BotSong(
    val title: String = "",
    val artist: String = "",
    val art: String = "",
    val dur: Int = 0,
    val src: String = "",
    val yt: String = "",
    val uri: String = "",
)

@Serializable
data class BotPlaylistCard(
    val code: String = "",
    val name: String = "",
    val by: String = "",
    val count: Int = 0,
    val cover: String = "",
    val banner: String = "",
    val plays: Int = 0,
    val desc: String = "",
)

@Serializable
private data class BotPlaylistsResp(val playlists: List<BotPlaylistCard> = emptyList())

@Serializable
private data class BotPlaylistResp(val songs: List<BotSong> = emptyList())

@Serializable
private data class BotSearchResp(val results: List<BotSong> = emptyList())

/**
 * Read-only client for the bot API app routes (see appbridge.py on the bot).
 * - public playlists of the bot, shown in the app with a "Discord" label
 * - the same song search the bot's web panel uses
 * The bot finds these songs on YouTube / SoundCloud / Spotify, so the app only LISTS them. To play one, the app
 * looks for a licensed copy in its own catalogs (Audius, Jamendo) - see AppViewModel.findLicensedCopy().
 */
object BotApi {
    const val SOURCE_ID = "discord-bot"

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    /** Login token given by the web panel. */
    @Volatile var token = ""

    @Serializable data class Me(val id: String, val name: String = "", val avatar: String = "", @kotlinx.serialization.SerialName("premium_until") val premiumUntil: Long = 0)
    @Serializable private data class TokenResp(val token: String)

    suspend fun exchange(code: String, verifier: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val body = kotlinx.serialization.json.buildJsonObject {
                put("code", kotlinx.serialization.json.JsonPrimitive(code))
                put("verifier", kotlinx.serialization.json.JsonPrimitive(verifier))
            }.toString()
            val req = Request.Builder().url(BotConfig.BASE_URL.trimEnd('/') + "/api/app/token")
                .header("User-Agent", "NovaMusicApp/1.0 (Android)")
                .post(body.toRequestBody()).build()
            http.newCall(req).execute().use { r -> if (r.isSuccessful) json.decodeFromString(TokenResp.serializer(), r.body!!.string()).token else null }
        }.getOrNull()
    }

    /** Returns null on success, otherwise the message to show. */
    suspend fun edit(act: String, vararg fields: Pair<String, Any>): String? = withContext(Dispatchers.IO) {
        runCatching {
            val body = org.json.JSONObject().apply { fields.forEach { put(it.first, it.second) } }.toString()
            val req = Request.Builder().url(BotConfig.BASE_URL.trimEnd('/') + "/api/app/edit/" + act)
                .header("User-Agent", "NovaMusicApp/1.0 (Android)").header("Authorization", "Bearer $token")
                .post(body.toRequestBody()).build()
            http.newCall(req).execute().use { r ->
                if (r.isSuccessful) null
                else runCatching { org.json.JSONObject(r.body!!.string()).getString("error") }.getOrDefault("Server error ${r.code}")
            }
        }.getOrElse { "Could not reach the server." }
    }

    suspend fun me(): Me? = get("/api/app/me")?.let { runCatching { json.decodeFromString(Me.serializer(), it) }.getOrNull() }

    suspend fun myPlaylists(): List<Playlist>? {
        val body = get("/api/app/my") ?: return null
        return runCatching { json.decodeFromString(BotPlaylistsResp.serializer(), body) }.getOrNull()?.playlists?.map { it.toPlaylist() }
    }

    /** The bot blocks requests whose User-Agent looks like a scraper (okhttp, curl...), so we send our own. */
    private suspend fun get(path: String): String? = withContext(Dispatchers.IO) {
        if (!BotConfig.enabled) return@withContext null
        runCatching {
            val builder = Request.Builder()
                .url(BotConfig.BASE_URL.trimEnd('/') + path)
                .header("User-Agent", "NovaMusicApp/1.0 (Android)")
            if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
            if (BotConfig.API_KEY.isNotBlank()) builder.header("X-Nova-Key", BotConfig.API_KEY)
            http.newCall(builder.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull()
    }

    private fun full(u: String) = if (u.startsWith("/")) BotConfig.BASE_URL.trimEnd('/') + u else u

    private fun BotPlaylistCard.toPlaylist() = Playlist(
        id = DISCORD_ID_PREFIX + code,
        ownerId = DISCORD_OWNER,
        ownerName = by.ifBlank { "NOVA user" },
        name = name.ifBlank { "Playlist" },
        isPublic = true,
        coverUrl = full(cover),
        bgUrl = full(banner),
    )

    private fun BotSong.toTrack() = Track(
        id = if (yt.isNotBlank()) "discord_yt_$yt" else "discord_" + Integer.toHexString((title.lowercase() + "|" + artist.lowercase()).hashCode()),
        title = title.ifBlank { "Unknown" },
        artist = artist,
        image = art.ifBlank { if (yt.isNotBlank()) "https://i.ytimg.com/vi/$yt/mqdefault.jpg" else "" },
        duration = dur,
        providerId = SOURCE_ID,
        attribution = src,
        licenseNotice = "Plays in the YouTube player.",
        playbackStatus = TrackPlaybackStatus.METADATA_ONLY.name,
        audioUrl = "",
        downloadUrl = uri,
    )

    suspend fun playlists(): List<Playlist> {
        val body = get("/api/app/playlists") ?: return emptyList()
        val resp = runCatching { json.decodeFromString(BotPlaylistsResp.serializer(), body) }.getOrNull() ?: return emptyList()
        return resp.playlists.filter { it.code.isNotBlank() && it.count > 0 }.map { it.toPlaylist() }
    }

    suspend fun playlistTracks(code: String): List<Track> {
        val body = get("/api/app/playlist/" + URLEncoder.encode(code, "UTF-8")) ?: return emptyList()
        val resp = runCatching { json.decodeFromString(BotPlaylistResp.serializer(), body) }.getOrNull() ?: return emptyList()
        return resp.songs.filter { it.title.isNotBlank() }.map { it.toTrack() }
    }

    /** Same results, same order as the web panel's search box. */
    suspend fun search(query: String): List<Track> {
        val body = get("/api/app/search?q=" + URLEncoder.encode(query.trim().take(100), "UTF-8")) ?: return emptyList()
        val resp = runCatching { json.decodeFromString(BotSearchResp.serializer(), body) }.getOrNull() ?: return emptyList()
        return resp.results.filter { it.title.isNotBlank() }.map { it.toTrack() }.distinctBy { it.id }
    }
}
