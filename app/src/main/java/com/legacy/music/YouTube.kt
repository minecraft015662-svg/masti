package com.legacy.music

import android.annotation.SuppressLint
import android.content.Intent
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

data class YtVideo(val id: String, val title: String, val channel: String, val image: String)

/** Official YouTube Data API search. The default quota is small, so results are cached. */
object YouTubeApi {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, List<YtVideo>>()

    suspend fun search(query: String): List<YtVideo> = withContext(Dispatchers.IO) {
        check(YouTubeConfig.API_KEY.isNotBlank()) { "YouTube API key is missing (YouTubeConfig.kt)" }
        val key = query.trim().lowercase()
        cache[key]?.let { return@withContext it }
        val url = "https://www.googleapis.com/youtube/v3/search".toHttpUrl().newBuilder()
            .addQueryParameter("part", "snippet").addQueryParameter("type", "video")
            .addQueryParameter("videoEmbeddable", "true").addQueryParameter("videoCategoryId", "10")
            .addQueryParameter("regionCode", "IN").addQueryParameter("maxResults", "25")
            .addQueryParameter("q", query.trim()).addQueryParameter("key", YouTubeConfig.API_KEY).build()
        val found = AudiusApi.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            check(r.isSuccessful) { "YouTube search failed (HTTP ${r.code}). Check the key or daily limit." }
            val items = Json.parseToJsonElement(r.body!!.string()).jsonObject["items"]!!.jsonArray
            items.mapNotNull { element ->
                val item = element.jsonObject
                val id = item["id"]?.jsonObject?.get("videoId")?.jsonPrimitive?.content ?: return@mapNotNull null
                val s = item["snippet"]!!.jsonObject
                fun text(k: String) = android.text.Html.fromHtml(s[k]?.jsonPrimitive?.content.orEmpty(), 0).toString()
                val image = s["thumbnails"]?.jsonObject?.get("medium")?.jsonObject?.get("url")?.jsonPrimitive?.content.orEmpty()
                YtVideo(id, text("title"), text("channelTitle"), image)
            }
        }
        cache[key] = found
        found
    }
}

private fun page(id: String, origin: String) = """
<html><head><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>html,body,#p{margin:0;width:100%;height:100%;background:#000}</style></head><body><div id="p"></div>
<script src="https://www.youtube.com/iframe_api"></script>
<script>var p;function onYouTubeIframeAPIReady(){p=new YT.Player('p',{videoId:'$id',width:'100%',height:'100%',
playerVars:{autoplay:1,playsinline:1,origin:'$origin'},
events:{onReady:function(e){e.target.playVideo()},onError:function(e){Nova.failed(e.data)},onStateChange:function(e){if(e.data===0)Nova.ended()}}})}</script></body></html>
"""

/** Visible official player. It pauses when the app leaves the screen, as YouTube requires. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubePlayerDialog(videos: List<YtVideo>, start: Int, onClose: () -> Unit) {
    var index by remember { mutableIntStateOf(start) }
    val video = videos.getOrNull(index) ?: return
    var web by remember { mutableStateOf<WebView?>(null) }
    var error by remember(video.id) { mutableStateOf("") }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) { web?.evaluateJavascript("if(p)p.pauseVideo()", null); web?.onPause() }
            if (event == Lifecycle.Event.ON_RESUME) web?.onResume()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); web?.destroy() }
    }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black), verticalArrangement = Arrangement.Center) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                factory = { context ->
                    WebView(context).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(-1, -1)
                        webChromeClient = android.webkit.WebChromeClient()
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        keepScreenOn = true
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return false
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, request.url)) }
                                return true
                            }
                        }
                        addJavascriptInterface(object {
                            @JavascriptInterface fun ended() { post { if (index < videos.lastIndex) index++ } }
                            @JavascriptInterface fun failed(code: Int) { post { error = "YouTube could not play this video (error $code)." } }
                        }, "Nova")
                        web = this
                    }
                },
                update = { view ->
                    if (view.tag != video.id) {
                        view.tag = video.id
                        // YouTube rejects embeds that send no Referer (error 153)
                        val origin = "https://${view.context.packageName}"
                        view.loadDataWithBaseURL(origin, page(video.id, origin), "text/html", "utf-8", null)
                    }
                },
            )
            Text(video.title, color = Color.White, modifier = Modifier.padding(16.dp))
            if (error.isNotBlank()) Text(error, color = Color.White, modifier = Modifier.padding(horizontal = 16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                TextButton({ index-- }, enabled = index > 0) { Text("Previous") }
                TextButton(onClose) { Text("Close") }
                TextButton({ index++ }, enabled = index < videos.lastIndex) { Text("Next") }
            }
        }
    }
}
