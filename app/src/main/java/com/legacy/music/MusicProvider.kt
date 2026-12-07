package com.legacy.music

/** Contract for legal, direct-playback music sources. Providers must return only tracks they may stream. */
interface MusicProvider {
    val id: String
    suspend fun search(query: String): List<Track>
    suspend fun resolvePlayback(track: Track): String?
}

/** Audius adapter. Other providers can be added only after their terms explicitly permit in-app streaming. */
object AudiusMusicProvider : MusicProvider {
    override val id: String = "audius"
    override suspend fun search(query: String): List<Track> = AudiusApi.search(query)
    override suspend fun resolvePlayback(track: Track): String? = AudiusApi.resolvePlayableStream(track)
}
