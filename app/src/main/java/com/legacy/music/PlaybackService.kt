package com.legacy.music

import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.media.audiofx.BassBoost
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/** Background playback and notification controls. No ads. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var cache: SimpleCache? = null
    private var bassBoost: BassBoost? = null
    private var ytBridge: YoutubeAudioBridge? = null
    private val prefs by lazy { getSharedPreferences("legacy", MODE_PRIVATE) }
    // Held in a field: SharedPreferences keeps only a weak reference to listeners
    private val bassListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "bass") applyBass() }

    private fun applyBass() {
        val level = prefs.getInt("bass", 0).coerceIn(0, 3)
        runCatching {
            bassBoost?.let {
                it.setStrength((level * 333).toShort())
                it.enabled = level > 0
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Streams redirect to other hosts, so redirects (also across protocols) must be allowed.
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        // Songs you already heard are kept (up to 300 MB) so replaying them is instant and uses no data
        val audioCache = SimpleCache(File(cacheDir, "audio"), LeastRecentlyUsedCacheEvictor(300L * 1024 * 1024), StandaloneDatabaseProvider(this))
        cache = audioCache
        val cached = CacheDataSource.Factory()
            .setCache(audioCache)
            .setUpstreamDataSourceFactory(http)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        // DefaultDataSource sends file:// (downloaded songs) to the file reader and http(s) to the cached network source.
        // Only streamed songs go through the cache, so downloads are not stored twice.
        val dataSources = DefaultDataSource.Factory(this, cached)
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(dataSources))
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        val audioSession = (getSystemService(AUDIO_SERVICE) as AudioManager).generateAudioSessionId()
        player.setAudioSessionId(audioSession)
        // Some phones have no bass effect; playback must still work there
        bassBoost = runCatching { BassBoost(0, audioSession) }.getOrNull()
        applyBass()
        prefs.registerOnSharedPreferenceChangeListener(bassListener)
        // Songs from YouTube play audio-only through a hidden YouTube player (same as the website)
        ytBridge = YoutubeAudioBridge(this, player)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    /** When the app is swiped away and nothing is playing, stop the service. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        ytBridge?.release()
        ytBridge = null
        session?.run { player.release(); release() }
        session = null
        prefs.unregisterOnSharedPreferenceChangeListener(bassListener)
        bassBoost?.release()
        bassBoost = null
        cache?.release()
        cache = null
        super.onDestroy()
    }
}
