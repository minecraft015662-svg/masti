package com.legacy.music

import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Same fixed Discord ID as in supabase/full_setup.sql. The app only uses it to SHOW the Owner panel when the
 * profile can't be loaded; every owner action is still checked by the database (RLS), so it can't be faked.
 */
const val OWNER_DISCORD_ID = "1538531002148986992"

@Serializable
data class Profile(
    val id: String,
    @SerialName("discord_name") val discordName: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    val role: String = "user",
    @SerialName("premium_until") val premiumUntil: String? = null,
    val banned: Boolean = false,
    @SerialName("discord_id") val discordId: String? = null,
) {
    val isOwner get() = role == "owner" || discordId == OWNER_DISCORD_ID
    fun premiumInstant(): Instant? =
        premiumUntil?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
    val isPremium get() = isOwner || (premiumInstant()?.isAfter(Instant.now()) == true)
}

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val image: String = "",
    val audioUrl: String = "",
    val downloadUrl: String = "",
    val downloadAllowed: Boolean = false,
    val plays: Long = 0,
    // Only for downloaded songs (files stored on the device)
    val localAudio: String? = null,
    val localImage: String? = null,
    // Album name (kept so older saved lists still load)
    val album: String = "",
    // true when the song looks Indian (Hindi / Punjabi / Bollywood ...). Home and the Search landing only show these.
    val indian: Boolean = false,
    // Used by autoplay to find songs that fit the one that is playing
    val genre: String = "",
    val tags: String = "",
    // Length in seconds (0 = unknown, older saved songs)
    val duration: Int = 0,
    // Upload / release time in milliseconds (0 = unknown). Used so new songs are not buried under old ones.
    val released: Long = 0,
    // Provider provenance; older persisted tracks remain compatible through defaults.
    val providerId: String = "audius",
    val attribution: String = "",
    val attributionUrl: String = "",
    val providerTermsUrl: String = "https://audius.co/terms-of-service",
    val licenseNotice: String = "Audius API streaming is enabled for this track; this is not a blanket redistribution licence.",
    // Hybrid-search provenance. Metadata-only catalog entries never carry an audio URL.
    val language: String = "",
    val versionLabel: String = "Unverified",
    val playbackStatus: String = "UNVERIFIED",
    val metadataId: String = "",
    val originalRecordingVerified: Boolean = false,
    val providerLicense: String = "",
    // Formal DDEX display-artist credits when supplied by Audius; never infer these from user.name.
    val providerArtistNames: List<String> = emptyList(),
    val isrc: String = "",
    val coverOriginalSongTitle: String = "",
    val coverOriginalArtist: String = "",
)

/** Prefer formal provider credits; otherwise make it explicit that an Audius name is the uploader. */
fun Track.displayArtist(): String = when {
    providerArtistNames.isNotEmpty() -> providerArtistNames.joinToString(", ")
    providerId == "audius" -> "Uploader: $artist"
    else -> artist
}

/** Use the exact provider URL resolved for this track. Never reconstruct it from mutable global state. */
fun Track.playUrl(): String = localAudio ?: audioUrl

/** 30-second preview tracks from older versions (ids it_ and itn_) are hidden everywhere. */
fun Track.isOldPreview(): Boolean = id.startsWith("it_") || id.startsWith("itn_")

@Serializable
data class Playlist(
    val id: String,
    @SerialName("owner_id") val ownerId: String,
    @SerialName("owner_name") val ownerName: String = "",
    val name: String,
    @SerialName("is_public") val isPublic: Boolean = false,
    @SerialName("cover_url") val coverUrl: String = "",
    @SerialName("bg_url") val bgUrl: String = "",
    // Yellow tick: can only be given from the Owner panel
    val official: Boolean = false,
    // Blue tick: public playlist of the owner (set automatically by the server)
    @SerialName("owner_verified") val ownerVerified: Boolean = false,
    /** Origin marker for public Discord playlists mirrored from the NOVA website. */
    val source: String = "supabase",
    @SerialName("share_code") val shareCode: String = "",
)

@Serializable
data class NewPlaylist(
    @SerialName("owner_id") val ownerId: String,
    @SerialName("owner_name") val ownerName: String,
    val name: String,
    @SerialName("is_public") val isPublic: Boolean,
    @SerialName("cover_url") val coverUrl: String = "",
    @SerialName("bg_url") val bgUrl: String = "",
)

@Serializable
data class PlaylistTrack(
    @SerialName("playlist_id") val playlistId: String,
    @SerialName("track_id") val trackId: String,
    val title: String,
    val artist: String,
    val image: String = "",
    @SerialName("audio_url") val audioUrl: String = "",
    @SerialName("download_url") val downloadUrl: String = "",
    @SerialName("download_allowed") val downloadAllowed: Boolean = false,
) {
    fun toTrack() = Track(trackId, title, artist, image, audioUrl, downloadUrl, downloadAllowed)
}

@Serializable
data class AppConfig(
    val id: Int = 1,
    val maintenance: Boolean = false,
    val announcement: String = "",
    @SerialName("downloads_enabled") val downloadsEnabled: Boolean = true,
    @SerialName("free_playlist_limit") val freePlaylistLimit: Int = 1,
)

/** An artist account found by the search (shown in the "Artist" row). */
data class ArtistHit(val name: String, val image: String, val followers: Long)

/** An album found by the search (shown in the "Album" row). */
data class AlbumHit(val id: String, val title: String, val artist: String, val image: String, val trackCount: Int, val isAlbum: Boolean = true)

data class Now(val id: String, val title: String, val artist: String, val image: String, val isPlaying: Boolean)
