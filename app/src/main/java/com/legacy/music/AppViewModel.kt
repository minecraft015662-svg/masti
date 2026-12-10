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
    /** Public playlists of the Discord bot (shown with a "Discord" label). */
    val discordPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    /** Songs found by the bot's own search (the same list its web panel shows). */
    val botResults = MutableStateFlow<List<Track>>(emptyList())
    private var discordJob: Job? = null
    private var discordLoadedAt = 0L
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
    private val streamRetryCounts = mutableMapOf<String, Int>()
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
        BotApi.token = prefs.getString("panel_token", "")!!
        if (BotApi.token.isBlank()) authState.value = AuthState.LoggedOut
        else { authState.value = AuthState.In; viewModelScope.launch { kotlinx.coroutines.yield(); refreshAll() } }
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
    /** Videos shown in the visible YouTube player (empty = closed). */
    val ytOpen = kotlinx.coroutines.flow.MutableStateFlow<List<YtVideo>>(emptyList())

    private fun b64(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.URL_SAFE or android.util.Base64.NO_PADDING or android.util.Base64.NO_WRAP)

    fun loginDiscord() {
        val verifier = b64(ByteArray(32).also { java.security.SecureRandom().nextBytes(it) })
        prefs.edit().putString("pkce", verifier).apply()
        val challenge = b64(java.security.MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        runCatching {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(BotConfig.BASE_URL + "/api/app/login?c=" + challenge))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { toast("No browser found for login.") }
    }

    fun handleLink(uri: Uri?) {
        if (uri?.scheme != "legacymusic" || uri.host != "panel") return
        val code = uri.getQueryParameter("code") ?: return
        val verifier = prefs.getString("pkce", null) ?: return
        viewModelScope.launch {
            val token = BotApi.exchange(code, verifier) ?: return@launch toast("Login failed. Please try again.")
            BotApi.token = token
            prefs.edit().putString("panel_token", token).remove("pkce").apply()
            authState.value = AuthState.In
            refreshAll()
        }
    }

    fun logout() = viewModelScope.launch {
        BotApi.token = ""
        prefs.edit().remove("panel_token").remove("profile").remove("my_playlists").apply()
        profile.value = null
        myPlaylists.value = emptyList()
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

    private fun currentUserId(): String? = profile.value?.id

    private suspend fun loadProfile() {
        val me = BotApi.me() ?: return
        val p = Profile(
            id = me.id, discordName = me.name, avatarUrl = me.avatar.ifBlank { null },
            premiumUntil = if (me.premiumUntil > 0) java.time.Instant.ofEpochSecond(me.premiumUntil).toString() else null,
        )
        profile.value = p
        profileSynced.value = true
        profileError.value = null
        prefs.edit().putString("profile", json.encodeToString(p)).apply()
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
        exactMatchResults.value = emptyList()
        discoveryResults.value = emptyList()
        mainstreamCatalogResults.value = emptyList()
        botResults.value = emptyList()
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
            exactMatchResults.value = emptyList()
            discoveryResults.value = emptyList()
            mainstreamCatalogResults.value = emptyList()
            searchDiagnostics.value = emptyMap()
            searchProviderErrors.value = emptyMap()
            missingSongs.value = emptyList()
            artistResults.value = emptyList()
            albumResults.value = emptyList()
            botResults.value = emptyList()
            // The Discord bot's own search runs in parallel; its list is shown on top, labelled "Discord".
            launch {
                val fromBot = BotApi.search(query)
                if (isActive) botResults.value = fromBot
            }
            // Publish song/catalog hits as soon as the central search finishes. Artist and album
            // discovery are supplemental requests and must not hold mainstream metadata rows back.
            val songResult = runCatching { musicRepository.search(query) }
            if (!isActive) return@launch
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
                            toast("Skipping ${current.title}: its stream is unavailable or restricted.")
                            val updated = queue.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                            queue = updated
                            queueList.value = updated
                            if (c.mediaItemCount > 1) c.removeMediaItem(index) else c.clearMediaItems()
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
                // First retry this Audius track on another official node; only then advance the queue.
                if (recoveringPlayback) return
                recoveringPlayback = true
                viewModelScope.launch {
                    try {
                    val index = c.currentMediaItemIndex
                    val current = queue.getOrNull(index)
                    val offline = !online.value
                    if (!offline && current != null && current.localAudio == null && current.providerId == "audius") {
                        val attempts = streamRetryCounts[current.id] ?: 0
                        if (attempts < 2) {
                            streamRetryCounts[current.id] = attempts + 1
                            val failed = c.currentMediaItem?.localConfiguration?.uri?.toString().orEmpty()
                            val alternative = AudiusApi.resolveAlternativeStream(current, failed)
                            if (alternative != null && index in queue.indices) {
                                val repaired = current.copy(audioUrl = alternative, playbackStatus = TrackPlaybackStatus.PLAYABLE.name)
                                verifiedStreams[current.id] = VerifiedStream(alternative, System.currentTimeMillis())
                                queue = queue.toMutableList().also { it[index] = repaired }
                                queueList.value = queue
                                val resumeAt = c.currentPosition.coerceAtLeast(0L)
                                c.replaceMediaItem(index, repaired.toItem())
                                c.seekTo(index, resumeAt)
                                c.prepare(); c.play()
                                toast("Reconnecting this track through another Audius stream node…")
                                return@launch
                            }
                        }
                    }
                    if (c.hasNextMediaItem()) {
                        toast(if (offline) "No internet: skipping songs that aren't downloaded." else "This stream is unavailable here; trying the next queue item.")
                        c.seekToNext(); c.prepare(); c.play()
                    } else if (autoplay.value && !offline) {
                        toast("Couldn't play that song, finding similar songs...")
                        autoJob?.join()
                        autoFor = null
                        maybeAutoplay(c)
                        autoJob?.join()
                        if (c.hasNextMediaItem()) { c.seekToNext(); c.prepare(); c.play() }
                    } else {
                        toast(if (offline) "You are offline. Only downloaded songs can play." else "This track is unavailable or restricted by its creator.")
                    }
                    } finally {
                        recoveringPlayback = false
                    }
                }
            }
        })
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
        if (current.providerId == "jamendo") return current.takeIf { it.audioUrl.startsWith("https://") }
        if (current.providerId != "audius") return null
        // StreamResolver refreshes current provider rights/eligibility before it probes the stream.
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
        if (list.isEmpty()) return
        val firstPick = list[index.coerceIn(0, list.lastIndex)]
        if (firstPick.isDiscordTrack) { launchDiscord(listOf(firstPick)); return }
        discordJob?.cancel()
        val c = controller ?: return toast("The player isn't ready yet. Try again in a moment.")
        val selectedIndex = index.coerceIn(0, list.lastIndex)
        val generation = ++playRequestGeneration
        val requestedQueue = list.toList()
        viewModelScope.launch {
            val verified = verifiedTrackForPlayback(requestedQueue[selectedIndex])
            if (generation != playRequestGeneration) return@launch
            if (verified == null) {
                toast("This track cannot be streamed right now. It may be restricted or unavailable.")
                return@launch
            }
            val readyQueue = requestedQueue.toMutableList().also { it[selectedIndex] = verified }
            if (generation != playRequestGeneration) return@launch
            // Commit queue/player state only after the selected item has passed the stream check.
            queue = readyQueue
            queueList.value = readyQueue
            streamRetryCounts.remove(verified.id)
            autoIds.value = emptySet()
            autoFor = null
            c.setMediaItems(readyQueue.map { resolve(it).toItem() }, selectedIndex, 0L)
            c.prepare(); c.play()
        }
    }

    // ---------- Discord bot link ----------
    /** Play / Shuffle of a Discord playlist: tries the first few songs until one has a licensed copy. */
    fun playDiscordList(tracks: List<Track>, shuffle: Boolean) =
        launchDiscord((if (shuffle) tracks.shuffled() else tracks).filter { it.isDiscordTrack }.take(50))

    /**
     * Songs of the Discord bot come from YouTube / SoundCloud / Spotify, which the app does not stream.
     * The app lists them, and on tap looks for a licensed copy of the same song in its own catalogs.
     */
    private fun launchDiscord(order: List<Track>) {
        discordJob?.cancel()
        if (order.isEmpty()) return
        discordJob = viewModelScope.launch {
            val first = order.first()
            // one tapped song: play it in the app's own player when a licensed copy exists
            if (order.size == 1) {
                toast("Loading \"${first.title}\"...")
                val match = findLicensedCopy(first)
                if (!isActive) return@launch
                if (match != null) { discordJob = null; play(listOf(match), 0); return@launch }
            }
            var list = order.filter { it.id.startsWith("discord_yt_") }
                .map { YtVideo(it.id.removePrefix("discord_yt_"), it.title, it.artist, it.image) }
            if (list.isEmpty()) list = runCatching { YouTubeApi.search("${first.title} ${first.artist}") }.getOrDefault(emptyList()).take(1)
            if (list.isNotEmpty()) { controller?.pause(); ytOpen.value = list }
            else toast("This song could not be played.")
        }
    }

    private suspend fun findLicensedCopy(t: Track): Track? {
        val q = "${t.title} ${t.artist}".trim()
        fun fits(title: String) = SongMatcher.scoreQueryTitle(t.title, title) >= 70
        val hybrid = runCatching { musicRepository.search(q) }.getOrNull()
        if (hybrid != null) {
            val ok = { m: MatchedSong -> m.status == TrackPlaybackStatus.PLAYABLE && fits(m.track.title) }
            hybrid.exactMatches.firstOrNull(ok)?.let { return it.track }
            hybrid.discoveryResults.filter(ok).maxByOrNull { it.score }?.let { return it.track }
        }
        return runCatching { JamendoApi.search(q) }.getOrDefault(emptyList()).firstOrNull { fits(it.title) }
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

    // ---------- Full player controls ----------
    fun tick() {
        val c = controller ?: return
        position.value = c.currentPosition.coerceAtLeast(0L)
        duration.value = c.duration.takeIf { it > 0 } ?: 0L
        queueIndex.value = c.currentMediaItemIndex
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
        playlistsLoading.value = true
        val mine = BotApi.myPlaylists()
        if (mine != null) myPlaylists.value = mine
        else if (online.value) toast("Couldn't load your playlists. Please log in again if this continues.")
        playlistsLoading.value = false
    }

    suspend fun loadPublic() {
        publicPlaylists.value = emptyList()
        loadDiscordPlaylists(force = true)
    }

    private suspend fun loadDiscordPlaylists(force: Boolean = false) {
        if (!BotConfig.enabled) return
        val now = System.currentTimeMillis()
        if (!force && discordPlaylists.value.isNotEmpty() && now - discordLoadedAt < 20_000L) return
        val list = BotApi.playlists()
        if (list.isNotEmpty()) { discordPlaylists.value = list; discordLoadedAt = now }
    }

    fun refreshDiscord() = viewModelScope.launch { loadDiscordPlaylists(force = true) }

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
        if (BotApi.token.isNotBlank()) { 
            val err = BotApi.edit("create", "name" to name, "public" to wantPublic)
            toast(err ?: "Playlist created"); if (err == null) loadPlaylists(); return err == null }
        val uid = currentUserId() ?: run { toast("Please log in again."); return false }
        val owner = profile.value?.discordName ?: ""
        val makePublic = wantPublic && isPremium

        suspend fun insert() = runCatching {
            Supa.client.from("playlists").insert(NewPlaylist(uid, owner, name, makePublic, cover, bg))
        }

        var r = insert()
        if (r.isFailure) {
            // Most common cause: the profile row doesn't exist yet. Create it and try once more.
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

    /** Song waiting for the user to pick a playlist. */
    val addTarget = kotlinx.coroutines.flow.MutableStateFlow<Track?>(null)

    private fun panelEdit(act: String, done: String, vararg fields: Pair<String, Any>) = viewModelScope.launch {
        val err = BotApi.edit(act, *fields)
        toast(err ?: done)
        if (err == null) { loadPlaylists(); playlistVersion.update { it + 1 } }
    }

    fun removeAt(pl: Playlist, index: Int) = panelEdit("remove", "Removed from playlist", "code" to pl.id.substringAfter(':'), "index" to index)

    fun deletePlaylist(pl: Playlist) = viewModelScope.launch {
        if (pl.isDiscord) { panelEdit("delete", "Playlist deleted", "code" to pl.id.substringAfter(':')); return@launch }
        runCatching { Supa.client.from("playlists").delete { filter { eq("id", pl.id) } } }
            .onSuccess { toast("Playlist deleted"); loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(120) ?: "Couldn't delete the playlist.") }
    }

    fun addToPlaylist(pl: Playlist, t: Track) = viewModelScope.launch {
        if (pl.isDiscord) {
            var uri = if (t.isDiscordTrack) t.downloadUrl else ""
            if (uri.isBlank()) {
                val id = if (t.id.startsWith("discord_yt_")) t.id.removePrefix("discord_yt_")
                    else runCatching { YouTubeApi.search("${t.title} ${t.artist}").firstOrNull()?.id }.getOrNull()
                if (id == null) { toast("Could not find a link for this song."); return@launch }
                uri = "https://www.youtube.com/watch?v=$id"
            }
            panelEdit("add", "Added to ${pl.name}", "code" to pl.id.substringAfter(':'), "uri" to uri,
                "title" to t.title, "author" to t.artist, "art" to t.image, "duration" to t.duration)
            return@launch
        }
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

    suspend fun playlistTracks(id: String): List<Track> = if (id.startsWith(DISCORD_ID_PREFIX)) {
        BotApi.playlistTracks(id.removePrefix(DISCORD_ID_PREFIX))
    } else runCatching {
        Supa.client.from("playlist_tracks").select {
            filter { eq("playlist_id", id) }
            order("added_at", Order.ASCENDING)
        }.decodeList<PlaylistTrack>().map { it.toTrack() }.filterNot { it.isOldPreview() }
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
