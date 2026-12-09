package com.legacy.music

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Plays songs the same way the NOVA website does: the sound comes from the official YouTube player, but the
 * video is never shown. Everything else in the app (queue, seek bar, notification, lock screen, next / previous,
 * shuffle, repeat) keeps working because ExoPlayer plays a silent placeholder of the same length and
 * [YoutubeAudioBridge] keeps the hidden YouTube player in step with it.
 */
object YtAudio {
    const val PREFIX = "yt:"
    private val ID = Regex("^[A-Za-z0-9_-]{11}$")

    /** 11 character video id from any YouTube / YouTube Music / youtu.be / shorts link, or null. */
    fun videoId(url: String): String? {
        if (url.isBlank()) return null
        val u = runCatching { Uri.parse(url.trim()) }.getOrNull() ?: return null
        val host = (u.host ?: return null).lowercase().removePrefix("www.").removePrefix("m.").removePrefix("music.")
        val id = when (host) {
            "youtube.com", "youtube-nocookie.com" -> u.getQueryParameter("v")
                ?: u.pathSegments.let { s -> if (s.size >= 2 && s[0] in setOf("shorts", "embed", "live", "v")) s[1] else null }
            "youtu.be" -> u.pathSegments.firstOrNull()
            else -> null
        }
        return id?.takeIf { ID.matches(it) }
    }

    fun isYt(mediaId: String?): Boolean = mediaId?.startsWith(PREFIX) == true

    /** Silent WAV (sparse file, almost no disk space) that lasts as long as the song. */
    fun silenceUri(ctx: Context, durationSec: Int): Uri {
        val sec = (if (durationSec > 20000) durationSec / 1000 else durationSec)
            .let { if (it <= 0) 3600 else it + 8 }.coerceIn(30, 7200)
        val dir = File(ctx.cacheDir, "ytsilence").apply { mkdirs() }
        val f = File(dir, "s$sec.wav")
        if (!f.exists() || f.length() < 44) {
            val rate = 4000
            val bytes = sec.toLong() * rate * 2
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()).putInt((36 + bytes).toInt()).put("WAVE".toByteArray())
            h.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            h.put("data".toByteArray()).putInt(bytes.toInt())
            runCatching {
                RandomAccessFile(f, "rw").use { r -> r.setLength(44 + bytes); r.seek(0); r.write(h.array()) }
            }.onFailure { f.delete() }
            // keep the folder small
            dir.listFiles()?.sortedBy { it.lastModified() }?.dropLast(30)?.forEach { it.delete() }
        }
        return Uri.fromFile(f)
    }
}

/** Lives inside PlaybackService, so the music keeps playing with the screen off. */
@SuppressLint("SetJavaScriptEnabled")
class YoutubeAudioBridge(private val ctx: Context, private val player: ExoPlayer) {
    private val main = Handler(Looper.getMainLooper())
    private var web: WebView? = null
    private var loadedKey: String? = null
    private var ytState = -1
    private var ytTime = 0.0
    private var lastSeekAt = 0L
    private var selfSeek = false
    private var released = false

    private val html = """
        <!doctype html><html><body style="margin:0;background:#000"><div id="p"></div>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
        var pl=null,rd=false,q=null;
        function onYouTubeIframeAPIReady(){pl=new YT.Player('p',{width:'200',height:'200',
          playerVars:{playsinline:1,controls:0,disablekb:1,fs:0,rel:0,origin:'https://www.youtube.com'},
          events:{onReady:function(){rd=true;if(q){load(q[0],q[1],q[2]);q=null}},
                  onStateChange:function(e){NovaYt.state(e.data)},
                  onError:function(e){NovaYt.error(e.data)}}})}
        function load(id,s,go){if(!rd){q=[id,s,go];return}if(go)pl.loadVideoById({videoId:id,startSeconds:s});else pl.cueVideoById({videoId:id,startSeconds:s})}
        function play(){if(rd)pl.playVideo()}function pause(){if(rd)pl.pauseVideo()}
        function seek(s){if(rd)pl.seekTo(s,true)}function stop(){if(rd)pl.stopVideo()}
        setInterval(function(){if(rd&&pl.getPlayerState)NovaYt.time(pl.getCurrentTime(),pl.getPlayerState())},1000);
        </script></body></html>
    """.trimIndent()

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val id = mediaItem?.mediaId
            if (!YtAudio.isYt(id)) { loadedKey = null; js("stop()"); return }
            val key = "${player.currentMediaItemIndex}:$id"
            if (key == loadedKey && reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) return
            loadedKey = key
            val start = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) 0.0 else player.currentPosition.coerceAtLeast(0L) / 1000.0
            js("load('${id!!.removePrefix(YtAudio.PREFIX)}',$start,${shouldPlay()})")
        }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = applyPlay()
        override fun onPlaybackStateChanged(playbackState: Int) = applyPlay()
        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (selfSeek) { selfSeek = false; return }
            if (reason == Player.DISCONTINUITY_REASON_SEEK && isYt()) {
                lastSeekAt = System.currentTimeMillis()
                js("seek(${newPosition.positionMs.coerceAtLeast(0L) / 1000.0})")
            }
        }
    }

    init {
        main.post {
            if (released) return@post
            val w = WebView(ctx.applicationContext)
            w.settings.javaScriptEnabled = true
            w.settings.domStorageEnabled = true
            w.settings.mediaPlaybackRequiresUserGesture = false
            w.addJavascriptInterface(Js(), "NovaYt")
            w.loadDataWithBaseURL("https://www.youtube.com", html, "text/html", "utf-8", null)
            web = w
            player.addListener(listener)
            // If a YouTube song was already selected before the bridge was ready
            listener.onMediaItemTransition(player.currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
    }

    private fun markSelfSeek() { selfSeek = true; main.postDelayed({ selfSeek = false }, 500) }
    private fun isYt() = YtAudio.isYt(player.currentMediaItem?.mediaId)
    private fun shouldPlay() = player.playWhenReady && player.playbackState != Player.STATE_ENDED
    private fun js(code: String) { web?.evaluateJavascript(code, null) }
    private fun applyPlay() { if (isYt()) js(if (shouldPlay()) "play()" else "pause()") }

    /** The song is over (or cannot be played here): go on like ExoPlayer would after a normal song. */
    private fun finished(skipped: Boolean) {
        if (!isYt()) return
        if (skipped) Toast.makeText(ctx.applicationContext, "This song can't be played here, skipping…", Toast.LENGTH_SHORT).show()
        when {
            !skipped && player.repeatMode == Player.REPEAT_MODE_ONE -> { markSelfSeek(); player.seekTo(0); js("seek(0)"); js("play()") }
            player.hasNextMediaItem() -> player.seekToNextMediaItem()
            else -> player.pause()
        }
    }

    private inner class Js {
        @JavascriptInterface fun state(s: Int) = main.post {
            ytState = s
            if (!isYt()) { js("pause()"); return@post }
            if (s == 1 && !shouldPlay()) js("pause()")          // started on its own while the app is paused
            if (s == 0) finished(false)                            // ended
        }
        @JavascriptInterface fun error(code: Int) = main.post { finished(true) }
        @JavascriptInterface fun time(t: Double, s: Int) = main.post {
            ytTime = t; ytState = s
            // The silent track follows the real sound, so the seek bar always shows the right time.
            if (isYt() && s == 1 && System.currentTimeMillis() - lastSeekAt > 4000) {
                val exo = player.currentPosition / 1000.0
                if (kotlin.math.abs(t - exo) > 1.5) { markSelfSeek(); player.seekTo((t * 1000).toLong()) }
            }
        }
    }

    fun release() {
        released = true
        main.post {
            runCatching { player.removeListener(listener) }
            web?.apply { stopLoading(); loadUrl("about:blank"); removeJavascriptInterface("NovaYt"); destroy() }
            web = null
        }
    }
}
