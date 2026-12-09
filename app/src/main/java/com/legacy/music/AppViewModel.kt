package com.legacy.music

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Discord
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Order
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.Instant
import java.time.temporal.ChronoUnit

enum class AuthState { Loading, LoggedOut, In }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx = app
    private val prefs = app.getSharedPreferences("legacy", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    val downloads = DownloadStore(app)

    val authState = MutableStateFlow(AuthState.Loading)
    val profile = MutableStateFlow<Profile?>(null)
    /** false when the profile could not be loaded from the server (the app then uses a local fallback). */
    val profileSynced = MutableStateFlow(true)
    val config = MutableStateFlow(AppConfig())
    val home = MutableStateFlow<List<Track>>(emptyList())
    val homeLoading = MutableStateFlow(true)
    val results = MutableStateFlow<List<Track>>(emptyList())
    /** Metadata rows from the exact same Lavalink search used by the Discord website. */
    val discordSearchResults = MutableStateFlow<List<Track>>(emptyList())
    val exactMatchResults = MutableStateFlow<List<Track>>(emptyList())
    val discoveryResults = MutableStateFlow<List<Track>>(emptyList())
    val mainstreamCatalogResults = MutableStateFlow<List<Track>>(emptyList())
    val searchDiagnostics = MutableStateFlow<Map<String, Int>>(emptyMap())
    val searchProviderErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val musicRepository = MusicRepository()
    val searching = MutableStateFlow(false)
    /** Official songs that were found by name but have no full-length stream (shown as a note, never as a result). */
    val missingSongs = MutableStateFlow<List<String>>(emptyList())
    val artistResults = MutableStateFlow<List<ArtistHit>>(emptyList())
    val albumResults = MutableStateFlow<List<AlbumHit>>(emptyList())
    val albumSongs = MutableStateFlow<List<Track>>(emptyList())
    private var albumJob: Job? = null
    val hits = MutableStateFlow<List<Track>>(emptyList())
    val myPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val publicPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlistsLoading = MutableStateFlow(false)
    /** Bumped whenever the songs inside a playlist change, so an open playlist reloads. */
    val playlistVersion = MutableStateFlow(0)
    val users = MutableStateFlow<List<Profile>>(emptyList())
    val downloading = MutableStateFlow<Set<String>>(emptySet())
    val nowPlaying = MutableStateFlow<Now?>(null)
    val message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val recent = MutableStateFlow<List<Track>>(emptyList())
    val liked = MutableStateFlow<List<Track>>(emptyList())
    val theme = MutableStateFlow(prefs.getInt("theme", 0))   // 0 Auto, 1 Dark, 2 Light, 3 AMOLED
    val plays = MutableStateFlow(prefs.getInt("plays", 0))
    val position = MutableStateFlow(0L)
    val duration = MutableStateFlow(0L)
    val shuffleOn = MutableStateFlow(false)
    /** 0 Off, 1 Low, 2 Medium, 3 High. PlaybackService watches this preference. */
    val bass = MutableStateFlow(prefs.getInt("bass", 0))
    val repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val speed = MutableStateFlow(1f)
    val sleepMinutes = MutableStateFlow(0)
    val explore = MutableStateFlow<List<Track>>(emptyList())
    val searchHistory = MutableStateFlow<List<String>>(emptyList())
    val profileError = MutableStateFlow<String?>(null)
    val lyrics = MutableStateFlow<Lyrics?>(null)
    val lyricsLoading = MutableStateFlow(false)
    /** false when the phone has no internet. Downloaded songs still play. */
    val online = MutableStateFlow(true)
    val vibration = MutableStateFlow(prefs.getBoolean("vibration", true))
    val weekPlays = MutableStateFlow(0)
    val topArtist = MutableStateFlow<String?>(null)
    val following = MutableStateFlow(prefs.getString("following", "")!!.split("\n").filter { it.isNotBlank() })
    /** Set to an artist name to jump to the Search tab and search for it. */
    val pendingQuery = MutableStateFlow<String?>(null)
    val newPlaylistRequest = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val queueList = MutableStateFlow<List<Track>>(emptyList())
    val queueIndex = MutableStateFlow(0)
    /** Autoplay: when the queue is about to end, similar songs are added so the music never stops. */
    val autoplay = MutableStateFlow(prefs.getBoolean("autoplay", true))
    /** Ids of the songs that autoplay added (the full player shows them under "Autoplay"). */
    val autoIds = MutableStateFlow<Set<String>>(emptySet())
    /** The song that plays after the current one (follows shuffle) and the one before it. Shown beside the cover in the full player. */
    val nextTrack = MutableStateFlow<Track?>(null)
    val prevTrack = MutableStateFlow<Track?>(null)
    private var autoJob: Job? = null
    private var autoFor: String? = null
    private var sleepJob: Job? = null
    private var refreshJob: Job? = null
    private var searchJob: Job? = null
    private var lyricsJob: Job? = null
    private var lastQuery: String = ""
    private var activeQuery: String = ""
    private var queue: List<Track> = emptyList()
    private var lastId: String? = null

    private var controller: MediaController? = null
    private var recoveringPlayback = false
    private var playRequestGeneration = 0L
    private data class VerifiedStream(val url: String, val verifiedAtMs: Long)
    private val verifiedStreams = mutableMapOf<String, VerifiedStream>()
    private var pendingTransitionValidationId: String? = null

    val isPremium get() = profile.value?.isPremium == true
    private fun toast(s: String) { message.tryEmit(s) }

    private fun loadList(key: String): List<Track> =
        prefs.getString(key, null)
            ?.let { runCatching { json.decodeFromString<List<Track>>(it) }.getOrNull() }
            ?.filterNot { it.isOldPreview() }
            ?: emptyList()

    private fun saveList(key: String, l: List<Track>) = prefs.edit().putString(key, json.encodeToString(l)).apply()

    init {
        recent.value = loadList("recent")
        myPlaylists.value = prefs.getString("my_playlists", null)?.let { runCatching { json.decodeFromString<List<Playlist>>(it) }.getOrNull() } ?: emptyList()
        // Show the last feed instantly while the new one loads
        // (an older saved feed without the "indian" mark is dropped, so foreign songs from the old version never flash up)
        home.value = loadList("home_cache").filter { it.indian }
        homeLoading.value = home.value.isEmpty()
        liked.value = loadList("liked")
        searchHistory.value = prefs.getString("search_history", "")!!.split("\n").filter { it.isNotBlank() }
        Haptics.enabled = vibration.value
        loadStats()
        watchNetwork()
        connectPlayer()
        // Offline start: use the cached profile (the premium expiry check also works offline)
        prefs.getString("profile", null)?.let {
            profile.value = runCatching { json.decodeFromString<Profile>(it) }.getOrNull()
        }
        viewModelScope.launch {
            Supa.client.auth.sessionStatus.collect { s ->
                when (s) {
                    is SessionStatus.Authenticated -> { authState.value = AuthState.In; refreshAll() }
                    is SessionStatus.NotAuthenticated -> {
                        profile.value = null
                        myPlaylists.value = emptyList()
                        prefs.edit().remove("profile").apply()
                        authState.value = AuthState.LoggedOut
                    }
                    else -> if (profile.value != null) authState.value = AuthState.In
                }
            }
        }
    }

    // ---------- Network ----------
    private fun watchNetwork() {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun hasNet(caps: NetworkCapabilities?) = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        online.value = hasNet(cm.getNetworkCapabilities(cm.activeNetwork))
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val wasOffline = !online.value
                    online.value = true
                    if (wasOffline && authState.value == AuthState.In) refreshAll()
                }
                override fun onLost(network: Network) { online.value = false }
            })
        }
    }

    // ---------- Stats and settings ----------
    private fun loadStats() {
        val week = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        weekPlays.value = playLog().count { it >= week }
        topArtist.value = artistCounts().maxByOrNull { it.value }?.key
    }

    private fun playLog(): List<Long> =
        prefs.getString("play_log", "")!!.split(",").mapNotNull { it.toLongOrNull() }

    private fun artistCounts(): Map<String, Int> =
        prefs.getString("artist_counts", "")!!.split("\n").mapNotNull {
            val i = it.lastIndexOf('\t')
            if (i <= 0) null else it.substring(0, i) to (it.substring(i + 1).toIntOrNull() ?: 0)
        }.toMap()

    private fun logPlay(t: Track) {
        val log = (playLog() + System.currentTimeMillis()).takeLast(500)
        val counts = artistCounts().toMutableMap()
        counts[t.artist] = (counts[t.artist] ?: 0) + 1
        prefs.edit()
            .putString("play_log", log.joinToString(","))
            .putString("artist_counts", counts.entries.joinToString("\n") { "${it.key}\t${it.value}" })
            .apply()
        loadStats()
    }

    fun toggleFollow(artist: String) {
        following.value = if (artist in following.value) following.value - artist else listOf(artist) + following.value
        prefs.edit().putString("following", following.value.joinToString("\n")).apply()
        toast(if (artist in following.value) "Following $artist" else "Unfollowed $artist")
    }

    fun openArtist(name: String) { pendingQuery.value = name }

    /** Downloads every song of a list (Premium). */
    fun downloadAll(list: List<Track>) = viewModelScope.launch {
        if (!isPremium) return@launch toast("Downloads are for Premium users only.")
        val todo = list.filter { t -> t.downloadAllowed && downloads.items.value.none { it.id == t.id } }
        if (todo.isEmpty()) return@launch toast("Everything here is already downloaded.")
        toast("Downloading ${todo.size} songs...")
        var ok = 0
        for (t in todo) {
            downloading.update { it + t.id }
            if (runCatching { downloads.download(t) }.isSuccess) ok++
            downloading.update { it - t.id }
        }
        toast("Downloaded $ok of ${todo.size} songs")
    }

    fun setVibration(on: Boolean) {
        vibration.value = on
        Haptics.enabled = on
        prefs.edit().putBoolean("vibration", on).apply()
    }

    // ---------- Auth ----------
    fun loginDiscord() = viewModelScope.launch {
        runCatching { Supa.client.auth.signInWith(Discord) }
            .onFailure { toast("Login failed: ${it.message}") }
    }

    fun logout() = viewModelScope.launch {
        runCatching { Supa.client.auth.signOut() }
        downloads.clearAll()
        controller?.stop()
        authState.value = AuthState.LoggedOut
    }

    fun refreshAll() {
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            loadProfile(); loadConfig()
            // Music and playlists load in parallel so one slow request doesn't block the rest
            val music = launch { loadHome(); loadHits(); loadExplore() }
            val lists = launch { loadPlaylists(); loadPublic() }
            music.join(); lists.join()
        }
    }

    private fun currentUserId(): String? = Supa.client.auth.currentUserOrNull()?.id ?: profile.value?.id

    /** Asks the server to create the profile row if it is missing (see supabase/full_setup.sql). */
    private suspend fun ensureProfileRow() {
        runCatching { Supa.client.postgrest.rpc("ensure_profile") }
    }

    private fun fallbackProfile(user: UserInfo): Profile {
        val md = user.userMetadata
        fun s(k: String): String? = (md?.get(k) as? JsonPrimitive)?.contentOrNull
        return Profile(
            id = user.id,
            discordName = s("full_name") ?: s("name") ?: "User",
            avatarUrl = s("avatar_url"),
            discordId = s("provider_id") ?: s("sub"),
            // Only for showing the Owner panel: the database still checks every owner action.
            role = if ((s("provider_id") ?: s("sub")) == OWNER_DISCORD_ID) "owner" else "user",
        )
    }

    private suspend fun loadProfile() {
        val user = Supa.client.auth.currentUserOrNull() ?: return
        val uid = user.id

        suspend fun fetch(): Result<Profile?> = runCatching {
            Supa.client.from("profiles").select { filter { eq("id", uid) } }.decodeSingleOrNull<Profile>()
        }

        var r = fetch()
        if (r.getOrNull() == null) {
            // Missing profile row (user logged in before the SQL was set up): create it and retry
            ensureProfileRow()
            r = fetch()
        }
        val p = r.getOrNull()
        if (p != null) {
            profile.value = p
            profileSynced.value = true
            profileError.value = null
            prefs.edit().putString("profile", json.encodeToString(p)).apply()
            if (p.banned) { toast("This account has been banned."); logout() }
        } else {
            profileSynced.value = !online.value
            // Keep the app usable: use the cached profile, or build one from the login data
            if (profile.value == null) profile.value = fallbackProfile(user)
            val why = r.exceptionOrNull()?.message
            if (!online.value) return
            profileError.value = why?.take(160)
            val denied = why?.contains("permission denied", ignoreCase = true) == true
            toast(
                if (denied) "Supabase permission missing. Run supabase/fix_permissions.sql in the SQL Editor, then tap Refresh."
                else "Couldn't load your profile from the server. Run supabase/full_setup.sql, then tap Refresh."
            )
        }
    }

    private suspend fun loadConfig() {
        runCatching {
            Supa.client.from("app_config").select { filter { eq("id", 1) } }.decodeSingle<AppConfig>()
        }.onSuccess { config.value = it }
    }

    // ---------- Music ----------
    suspend fun loadHome() {
        homeLoading.value = true
        runCatching { AudiusApi.india() }
            .onSuccess { home.value = it; saveList("home_cache", it) }
            .onFailure { if (home.value.isEmpty() && online.value) toast("Couldn't load songs. Check your internet connection.") }
        homeLoading.value = false
    }

    suspend fun loadHits() {
        runCatching { AudiusApi.indiaHits() }.onSuccess { hits.value = it }
    }

    fun retryHome() = viewModelScope.launch { loadHome(); loadHits(); loadExplore() }

    /** Songs shown on the Search tab before the user types anything. */
    suspend fun loadExplore() {
        if (explore.value.isNotEmpty()) return
        runCatching { AudiusApi.indiaExplore() }.onSuccess { explore.value = it }
    }

    fun ensureExplore() = viewModelScope.launch { loadExplore() }

    fun clearResults() {
        searchJob?.cancel()
        results.value = emptyList()
        discordSearchResults.value = emptyList()
        exactMatchResults.value = emptyList()
        discoveryResults.value = emptyList()
        mainstreamCatalogResults.value = emptyList()
        searchDiagnostics.value = emptyMap()
        searchProviderErrors.value = emptyMap()
        artistResults.value = emptyList()
        albumResults.value = emptyList()
        albumSongs.value = emptyList()
        missingSongs.value = emptyList()
        searching.value = false
        lastQuery = ""
        activeQuery = ""
    }

    /** Loads the songs of the album shown under "Album songs" (null clears them). */
    fun loadAlbum(id: String?) {
        albumJob?.cancel()
        albumSongs.value = emptyList()
        if (id == null) return
        albumJob = viewModelScope.launch {
            val l = runCatching { AudiusApi.albumTracks(id) }.getOrDefault(emptyList())
            if (isActive) albumSongs.value = l
        }
    }

    private fun addHistory(q: String) {
        searchHistory.value = (listOf(q) + searchHistory.value.filter { !it.equals(q, true) }).take(12)
        prefs.edit().putString("search_history", searchHistory.value.joinToString("\n")).apply()
    }

    fun clearHistory() {
        searchHistory.value = emptyList()
        prefs.edit().remove("search_history").apply()
    }

    fun clearRecent() { recent.value = emptyList(); saveList("recent", emptyList()) }

    /** save = true when the user pressed search / tapped a chip (typing alone doesn't fill the history). */
    fun search(q: String, save: Boolean = true) {
        val query = q.trim()
        if (query.isBlank()) return
        if (save) addHistory(query)
        if (query.equals(lastQuery, ignoreCase = true) && searchProviderErrors.value.isEmpty() &&
            (results.value.isNotEmpty() || mainstreamCatalogResults.value.isNotEmpty())) return
        if (query.equals(activeQuery, ignoreCase = true) && searchJob?.isActive == true) return
        searchJob?.cancel()
        activeQuery = query
        searchJob = viewModelScope.launch {
            searching.value = true
            // Clear query-bound rows immediately so a slower previous query cannot remain visible
            // while the new query is loading.
            results.value = emptyList()
            discordSearchResults.value = emptyList()
            exactMatchResults.value = emptyList()
            discoveryResults.value = emptyList()
            mainstreamCatalogResults.value = emptyList()
            searchDiagnostics.value = emptyMap()
            searchProviderErrors.value = emptyMap()
            missingSongs.value = emptyList()
            artistResults.value = emptyList()
            albumResults.value = emptyList()
            // Publish song/catalog hits as soon as the central search finishes. Artist and album
            // discovery are supplemental requests and must not hold mainstream metadata rows back.
            val songResult = runCatching { musicRepository.search(query) }
            // The web panel's Lavalink endpoint is the source of truth for the Discord-side result list.
            // These rows are metadata only until matched to a licensed in-app stream below.
            val discordRows = runCatching { BotWebApi.search(query) }.getOrDefault(emptyList())
            if (!isActive) return@launch
            discordSearchResults.value = discordRows.mapIndexed { index, row ->
                Track(
                    id = row.id.ifBlank { "discord-search-$index-${row.title.hashCode()}" },
                    title = row.title, artist = row.author, image = row.art, audioUrl = "",
                    duration = row.duration, providerId = "discord-web-metadata",
                    playbackStatus = TrackPlaybackStatus.METADATA_ONLY.name,
                    versionLabel = "Discord website result", attributionUrl = row.uri,
                )
            }
            lastQuery = query
            songResult.onSuccess { hybrid ->
                val playable = (hybrid.exactMatches + hybrid.discoveryResults)
                    .filter { it.status == TrackPlaybackStatus.PLAYABLE }
                exactMatchResults.value = hybrid.exactMatches.map { it.track }
                discoveryResults.value = hybrid.discoveryResults.filter { it.status == TrackPlaybackStatus.PLAYABLE }.map { it.track }
                mainstreamCatalogResults.value = hybrid.mainstreamCatalog.map { meta ->
                    Track(
                        id = "itunes_${meta.id}", title = meta.title, artist = meta.artist,
                        image = meta.artwork, album = meta.album, duration = (meta.durationMs / 1000).toInt(),
                        released = runCatching { java.time.Instant.parse(meta.releaseDate).toEpochMilli() }.getOrDefault(0),
                        providerId = "itunes-metadata", audioUrl = "", downloadUrl = "",
                        playbackStatus = TrackPlaybackStatus.METADATA_ONLY.name,
                        metadataId = meta.id, genre = meta.genre,
                    )
                }
                results.value = playable.map { it.track }
                missingSongs.value = hybrid.mainstreamCatalog.map { it.title }.distinct()
                searchDiagnostics.value = hybrid.providerCounts
                searchProviderErrors.value = hybrid.providerErrors
                if (playable.isEmpty() && hybrid.mainstreamCatalog.isEmpty() && hybrid.providerErrors.isEmpty()) {
                    toast("No catalog song matches were found for \"$query\".")
                }
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) throw it
                searchDiagnostics.value = emptyMap()
                searchProviderErrors.value = mapOf("search" to (it.javaClass.simpleName.ifBlank { "UnknownError" }))
                toast("Song search failed. Check your internet connection.")
            }

            // Jamendo: free legal full-length streams, appended to the playable list
            val jamendo = runCatching { JamendoApi.search(query) }.getOrDefault(emptyList())
            if (!isActive) return@launch
            if (jamendo.isNotEmpty()) {
                discoveryResults.value = discoveryResults.value + jamendo
                results.value = results.value + jamendo
            }

            // Artist and playlist discovery is useful, but it is not allowed to delay the song catalog.
            val (artists, albums) = coroutineScope {
                val artistJob = async { runCatching { AudiusApi.searchArtists(query) }.getOrDefault(emptyList()) }
                val albumJob = async { runCatching { AudiusApi.searchAlbums(query) }.getOrDefault(emptyList()) }
                artistJob.await() to albumJob.await()
            }
            if (!isActive) return@launch
            artistResults.value = artists
            albumResults.value = albums
            searching.value = false
        }
    }

    // ---------- Player ----------
    private fun connectPlayer() = viewModelScope.launch {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val c = MediaController.Builder(ctx, token).buildAsync().await()
        controller = c
        c.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = sync(player)

            /**
             * Playlist and autoplay entries may have old URLs or legacy permission fields. Pause at
             * every non-downloaded item transition and refresh provider rights + stream reachability
             * before allowing Media3 to continue. The just-preflighted current item is cached briefly
             * to avoid probing it a second time when setMediaItems emits its initial transition.
             */
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val index = c.currentMediaItemIndex
                val itemId = mediaItem?.mediaId ?: return
                val current = queue.getOrNull(index)?.takeIf { it.id == itemId } ?: return
                if (current.localAudio != null || hasRecentStreamVerification(current)) return
                if (pendingTransitionValidationId == itemId) return

                val shouldResume = c.playWhenReady
                val expectedGeneration = playRequestGeneration
                pendingTransitionValidationId = itemId
                c.pause()
                viewModelScope.launch {
                    try {
                        val verified = verifiedTrackForPlayback(current)
                        // A newer play/skip request may have selected a different queue item while
                        // the rights refresh was in flight. Never replace or resume that item.
                        if (expectedGeneration != playRequestGeneration ||
                            c.currentMediaItemIndex != index || c.currentMediaItem?.mediaId != itemId) return@launch

                        if (verified == null) {
                            // Keep the queue and selected song intact; an unavailable preflight is
                            // not permission to silently discard the user's requested item.
                            c.pause()
                            toast("${current.title} could not be verified for streaming. Queue preserved; retry when the provider is available.")
                            return@launch
                        }

                        queue = queue.toMutableList().also { if (index in it.indices) it[index] = verified }
                        queueList.value = queue
                        val position = c.currentPosition.coerceAtLeast(0L)
                        c.replaceMediaItem(index, verified.toItem())
                        c.seekTo(index, position)
                        c.prepare()
                        if (shouldResume) c.play()
                    } finally {
                        if (pendingTransitionValidationId == itemId) pendingTransitionValidationId = null
                    }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // A transient failure must not silently skip the user's selected song.
                if (recoveringPlayback) return
                recoveringPlayback = true
                val generation = playRequestGeneration
                viewModelScope.launch {
                    try {
                        val index = c.currentMediaItemIndex
                        val current = queue.getOrNull(index)
                        val failedUrl = c.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                        val resumeAt = c.currentPosition.coerceAtLeast(0L)

                        if (current == null) {
                            toast("Playback stopped: the current queue item could not be identified.")
                            return@launch
                        }
                        if (current.localAudio != null) {
                            toast("Downloaded audio could not be read. Playback is paused; your queue was kept.")
                            return@launch
                        }
                        if (!online.value) {
                            toast("You're offline. Playback is paused and your queue is preserved. Reconnect and retry.")
                            return@launch
                        }
                        if (current.providerId !in setOf("audius", "jamendo")) {
                            toast("Playback failed (${error.errorCodeName}). Queue preserved; this provider cannot be auto-recovered.")
                            return@launch
                        }

                        toast("Connection interrupted. Trying to recover ${current.title}…")
                        val replacement = RecoveryManager.recover(
                            track = current,
                            failedUrl = failedUrl,
                            isOnline = { online.value && generation == playRequestGeneration },
                            refresh = { StreamResolver.resolve(current) },
                            alternate = {
                                if (current.providerId == "audius") AudiusApi.resolveAlternativeStream(current, failedUrl)
                                else null
                            },
                        )

                        if (generation != playRequestGeneration || index !in queue.indices ||
                            c.currentMediaItem?.mediaId != current.id) return@launch

                        if (replacement != null) {
                            val repaired = current.copy(audioUrl = replacement, playbackStatus = TrackPlaybackStatus.PLAYABLE.name)
                            verifiedStreams[current.id] = VerifiedStream(replacement, System.currentTimeMillis())
                            queue = queue.toMutableList().also { it[index] = repaired }
                            queueList.value = queue
                            c.replaceMediaItem(index, repaired.toItem())
                            c.seekTo(index, resumeAt)
                            c.prepare()
                            c.play()
                            toast("Playback recovered. Resuming ${current.title}…")
                        } else {
                            c.pause()
                            toast("Couldn't recover ${current.title}. Playback is paused and the queue is preserved; tap retry when ready.")
                        }
                    } finally {
                        recoveringPlayback = false
                    }
                }
            }
        })
        if (c.mediaItemCount == 0) restorePlaybackCheckpoint(c)
    }

    private fun restorePlaybackCheckpoint(player: MediaController) {
        val saved = prefs.getString("playback_queue", null) ?: return
        val restored = runCatching { json.decodeFromString<List<Track>>(saved) }.getOrNull()
            ?.filterNot { it.isOldPreview() }.orEmpty()
        if (restored.isEmpty()) return
        val index = prefs.getInt("playback_index", 0).coerceIn(0, restored.lastIndex)
        val positionMs = prefs.getLong("playback_position", 0L).coerceAtLeast(0L)
        val wasPlaying = prefs.getBoolean("playback_was_playing", false)
        queue = restored
        queueList.value = restored
        player.setMediaItems(restored.map { resolve(it).toItem() }, index, positionMs)
        player.prepare()
        // Resume downloaded files automatically; online streams require a fresh provider URL check.
        if (restored[index].localAudio != null && wasPlaying) player.play()
        else if (restored[index].localAudio == null) toast("Your last queue was restored. Press play to reconnect to the current stream.")
    }

    private fun sync(p: Player) {
        val m = p.currentMediaItem?.mediaMetadata
        val id = p.currentMediaItem?.mediaId
        queueIndex.value = p.currentMediaItemIndex
        nextTrack.value = p.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { queue.getOrNull(it) }
        prevTrack.value = p.previousMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { queue.getOrNull(it) }
        nowPlaying.value = m?.let {
            Now(id ?: "", it.title?.toString() ?: "", it.artist?.toString() ?: "", it.artworkUri?.toString() ?: "", p.isPlaying)
        }
        val currentTrack = queue.getOrNull(p.currentMediaItemIndex)
        val currentTrackVerified = currentTrack?.localAudio != null || currentTrack?.let { hasRecentStreamVerification(it) } == true
        if (p.isPlaying && currentTrackVerified && id != null && id != lastId) {
            lastId = id
            currentTrack?.let { noteRecent(it) }
        }
        maybeAutoplay(p)
    }

    // ---------- Autoplay ----------
    fun setAutoplay(on: Boolean) {
        autoplay.value = on
        prefs.edit().putBoolean("autoplay", on).apply()
        toast(if (on) "Autoplay on: similar songs keep playing" else "Autoplay off")
        if (on) controller?.let { autoFor = null; maybeAutoplay(it) }
    }

    /** Songs that fit the one that is playing, best first and always in the same order (nothing is shuffled). Offline: downloaded songs, same artist first. */
    private suspend fun autoplayCandidates(base: Track): List<Track> {
        if (!online.value) {
            val dl = downloads.items.value.filter { it.id != base.id }
            return dl.filter { it.artist == base.artist } + dl.filter { it.artist != base.artist }
        }
        return runCatching { AudiusApi.similarTo(base) }.getOrDefault(emptyList())
    }

    /**
     * Called on every player event. When the song that plays is the last (or second last) one of the queue,
     * similar songs are added to the end, so the next song starts by itself and the music never stops.
     */
    private fun maybeAutoplay(c: Player) {
        if (!autoplay.value || c.mediaItemCount == 0 || c.repeatMode != Player.REPEAT_MODE_OFF) return
        val lastOne = !c.hasNextMediaItem() || (!c.shuffleModeEnabled && c.currentMediaItemIndex >= c.mediaItemCount - 2)
        if (!lastOne) return
        val id = c.currentMediaItem?.mediaId ?: return
        if (autoFor == id || autoJob?.isActive == true) return
        val base = queue.getOrNull(c.currentMediaItemIndex) ?: return
        autoFor = id
        autoJob = viewModelScope.launch {
            val have = queue.map { it.id }.toSet()
            val fresh = autoplayCandidates(base).filter { it.id !in have }.take(15)
            val ctl = controller ?: return@launch
            if (fresh.isEmpty()) return@launch
            val ended = ctl.playbackState == Player.STATE_ENDED
            val firstNew = ctl.mediaItemCount
            ctl.addMediaItems(fresh.map { resolve(it).toItem() })
            queue = queue + fresh
            queueList.value = queue
            autoIds.update { it + fresh.map { t -> t.id } }
            // The last song already finished while we were searching: start the first new one
            if (ended) { ctl.seekTo(firstNew, 0L); ctl.prepare(); ctl.play() }
        }
    }

    private fun noteRecent(t: Track) {
        recent.value = (listOf(t) + recent.value.filter { it.id != t.id }).take(20)
        saveList("recent", recent.value)
        plays.value += 1
        prefs.edit().putInt("plays", plays.value).apply()
        logPlay(t)
    }

    fun toggleLike(t: Track) {
        val l = liked.value
        liked.value = if (l.any { it.id == t.id }) l.filter { it.id != t.id } else listOf(t) + l
        saveList("liked", liked.value)
    }

    fun likeCurrent() {
        val id = nowPlaying.value?.id ?: return
        (queue.find { it.id == id } ?: liked.value.find { it.id == id } ?: recent.value.find { it.id == id })
            ?.let { toggleLike(it) }
    }

    fun setTheme(mode: Int) { theme.value = mode; prefs.edit().putInt("theme", mode).apply() }

    fun mixCount(): Int = (liked.value + recent.value).distinctBy { it.id }.size.takeIf { it > 0 } ?: home.value.size

    fun dailyMix() {
        val base = (liked.value + recent.value).distinctBy { it.id }.ifEmpty { home.value }
        if (base.isNotEmpty()) play(base.shuffled().take(25), 0)
        else toast("No songs yet. Pull some music from Home first.")
    }

    private fun resolve(t: Track) = downloads.items.value.find { it.id == t.id } ?: t

    private fun hasRecentStreamVerification(track: Track): Boolean {
        if (track.localAudio != null) return true
        val verified = verifiedStreams[track.id] ?: return false
        if (System.currentTimeMillis() - verified.verifiedAtMs > 45_000L || track.audioUrl != verified.url) {
            verifiedStreams.remove(track.id)
            return false
        }
        return true
    }

    /** Resolve only providers with an explicit app-level permission decision and a reachable audio response. */
    private suspend fun verifiedTrackForPlayback(track: Track): Track? {
        val current = resolve(track)
        if (current.localAudio != null) return current
        if (current.providerId !in setOf("audius", "jamendo")) return null
        // The webpanel refreshes provider permissions and resolves a fresh URL for every attempt.
        val url = StreamResolver.resolve(current) ?: return null
        verifiedStreams[current.id] = VerifiedStream(url, System.currentTimeMillis())
        if (verifiedStreams.size > 100) {
            val cutoff = System.currentTimeMillis() - 45_000L
            verifiedStreams.entries.removeIf { it.value.verifiedAtMs < cutoff }
        }
        return current.copy(audioUrl = url, playbackStatus = TrackPlaybackStatus.PLAYABLE.name)
    }

    private fun Track.toItem(): MediaItem {
        val img = localImage ?: image
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playUrl())
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title)
                    .setArtist(displayArtist())
                    .setArtworkUri(img.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }).build()
            ).build()
    }

    fun play(list: List<Track>, index: Int) {
        if (controller == null) return toast("The player isn't ready yet. Try again in a moment.")
        if (list.isEmpty()) return
        viewModelScope.launch { startQueue(list, index) }
    }

    /** Verifies the selected song through the webpanel, then starts the queue. Returns true when playback started. */
    private suspend fun startQueue(list: List<Track>, index: Int): Boolean {
        val c = controller ?: run { toast("The player isn't ready yet. Try again in a moment."); return false }
        if (list.isEmpty()) return false
        val selectedIndex = index.coerceIn(0, list.lastIndex)
        val generation = ++playRequestGeneration
        val requestedQueue = list.toList()
        val verified = verifiedTrackForPlayback(requestedQueue[selectedIndex])
        if (generation != playRequestGeneration) return false
        if (verified == null) {
            toast("This track cannot be streamed right now. It may be restricted or unavailable.")
            return false
        }
        val readyQueue = requestedQueue.toMutableList().also { it[selectedIndex] = verified }
        // Commit queue/player state only after the selected item has passed the stream check.
        queue = readyQueue
        queueList.value = readyQueue
        autoIds.value = emptySet()
        autoFor = null
        c.setMediaItems(readyQueue.map { resolve(it).toItem() }, selectedIndex, 0L)
        c.prepare(); c.play()
        return true
    }

    /**
     * Tap on a song of a mixed list (Home, Search results, Trending): that song plays first and the next songs
     * are similar to it (same artist / related / same genre), not the rest of the mixed list.
     * Albums, playlists, Liked, Recent and Downloads still play in their own order with play().
     */
    fun playFrom(list: List<Track>, index: Int) {
        val t = list.getOrNull(index) ?: return
        if (autoplay.value && online.value) play(listOf(t), 0) else play(list, index)
    }

    /** Turns a webpanel result (Discord playlist / website search) into a streamable Track via /api/app/match. */
    private suspend fun matchWebsiteTrack(row: Track): Track? {
        if (row.providerId == "audius" || row.providerId == "jamendo") return row
        val m = BotWebApi.match(row.title, row.artist, row.duration) ?: return null
        return Track(
            id = m.id, title = row.title.ifBlank { m.title }, artist = m.artist.ifBlank { row.artist },
            image = row.image.ifBlank { m.image }, duration = if (m.duration > 0) m.duration else row.duration,
            providerId = m.provider, playbackStatus = TrackPlaybackStatus.PLAYABLE.name,
            attribution = if (m.provider == "jamendo") "Jamendo" else "Audius",
            providerTermsUrl = if (m.provider == "jamendo") "https://www.jamendo.com/legal/terms-of-use" else "https://audius.co/terms-of-service",
            versionLabel = "Streamed via NOVA webpanel",
        )
    }

    /** Tap on one song of a webpanel playlist / website result. */
    fun playWebsiteTrack(track: Track) = viewModelScope.launch {
        if (normalizeSongTitle(track.title).isBlank()) return@launch toast("This website result has no usable title.")
        val matched = matchWebsiteTrack(track)
            ?: return@launch toast("No licensed full-length stream is available for this song.")
        startQueue(listOf(matched), 0)
    }

    /** Plays a whole webpanel playlist: first playable song starts quickly, the rest is added in the background. */
    fun playWebsitePlaylist(tracks: List<Track>, shuffle: Boolean = false) = viewModelScope.launch {
        val source = (if (shuffle) tracks.shuffled() else tracks).take(50)
        if (source.isEmpty()) return@launch
        var started = false
        var generation = -1L
        val seen = mutableSetOf<String>()
        for (batch in source.chunked(4)) {
            if (started && generation != playRequestGeneration) return@launch   // user started something else
            val found = kotlinx.coroutines.coroutineScope {
                batch.map { row -> async { matchWebsiteTrack(row) } }.awaitAll()
            }.filterNotNull().filter { seen.add(it.id) }
            if (found.isEmpty()) continue
            if (!started) {
                started = startQueue(found, 0)
                generation = playRequestGeneration
            } else {
                val c = controller ?: return@launch
                for (t in found) {
                    val v = verifiedTrackForPlayback(t) ?: continue
                    if (generation != playRequestGeneration) return@launch
                    c.addMediaItem(v.toItem()); queue = queue + v; queueList.value = queue
                }
            }
        }
        if (!started) toast("No songs in this playlist have a licensed in-app stream yet.")
    }

    private fun normalizeSongTitle(value: String): String = value.lowercase(java.util.Locale.ROOT)
        .replace(Regex("\\([^)]*\\)|\\[[^]]*\\]"), " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex("\\s+"), " ")

    // ---------- Full player controls ----------
    fun tick() {
        val c = controller ?: return
        position.value = c.currentPosition.coerceAtLeast(0L)
        duration.value = c.duration.takeIf { it > 0 } ?: 0L
        queueIndex.value = c.currentMediaItemIndex
        persistPlaybackCheckpoint(c)
    }

    private var lastCheckpointAt = 0L
    private fun persistPlaybackCheckpoint(player: Player) {
        val now = System.currentTimeMillis()
        if (now - lastCheckpointAt < 2_000L) return
        lastCheckpointAt = now
        val snapshot = queue
        if (snapshot.isEmpty() || player.currentMediaItemIndex !in snapshot.indices) return
        runCatching {
            prefs.edit()
                .putString("playback_queue", json.encodeToString(snapshot))
                .putInt("playback_index", player.currentMediaItemIndex)
                .putLong("playback_position", player.currentPosition.coerceAtLeast(0L))
                .putBoolean("playback_was_playing", player.playWhenReady)
                .apply()
        }.onFailure { android.util.Log.w("NovaPlayback", "Could not persist playback checkpoint", it) }
    }

    fun seekTo(ms: Long) { controller?.seekTo(ms) }
    fun skipTo(index: Int) { controller?.let { it.seekToDefaultPosition(index); it.play() } }

    fun toggleShuffle() {
        val c = controller ?: return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        shuffleOn.value = c.shuffleModeEnabled
    }

    fun cycleRepeat() {
        val c = controller ?: return
        val m = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        c.repeatMode = m
        repeatMode.value = m
    }

    fun cycleBass() {
        val next = (bass.value + 1) % 4
        bass.value = next
        prefs.edit().putInt("bass", next).apply()
        toast("Bass: " + listOf("Off", "Low", "Medium", "High")[next])
    }

    fun cycleSpeed() {
        val c = controller ?: return
        val steps = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
        val next = steps[(steps.indexOf(speed.value) + 1).mod(steps.size)]
        c.setPlaybackSpeed(next)
        speed.value = next
    }

    fun setSleep(minutes: Int) {
        sleepJob?.cancel()
        sleepMinutes.value = minutes
        if (minutes > 0) sleepJob = viewModelScope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            sleepMinutes.value = 0
            toast("Sleep timer: music stopped")
        }
    }

    fun currentTrack(): Track? {
        val id = nowPlaying.value?.id ?: return null
        return queue.find { it.id == id } ?: liked.value.find { it.id == id } ?: recent.value.find { it.id == id }
    }

    /** "You might also like": more songs by the same artist. */
    suspend fun related(artist: String, excludeId: String): List<Track> {
        val base = (queue.find { it.id == excludeId } ?: liked.value.find { it.id == excludeId } ?: recent.value.find { it.id == excludeId })
        val similar = base?.let { runCatching { AudiusApi.similarTo(it, 10) }.getOrDefault(emptyList()) }.orEmpty()
        if (similar.isNotEmpty()) return similar
        return runCatching {
            AudiusApi.search(artist.trim()).filter { it.id != excludeId }.distinctBy { it.id }.take(10)
        }.getOrDefault(emptyList())
    }

    /** Plays the song right after the current one. */
    fun playNext(t: Track) = viewModelScope.launch {
        val c = controller ?: return@launch toast("The player isn't ready yet. Try again in a moment.")
        if (c.mediaItemCount == 0) return@launch play(listOf(t), 0)
        val verified = verifiedTrackForPlayback(t)
            ?: return@launch toast("This track is restricted or its audio stream is unavailable.")
        val at = (c.currentMediaItemIndex + 1).coerceIn(0, c.mediaItemCount)
        c.addMediaItem(at, verified.toItem())
        queue = queue.toMutableList().apply { add(at.coerceAtMost(size), verified) }
        queueList.value = queue
        toast("Playing next: ${t.title}")
    }

    /** Adds the song to the end of the queue only after an authorized stream is verified. */
    fun addToQueue(t: Track) = viewModelScope.launch {
        val c = controller ?: return@launch toast("The player isn't ready yet. Try again in a moment.")
        if (c.mediaItemCount == 0) return@launch play(listOf(t), 0)
        val verified = verifiedTrackForPlayback(t)
            ?: return@launch toast("This track is restricted or its audio stream is unavailable.")
        c.addMediaItem(verified.toItem())
        queue = queue + verified
        queueList.value = queue
        toast("Added to queue: ${t.title}")
    }

    fun shufflePlay(list: List<Track>) { if (list.isNotEmpty()) play(list.shuffled(), 0) }

    fun removeFromQueue(index: Int) {
        val c = controller ?: return
        if (index <= c.currentMediaItemIndex || index >= c.mediaItemCount) return
        c.removeMediaItem(index)
        queue = queue.toMutableList().apply { if (index in indices) removeAt(index) }
        queueList.value = queue
    }

    fun loadLyrics(title: String, artist: String) {
        lyricsJob?.cancel()
        lyrics.value = null
        if (title.isBlank()) return
        lyricsJob = viewModelScope.launch {
            lyricsLoading.value = true
            lyrics.value = LyricsApi.get(title, artist)
            lyricsLoading.value = false
        }
    }

    fun pausePlayback() { controller?.pause() }
    fun togglePlay() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNext() }
    /** Really goes to the next / previous SONG (the Previous button restarts the song after 3 seconds). */
    fun nextSong() { controller?.let { it.seekToNextMediaItem(); it.play() } }
    fun prevSong() { controller?.let { it.seekToPreviousMediaItem(); it.play() } }
    fun prev() { controller?.seekToPrevious() }

    // ---------- Downloads (Premium only) ----------
    fun download(t: Track) = viewModelScope.launch {
        if (!isPremium) return@launch toast("Downloads are for Premium users only.")
        if (!config.value.downloadsEnabled) return@launch toast("Downloads are turned off right now.")
        if (!t.downloadAllowed) return@launch toast("This song can't be downloaded.")
        downloading.update { it + t.id }
        runCatching { downloads.download(t) }
            .onSuccess { toast("Downloaded: ${t.title}") }
            .onFailure { toast("Download failed: ${it.message}") }
        downloading.update { it - t.id }
    }

    fun removeDownload(t: Track) = downloads.delete(t)

    // ---------- Playlists ----------
    suspend fun loadPlaylists() {
        val uid = currentUserId() ?: return
        playlistsLoading.value = true
        runCatching {
            Supa.client.from("playlists").select { filter { eq("owner_id", uid) } }.decodeList<Playlist>()
        }.onSuccess { myPlaylists.value = it; prefs.edit().putString("my_playlists", json.encodeToString(it)).apply() }
            .onFailure { if (online.value) toast("Couldn't load your playlists: ${it.message?.take(100)}") }
        playlistsLoading.value = false
    }

    suspend fun loadPublic() {
        // The website panel is the single public-playlist source for the Android client.
        // It merges Discord and Supabase public playlists and supplies their cover/banner URLs.
        val websiteRows = BotWebApi.publicPlaylists()
        publicPlaylists.value = websiteRows
            .distinctBy { it.id }
            .sortedWith(compareByDescending<Playlist> { it.official }.thenBy { it.name.lowercase() })
    }

    fun refreshPlaylists() = viewModelScope.launch { loadPlaylists(); loadPublic() }

    fun refreshPublic() = viewModelScope.launch { loadPublic() }

    /** Change a playlist's name, cover (GIF is fine) and background (GIF is fine). */
    suspend fun savePlaylistLook(pl: Playlist, name: String, cover: String, bg: String): Playlist? {
        val r = runCatching {
            Supa.client.from("playlists").update({
                set("name", name); set("cover_url", cover); set("bg_url", bg)
            }) { filter { eq("id", pl.id) } }
            Supa.client.from("playlists").select { filter { eq("id", pl.id) } }.decodeSingle<Playlist>()
        }
        r.onFailure { toast(it.message?.take(120) ?: "Couldn't save changes.") }
        loadPlaylists(); loadPublic()
        return r.getOrNull()
    }

    /** Yellow "Official playlist" tick: owner only (the server checks this too). */
    fun setOfficial(pl: Playlist, v: Boolean) = viewModelScope.launch {
        runCatching { Supa.client.from("playlists").update({ set("official", v) }) { filter { eq("id", pl.id) } } }
            .onSuccess { toast(if (v) "Official tick granted" else "Official tick removed"); loadPublic(); loadPlaylists() }
            .onFailure { toast(it.message?.take(120) ?: "Something went wrong.") }
    }

    /** Uploads a cover / background photo (GIFs stay animated) and returns its public link. */
    suspend fun uploadImage(uri: Uri): String? = withContext(Dispatchers.IO) {
        val uid = currentUserId() ?: run { toast("Please log in again."); return@withContext null }
        runCatching {
            val resolver = ctx.contentResolver
            val mime = resolver.getType(uri) ?: "image/jpeg"
            val raw = resolver.openInputStream(uri)!!.use { it.readBytes() }
            val isGif = mime == "image/gif"
            if (isGif && raw.size > 8 * 1024 * 1024) error("That GIF is bigger than 8 MB.")
            val (bytes, ext) = if (isGif) raw to "gif" else {
                // Shrink big photos so they upload and load fast
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
                val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?: error("That file isn't a picture.")
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray() to "jpg"
            }
            val path = "$uid/${java.util.UUID.randomUUID()}.$ext"
            val bucket = Supa.client.storage.from("covers")
            bucket.upload(path, bytes)
            bucket.publicUrl(path)
        }.onFailure { toast("Upload failed: ${it.message?.take(100)}") }.getOrNull()
    }

    suspend fun createPlaylist(name: String, wantPublic: Boolean, cover: String = "", bg: String = ""): Boolean {
        val uid = currentUserId() ?: run { toast("Please log in again."); return false }
        val owner = profile.value?.discordName ?: ""
        val makePublic = wantPublic && isPremium

        suspend fun insert() = runCatching {
            Supa.client.from("playlists").insert(NewPlaylist(uid, owner, name, makePublic, cover, bg))
        }

        var r = insert()
        if (r.isFailure) {
            // Most common cause: the profile row doesn't exist yet. Create it and try once more.
            ensureProfileRow()
            r = insert()
        }
        r.onSuccess { toast("Playlist created"); loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(140) ?: "Couldn't create the playlist.") }
        return r.isSuccess
    }

    fun setPublic(pl: Playlist, v: Boolean) = viewModelScope.launch {
        if (!isPremium) return@launch toast("Public playlists are for Premium users only.")
        runCatching { Supa.client.from("playlists").update({ set("is_public", v) }) { filter { eq("id", pl.id) } } }
            .onSuccess { loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(120) ?: "Something went wrong.") }
    }

    fun deletePlaylist(pl: Playlist) = viewModelScope.launch {
        runCatching { Supa.client.from("playlists").delete { filter { eq("id", pl.id) } } }
            .onSuccess { toast("Playlist deleted"); loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(120) ?: "Couldn't delete the playlist.") }
    }

    fun addToPlaylist(pl: Playlist, t: Track) = viewModelScope.launch {
        runCatching {
            Supa.client.from("playlist_tracks").insert(
                PlaylistTrack(pl.id, t.id, t.title, t.artist, t.image, t.audioUrl, t.downloadUrl, t.downloadAllowed)
            )
        }.onSuccess { toast("Added to ${pl.name}"); playlistVersion.update { it + 1 } }
            .onFailure {
                val dup = it.message?.contains("duplicate", ignoreCase = true) == true
                toast(if (dup) "That song is already in this playlist." else "Couldn't add the song: ${it.message?.take(100)}")
            }
    }

    /** Webpanel playlist (Discord or public app playlist): fresh name / cover / banner + songs. */
    suspend fun webPlaylist(id: String): Pair<BotWebApi.BotPlaylistInfo?, List<Track>> {
        val (info, rows) = BotWebApi.playlistDetail(id)
        val tracks = rows.map { row ->
            val direct = row.provider == "audius" || row.provider == "jamendo"
            Track(
                id = if (direct && row.trackId.isNotBlank()) row.trackId else row.id,
                title = row.title, artist = row.displayArtist, image = row.displayArt, audioUrl = "",
                duration = row.duration,
                // Public app playlists store real provider ids -> playable straight away via /api/app/resolve.
                // Discord playlist songs only have a YouTube/Spotify-style link -> matched on tap via /api/app/match.
                providerId = if (direct) row.provider else "discord-web-metadata",
                playbackStatus = (if (direct) TrackPlaybackStatus.PLAYABLE else TrackPlaybackStatus.METADATA_ONLY).name,
                versionLabel = if (direct) "Public playlist" else "Website playlist result",
                attributionUrl = row.uri,
            )
        }.filterNot { it.isOldPreview() }
        return info to tracks
    }

    suspend fun playlistTracks(id: String): List<Track> = runCatching {
        if (id.startsWith("discord:") || id.startsWith("webpanel:")) {
            webPlaylist(id).second
        } else {
            Supa.client.from("playlist_tracks").select {
                filter { eq("playlist_id", id) }
                order("added_at", Order.ASCENDING)
            }.decodeList<PlaylistTrack>().map { it.toTrack() }.filterNot { it.isOldPreview() }
        }
    }.getOrElse {
        toast("Couldn't load the songs in this playlist: ${it.message?.take(100)}")
        emptyList()
    }

    fun removeFromPlaylist(plId: String, trackId: String) = viewModelScope.launch {
        runCatching {
            Supa.client.from("playlist_tracks").delete {
                filter { eq("playlist_id", plId); eq("track_id", trackId) }
            }
        }.onSuccess { toast("Removed from playlist"); playlistVersion.update { it + 1 } }
            .onFailure { toast("Couldn't remove the song: ${it.message?.take(100)}") }
    }

    // ---------- Owner panel ----------
    fun loadUsers() = viewModelScope.launch {
        runCatching { Supa.client.from("profiles").select { limit(500) }.decodeList<Profile>() }
            .onSuccess { users.value = it }
            .onFailure { toast("Couldn't load users: ${it.message?.take(100)}") }
    }

    /** days = null -> remove premium */
    fun grantPremium(u: Profile, days: Int?) = viewModelScope.launch {
        val iso = days?.let {
            val base = maxOf(Instant.now(), u.premiumInstant() ?: Instant.EPOCH)
            base.plus(it.toLong(), ChronoUnit.DAYS).toString()
        }
        updateUser(u.id) { if (iso == null) setToNull("premium_until") else set("premium_until", iso) }
    }

    fun setBanned(u: Profile, v: Boolean) = viewModelScope.launch { updateUser(u.id) { set("banned", v) } }

    private suspend fun updateUser(id: String, block: io.github.jan.supabase.postgrest.query.PostgrestUpdate.() -> Unit) {
        runCatching { Supa.client.from("profiles").update(block) { filter { eq("id", id) } } }
            .onSuccess { toast("Updated"); loadUsers() }
            .onFailure { toast("Failed: ${it.message?.take(100)}") }
    }

    fun saveConfig(c: AppConfig) = viewModelScope.launch {
        runCatching { Supa.client.from("app_config").update(c) { filter { eq("id", 1) } } }
            .onSuccess { config.value = c; toast("Saved") }
            .onFailure { toast("Failed: ${it.message?.take(100)}") }
    }
}
