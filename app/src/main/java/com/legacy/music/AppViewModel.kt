package com.legacy.music

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.Discord
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
    val config = MutableStateFlow(AppConfig())
    val home = MutableStateFlow<List<Track>>(emptyList())
    val results = MutableStateFlow<List<Track>>(emptyList())
    val hits = MutableStateFlow<List<Track>>(emptyList())
    val myPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val publicPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    val users = MutableStateFlow<List<Profile>>(emptyList())
    val downloading = MutableStateFlow<Set<String>>(emptySet())
    val nowPlaying = MutableStateFlow<Now?>(null)
    val message = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val recent = MutableStateFlow<List<Track>>(emptyList())
    val liked = MutableStateFlow<List<Track>>(emptyList())
    val theme = MutableStateFlow(prefs.getInt("theme", 0))   // 0 Auto, 1 Dark, 2 White, 3 AMOLED
    val plays = MutableStateFlow(prefs.getInt("plays", 0))
    val position = MutableStateFlow(0L)
    val duration = MutableStateFlow(0L)
    val shuffleOn = MutableStateFlow(false)
    val repeatMode = MutableStateFlow(Player.REPEAT_MODE_OFF)
    val speed = MutableStateFlow(1f)
    val sleepMinutes = MutableStateFlow(0)
    val queueList = MutableStateFlow<List<Track>>(emptyList())
    val queueIndex = MutableStateFlow(0)
    private var sleepJob: Job? = null
    private var queue: List<Track> = emptyList()
    private var lastId: String? = null

    private var controller: MediaController? = null

    val isPremium get() = profile.value?.isPremium == true
    private fun toast(s: String) { message.tryEmit(s) }

    private fun loadList(key: String): List<Track> =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<List<Track>>(it) }.getOrNull() } ?: emptyList()

    private fun saveList(key: String, l: List<Track>) = prefs.edit().putString(key, json.encodeToString(l)).apply()

    init {
        recent.value = loadList("recent")
        liked.value = loadList("liked")
        connectPlayer()
        // Offline start: purani profile cache se (premium_until check offline bhi chalta hai)
        prefs.getString("profile", null)?.let {
            profile.value = runCatching { json.decodeFromString<Profile>(it) }.getOrNull()
        }
        viewModelScope.launch {
            Supa.client.auth.sessionStatus.collect { s ->
                when (s) {
                    is SessionStatus.Authenticated -> { authState.value = AuthState.In; refreshAll() }
                    is SessionStatus.NotAuthenticated -> {
                        profile.value = null
                        prefs.edit().remove("profile").apply()
                        authState.value = AuthState.LoggedOut
                    }
                    else -> if (profile.value != null) authState.value = AuthState.In
                }
            }
        }
    }

    // ---------- Auth ----------
    fun loginDiscord() = viewModelScope.launch {
        runCatching { Supa.client.auth.signInWith(Discord) }
            .onFailure { toast("Login fail: ${it.message}") }
    }

    fun logout() = viewModelScope.launch {
        runCatching { Supa.client.auth.signOut() }
        downloads.clearAll()
        controller?.stop()
        authState.value = AuthState.LoggedOut
    }

    fun refreshAll() = viewModelScope.launch {
        loadProfile(); loadConfig(); loadHome(); loadHits(); loadPlaylists(); loadPublic()
    }

    private suspend fun loadProfile() {
        val uid = Supa.client.auth.currentUserOrNull()?.id ?: return
        runCatching {
            Supa.client.from("profiles").select { filter { eq("id", uid) } }.decodeSingle<Profile>()
        }.onSuccess {
            profile.value = it
            prefs.edit().putString("profile", json.encodeToString(it)).apply()
            if (it.banned) { toast("Account banned"); logout() }
        }.onFailure {
            toast("Profile nahi mili. Supabase me fix_profile.sql chalao.")
        }
    }

    private suspend fun loadConfig() {
        runCatching {
            Supa.client.from("app_config").select { filter { eq("id", 1) } }.decodeSingle<AppConfig>()
        }.onSuccess { config.value = it }
    }

    // ---------- Music ----------
    suspend fun loadHome() {
        runCatching { JamendoApi.india().ifEmpty { JamendoApi.popular() } }.onSuccess { home.value = it }
            .onFailure { toast("Internet check karo") }
    }

    suspend fun loadHits() {
        runCatching { ItunesApi.search("bollywood hits", 15) + ItunesApi.search("punjabi hits", 15) }
            .onSuccess { hits.value = it }
    }

    fun search(q: String) = viewModelScope.launch {
        if (q.isBlank()) return@launch
        val a = async { runCatching { JamendoApi.search(q) } }
        val b = async { runCatching { ItunesApi.search(q) } }
        val ra = a.await()
        val rb = b.await()
        val merged = rb.getOrDefault(emptyList()) + ra.getOrDefault(emptyList())
        if (merged.isEmpty()) toast("Kuch nahi mila ya internet check karo") else results.value = merged
    }

    // ---------- Player ----------
    private fun connectPlayer() = viewModelScope.launch {
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val c = MediaController.Builder(ctx, token).buildAsync().await()
        controller = c
        c.addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) = sync(player)
        })
    }

    private fun sync(p: Player) {
        val m = p.currentMediaItem?.mediaMetadata
        val id = p.currentMediaItem?.mediaId
        queueIndex.value = p.currentMediaItemIndex
        nowPlaying.value = m?.let {
            Now(id ?: "", it.title?.toString() ?: "", it.artist?.toString() ?: "", it.artworkUri?.toString() ?: "", p.isPlaying)
        }
        if (id != null && id != lastId) {
            lastId = id
            queue.find { it.id == id }?.let { noteRecent(it) }
        }
    }

    private fun noteRecent(t: Track) {
        recent.value = (listOf(t) + recent.value.filter { it.id != t.id }).take(20)
        saveList("recent", recent.value)
        plays.value += 1
        prefs.edit().putInt("plays", plays.value).apply()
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
    }

    private fun resolve(t: Track) = downloads.items.value.find { it.id == t.id } ?: t

    private fun Track.toItem(): MediaItem {
        val img = localImage ?: image
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(localAudio ?: audioUrl)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title).setArtist(artist)
                    .setArtworkUri(img.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }).build()
            ).build()
    }

    fun play(list: List<Track>, index: Int) {
        val c = controller ?: return toast("Player ready nahi hai")
        queue = list
        queueList.value = list
        c.setMediaItems(list.map { resolve(it).toItem() }, index, 0L)
        c.prepare(); c.play()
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
            toast("Sleep timer: music band ho gaya")
        }
    }

    fun currentTrack(): Track? {
        val id = nowPlaying.value?.id ?: return null
        return queue.find { it.id == id } ?: liked.value.find { it.id == id } ?: recent.value.find { it.id == id }
    }

    /** "You might also like": usi artist ke aur gaane. */
    suspend fun related(artist: String, excludeId: String): List<Track> = runCatching {
        val name = artist.substringBefore(" •").trim()
        (ItunesApi.search(name, 8) + JamendoApi.search(name))
            .filter { it.id != excludeId }.distinctBy { it.id }.take(10)
    }.getOrDefault(emptyList())

    fun togglePlay() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNext() }
    fun prev() { controller?.seekToPrevious() }

    // ---------- Downloads (Premium only) ----------
    fun download(t: Track) = viewModelScope.launch {
        if (!isPremium) return@launch toast("Download sirf Premium users ke liye hai")
        if (!config.value.downloadsEnabled) return@launch toast("Downloads abhi band hain")
        if (!t.downloadAllowed) return@launch toast("Is song ka download allowed nahi hai")
        downloading.update { it + t.id }
        runCatching { downloads.download(t) }
            .onSuccess { toast("Downloaded: ${t.title}") }
            .onFailure { toast("Download fail: ${it.message}") }
        downloading.update { it - t.id }
    }

    fun removeDownload(t: Track) = downloads.delete(t)

    // ---------- Playlists ----------
    suspend fun loadPlaylists() {
        val uid = profile.value?.id ?: return
        runCatching {
            Supa.client.from("playlists").select { filter { eq("owner_id", uid) } }.decodeList<Playlist>()
        }.onSuccess { myPlaylists.value = it }
    }

    suspend fun loadPublic() {
        runCatching {
            Supa.client.from("playlists").select { filter { eq("is_public", true) }; limit(50) }.decodeList<Playlist>()
        }.onSuccess { publicPlaylists.value = it.sortedByDescending { p -> p.official } }
    }

    fun refreshPublic() = viewModelScope.launch { loadPublic() }

    /** Playlist ka naam, cover (GIF ok) aur background (GIF ok) badlo. */
    suspend fun savePlaylistLook(pl: Playlist, name: String, cover: String, bg: String): Playlist? {
        val r = runCatching {
            Supa.client.from("playlists").update({
                set("name", name); set("cover_url", cover); set("bg_url", bg)
            }) { filter { eq("id", pl.id) } }
            Supa.client.from("playlists").select { filter { eq("id", pl.id) } }.decodeSingle<Playlist>()
        }
        r.onFailure { toast(it.message?.take(120) ?: "Save fail") }
        loadPlaylists(); loadPublic()
        return r.getOrNull()
    }

    /** Yellow "Official playlist" tick: sirf owner (server bhi check karta hai). */
    fun setOfficial(pl: Playlist, v: Boolean) = viewModelScope.launch {
        runCatching { Supa.client.from("playlists").update({ set("official", v) }) { filter { eq("id", pl.id) } } }
            .onSuccess { toast(if (v) "Official tick diya" else "Official tick hataya"); loadPublic(); loadPlaylists() }
            .onFailure { toast(it.message?.take(120) ?: "Error") }
    }

    fun createPlaylist(name: String, wantPublic: Boolean) = viewModelScope.launch {
        val p = profile.value ?: return@launch
        runCatching {
            Supa.client.from("playlists").insert(NewPlaylist(p.id, p.discordName ?: "", name, wantPublic && p.isPremium))
        }.onSuccess { loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(120) ?: "Playlist nahi bani") }
    }

    fun setPublic(pl: Playlist, v: Boolean) = viewModelScope.launch {
        if (!isPremium) return@launch toast("Public playlist sirf Premium ke liye")
        runCatching { Supa.client.from("playlists").update({ set("is_public", v) }) { filter { eq("id", pl.id) } } }
            .onSuccess { loadPlaylists(); loadPublic() }
            .onFailure { toast(it.message?.take(120) ?: "Error") }
    }

    fun deletePlaylist(pl: Playlist) = viewModelScope.launch {
        runCatching { Supa.client.from("playlists").delete { filter { eq("id", pl.id) } } }
            .onSuccess { loadPlaylists(); loadPublic() }
    }

    fun addToPlaylist(pl: Playlist, t: Track) = viewModelScope.launch {
        runCatching {
            Supa.client.from("playlist_tracks").insert(
                PlaylistTrack(pl.id, t.id, t.title, t.artist, t.image, t.audioUrl, t.downloadUrl, t.downloadAllowed)
            )
        }.onSuccess { toast("Added to ${pl.name}") }
            .onFailure { toast("Already is playlist me hai ya error aaya") }
    }

    suspend fun playlistTracks(id: String): List<Track> = runCatching {
        Supa.client.from("playlist_tracks").select { filter { eq("playlist_id", id) } }
            .decodeList<PlaylistTrack>().map { it.toTrack() }
    }.getOrDefault(emptyList())

    fun removeFromPlaylist(plId: String, trackId: String) = viewModelScope.launch {
        runCatching {
            Supa.client.from("playlist_tracks").delete {
                filter { eq("playlist_id", plId); eq("track_id", trackId) }
            }
        }
    }

    // ---------- Owner panel ----------
    fun loadUsers() = viewModelScope.launch {
        runCatching { Supa.client.from("profiles").select { limit(500) }.decodeList<Profile>() }
            .onSuccess { users.value = it }
            .onFailure { toast("Users load fail: ${it.message?.take(100)}") }
    }

    /** days = null -> premium hata do */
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
            .onFailure { toast("Fail: ${it.message?.take(100)}") }
    }

    fun saveConfig(c: AppConfig) = viewModelScope.launch {
        runCatching { Supa.client.from("app_config").update(c) { filter { eq("id", 1) } } }
            .onSuccess { config.value = c; toast("Saved") }
            .onFailure { toast("Fail: ${it.message?.take(100)}") }
    }
}
