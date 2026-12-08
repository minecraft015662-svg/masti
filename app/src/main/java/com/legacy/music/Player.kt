package com.legacy.music

import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.palette.graphics.Palette
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun fmt(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun tint(active: Boolean): Color =
    animateColorAsState(if (active) Accent else Color.White, tween(250), label = "tint").value

@Composable
private fun QueueRow(t: Track, onClick: () -> Unit, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().bounceClick(onClick).padding(16.dp, 4.dp, 4.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.localImage ?: t.image, 52)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(t.displayArtist(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
        }
        IconButton(onRemove) { Icon(Icons.Default.Close, "Remove from queue", tint = Muted) }
    }
}

/** One lyric line. The line that is being sung grows and lights up. */
@Composable
private fun LyricRow(text: String, active: Boolean, onClick: () -> Unit) {
    val color by animateColorAsState(if (active) Color.White else Muted, tween(300), label = "lyricColor")
    val sc by animateFloatAsState(if (active) 1.06f else 1f, tween(300), label = "lyricScale")
    Text(
        if (text.isBlank()) "♪" else text, color = color, fontSize = 20.sp,
        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 8.dp)
            .graphicsLayer { scaleX = sc; scaleY = sc; transformOrigin = TransformOrigin(0f, 0.5f) },
    )
}

/** The main colour of the cover picture. Until the picture is read, a colour that belongs to the song is used. */
@Composable
private fun rememberArtColor(url: String, seed: String): Color {
    val ctx = LocalContext.current
    var found by remember(url) { mutableStateOf<Color?>(null) }
    LaunchedEffect(url) {
        if (url.isBlank()) return@LaunchedEffect
        val req = ImageRequest.Builder(ctx).data(url).size(96).allowHardware(false).build()
        val bmp = ((ctx.imageLoader.execute(req) as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
            ?: return@LaunchedEffect
        val rgb = withContext(Dispatchers.Default) {
            val p = Palette.from(bmp).maximumColorCount(12).generate()
            (p.vibrantSwatch ?: p.mutedSwatch ?: p.dominantSwatch)?.rgb
        } ?: return@LaunchedEffect
        // Keep the colour lively but never too dark or too bright for white text
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(rgb, hsv)
        found = Color.hsv(hsv[0], hsv[1].coerceIn(0.35f, 0.9f), hsv[2].coerceIn(0.6f, 0.95f))
    }
    return found ?: moodColor(seed)
}

/** One cover of the carousel. slot: -1 = previous song, 0 = playing, 1 = next song. */
@Composable
private fun CarouselCover(url: String, slot: Int, drag: () -> Float, stepPx: Float, side: Float, size: Dp, breathe: Float = 1f) {
    AsyncImage(
        model = url.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size)
            .graphicsLayer {
                val e = slot * stepPx + drag()                       // distance of this cover from the middle
                val near = (1f - kotlin.math.abs(e) / stepPx).coerceIn(0f, 1f)
                val sc = (side + (1f - side) * near) * breathe       // side covers are smaller and a bit dim
                translationX = e; scaleX = sc; scaleY = sc
                alpha = 0.45f + 0.55f * near
            }
            .clip(RoundedCornerShape(16.dp)).background(Color(0xFF222222)),
    )
}

/**
 * The playing cover in the middle with the previous and next song peeking in from the sides.
 * Swipe left / right (or tap a side cover) to change the song; the covers slide along with your finger.
 */
@Composable
private fun CoverCarousel(
    id: String, image: String, isPlaying: Boolean, next: Track?, prev: Track?,
    artScale: Float, glowAlpha: Float, glow: Color, onNext: () -> Unit, onPrev: () -> Unit,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val dragX = remember { Animatable(0f) }
    var busy by remember { mutableStateOf(false) }
    var seenNext by remember { mutableStateOf(next?.id) }
    var first by remember { mutableStateOf(true) }

    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        val cover = maxWidth - 80.dp
        val side = 0.8f
        val stepPx = with(density) { (cover * ((1f + side) / 2f) + 14.dp).toPx() }

        // The song changed. After a swipe the new cover is already in the middle, so only reset. If the change came from a
        // button or from autoplay, the covers glide in from the side so you can see what happened.
        LaunchedEffect(id) {
            when {
                first -> first = false
                busy -> { dragX.snapTo(0f); busy = false }
                else -> {
                    val forward = id == seenNext
                    dragX.snapTo((if (forward) 1f else -1f) * stepPx * 0.4f)
                    dragX.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMediumLow))
                }
            }
            seenNext = next?.id
        }

        suspend fun go(dir: Int) {   // dir = 1: next song, dir = -1: previous song
            if (busy) return
            busy = true
            dragX.animateTo(-dir * stepPx, tween(170, easing = FastOutSlowInEasing))
            if (dir > 0) onNext() else onPrev()
            delay(900)
            // No song came (nothing to play next): slide back
            if (busy) { busy = false; dragX.animateTo(0f, spring(dampingRatio = 0.7f)) }
        }

        Box(
            Modifier.fillMaxWidth().height(cover + 16.dp)
                .pointerInput(next?.id, prev?.id, stepPx) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            if (!busy) {
                                val t = dragX.value + dx
                                val blocked = (t < 0f && next == null) || (t > 0f && prev == null)
                                scope.launch { dragX.snapTo(dragX.value + if (blocked) dx * 0.25f else dx) }
                            }
                        },
                        onDragEnd = {
                            val x = dragX.value
                            scope.launch {
                                when {
                                    x < -stepPx * 0.25f && next != null -> go(1)
                                    x > stepPx * 0.25f && prev != null -> go(-1)
                                    else -> dragX.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium))
                                }
                            }
                        },
                        onDragCancel = { scope.launch { dragX.animateTo(0f, spring()) } },
                    )
                }
                .pointerInput(next?.id, prev?.id) {
                    detectTapGestures { p ->
                        val w = size.width
                        scope.launch {
                            if (p.x > w * 0.82f && next != null) go(1)
                            else if (p.x < w * 0.18f && prev != null) go(-1)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            if (prev != null) CarouselCover(prev.localImage ?: prev.image, -1, { dragX.value }, stepPx, side, cover)
            // Soft glow in the colour of the cover that pulses while the music plays
            Box(
                Modifier.size(cover)
                    .graphicsLayer {
                        val near = (1f - kotlin.math.abs(dragX.value) / stepPx).coerceIn(0f, 1f)
                        scaleX = artScale * 1.04f; scaleY = artScale * 1.04f
                        translationX = dragX.value
                        alpha = if (isPlaying) glowAlpha * near else 0f
                    }
                    .blur(36.dp).background(glow, RoundedCornerShape(16.dp)),
            )
            CarouselCover(image, 0, { dragX.value }, stepPx, side, cover, breathe = artScale)
            if (next != null) CarouselCover(next.localImage ?: next.image, 1, { dragX.value }, stepPx, side, cover)
        }
    }
}

/** Small pill that switches Autoplay on and off. */
@Composable
private fun AutoplayPill(on: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Accent else Color.White.copy(alpha = .14f), tween(250), label = "autoBg")
    val sc by animateFloatAsState(if (on) 1f else 0.94f, spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "autoScale")
    Row(
        Modifier.padding(start = 8.dp).graphicsLayer { scaleX = sc; scaleY = sc }.clip(CircleShape).background(bg)
            .bounceClick(onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Default.AutoAwesome, null, tint = Color.White, modifier = Modifier.size(14.dp).then(if (on) Modifier.spin(5000) else Modifier))
        Spacer(Modifier.width(5.dp))
        Text("Autoplay", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Shows the song that plays next. Tap it to jump to it. */
@Composable
private fun UpNextCard(next: Track?, autoOn: Boolean, isAuto: Boolean, onToggleAuto: () -> Unit, onPlayNext: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = .08f)).padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedContent(
            targetState = next,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                (slideInHorizontally(tween(300)) { it / 3 } + fadeIn(tween(300))) togetherWith
                    (slideOutHorizontally(tween(200)) { -it / 3 } + fadeOut(tween(150)))
            },
            label = "upNext",
        ) { t ->
            if (t != null) {
                Row(Modifier.fillMaxWidth().bounceClick(onPlayNext), verticalAlignment = Alignment.CenterVertically) {
                    Cover(t.localImage ?: t.image, 48, radius = 8)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(if (isAuto) "Up next (autoplay)" else "Up next", color = Muted, fontSize = 11.sp)
                        Text(t.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.displayArtist(), color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Column(Modifier.fillMaxWidth()) {
                    Text("Up next", color = Muted, fontSize = 11.sp)
                    Text(
                        if (autoOn) "Autoplay will find a similar song" else "This is the last song of your queue",
                        fontSize = 14.sp, modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
        AutoplayPill(autoOn, onToggleAuto)
    }
}

/** The full player that opens when you tap the mini player. */
@Composable
fun PlayerScreen(vm: AppViewModel, onClose: () -> Unit, openPlaylist: (Playlist) -> Unit) {
    val now by vm.nowPlaying.collectAsState()
    val pos by vm.position.collectAsState()
    val dur by vm.duration.collectAsState()
    val liked by vm.liked.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    val shuffle by vm.shuffleOn.collectAsState()
    val repeat by vm.repeatMode.collectAsState()
    val speed by vm.speed.collectAsState()
    val bass by vm.bass.collectAsState()
    val sleep by vm.sleepMinutes.collectAsState()
    val queue by vm.queueList.collectAsState()
    val qIndex by vm.queueIndex.collectAsState()
    val pubs by vm.publicPlaylists.collectAsState()
    val lyr by vm.lyrics.collectAsState()
    val lyrLoading by vm.lyricsLoading.collectAsState()
    val next by vm.nextTrack.collectAsState()
    val prev by vm.prevTrack.collectAsState()
    val autoOn by vm.autoplay.collectAsState()
    val autoIds by vm.autoIds.collectAsState()
    val listState = rememberLazyListState()
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var related by remember { mutableStateOf<List<Track>>(emptyList()) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var sleepMenu by remember { mutableStateOf(false) }

    val n = now
    LaunchedEffect(n?.id) { related = n?.let { vm.related(it.artist, it.id) } ?: emptyList() }
    LaunchedEffect(n?.id) { if (n != null) vm.loadLyrics(n.title, n.artist) }
    val ly = lyr
    val curLine = if (ly != null && ly.synced) ly.lines.indexOfLast { it.timeMs <= pos + 300 } else -1
    // Lyrics tab: the list follows the song (first lyric item sits after the 9 header items)
    LaunchedEffect(curLine, tab) {
        if (tab == 1 && curLine >= 0) listState.animateScrollToItem(9 + curLine, -300)
    }
    val infinite = rememberInfiniteTransition(label = "playerGlow")
    val glowAlpha by infinite.animateFloat(
        initialValue = 0.15f, targetValue = 0.5f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glowAlpha",
    )

    if (n == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close") }
            Text("Nothing is playing right now.", color = Muted, modifier = Modifier.padding(16.dp))
        }
        return
    }

    val isLiked = liked.any { it.id == n.id }
    val isDl = dls.any { it.id == n.id }
    val progress = if (dur > 0) (drag ?: (pos.toFloat() / dur)).coerceIn(0f, 1f) else 0f
    val speedText = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()
    // The cover "breathes": it grows when music plays and shrinks when it's paused
    val artScale by animateFloatAsState(
        targetValue = if (n.isPlaying) 1f else 0.86f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow),
        label = "artScale",
    )

    val mood by animateColorAsState(rememberArtColor(n.image, n.id), tween(900), label = "mood")
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        Crossfade(targetState = n.image, animationSpec = tween(700), label = "playerBg") { img ->
            AsyncImage(
                model = img.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(50.dp),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color(0xFF0A0A0A)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(mood.copy(alpha = .42f), Color.Transparent))))
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close", Modifier.size(32.dp)) }
                        Text("Now playing", color = Muted, fontSize = 13.sp)
                    }
                }
                item {
                    CoverCarousel(
                        id = n.id, image = n.image, isPlaying = n.isPlaying, next = next, prev = prev,
                        artScale = artScale, glowAlpha = glowAlpha, glow = mood,
                        onNext = { vm.nextSong() }, onPrev = { vm.prevSong() },
                    )
                }
                item {
                  Column {
                    Visualizer(n.isPlaying, Modifier.padding(horizontal = 40.dp, vertical = 4.dp))
                    Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            AnimatedContent(
                                targetState = n.title,
                                transitionSpec = {
                                    (slideInVertically(tween(300)) { it / 2 } + fadeIn(tween(300))) togetherWith
                                        (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(150)))
                                },
                                label = "title",
                            ) { title -> Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                            Text(n.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        LikeButton(isLiked, size = 30, idleTint = Color.White) { vm.likeCurrent() }
                    }
                  }
                }
                item {
                    Column {
                        Slider(
                            value = progress,
                            onValueChange = { drag = it },
                            onValueChangeFinished = { drag?.let { vm.seekTo((it * dur).toLong()) }; drag = null },
                            enabled = dur > 0,
                            modifier = Modifier.padding(horizontal = 12.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha = .22f),
                            ),
                        )
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                            Text(fmt(if (drag != null) (progress * dur).toLong() else pos), color = Muted, fontSize = 12.sp)
                            Spacer(Modifier.weight(1f))
                            Text(fmt(dur), color = Muted, fontSize = 12.sp)
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        IconButton({ vm.toggleShuffle() }) { Icon(Icons.Default.Shuffle, "Shuffle", tint = tint(shuffle)) }
                        IconButton({ vm.prev() }) { Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(36.dp)) }
                        Box(Modifier.size(76.dp).pulse(active = n.isPlaying, amount = 0.05f).clip(CircleShape).background(Color.White).bounceClick { vm.togglePlay() }, Alignment.Center) {
                            AnimatedContent(
                                targetState = n.isPlaying,
                                transitionSpec = { (scaleIn(tween(200)) + fadeIn(tween(200))) togetherWith (scaleOut(tween(120)) + fadeOut(tween(120))) },
                                label = "playPause",
                            ) { playing ->
                                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", tint = Color.Black, modifier = Modifier.size(42.dp))
                            }
                        }
                        IconButton({ vm.next() }) { Icon(Icons.Default.SkipNext, "Next", Modifier.size(36.dp)) }
                        Box {
                            IconButton({ sleepMenu = true }) { Icon(Icons.Default.Timer, "Sleep timer", tint = tint(sleep > 0)) }
                            DropdownMenu(sleepMenu, { sleepMenu = false }) {
                                DropdownMenuItem(text = { Text("Sleep timer off") }, onClick = { sleepMenu = false; vm.setSleep(0) })
                                listOf(15, 30, 60).forEach { m ->
                                    DropdownMenuItem(text = { Text("$m minutes") }, onClick = { sleepMenu = false; vm.setSleep(m) })
                                }
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton({ vm.cycleSpeed() }) { Text("${speedText}x", color = Color.White, fontSize = 16.sp) }
                        TextButton({ vm.cycleBass() }) { Text(if (bass == 0) "Bass" else "Bass $bass", color = tint(bass > 0), fontSize = 14.sp) }
                        IconButton({ if (isDl) vm.currentTrack()?.let { vm.removeDownload(it) } else vm.currentTrack()?.let { vm.download(it) } }) {
                            Icon(
                                if (isDl) Icons.Default.CheckCircle else Icons.Default.Download, "Download",
                                tint = if (isDl) Color(0xFF3DDC84) else Color.White,
                            )
                        }
                        IconButton({ vm.cycleRepeat() }) {
                            Icon(
                                if (repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat",
                                tint = tint(repeat != Player.REPEAT_MODE_OFF),
                            )
                        }
                        IconButton({
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "${n.title} - ${n.artist} (Nova Music)")
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share"))
                        }) { Icon(Icons.Default.Share, "Share") }
                        IconButton({ tab = 0 }) { Icon(Icons.Default.QueueMusic, "Queue") }
                    }
                }
                item {
                    UpNextCard(next, autoOn, isAuto = next?.id in autoIds, onToggleAuto = { vm.setAutoplay(!autoOn) }, onPlayNext = { vm.nextSong() })
                }
                item {
                    Row(Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(n.image, 64)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(n.artist, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text("Artist", color = Muted, fontSize = 13.sp)
                        }
                    }
                }
                item {
                    TabRow(selectedTabIndex = tab, containerColor = Color.Transparent, contentColor = Color.White) {
                        listOf("UP NEXT", "LYRICS", "RELATED").forEachIndexed { i, label ->
                            Tab(tab == i, { tab = i }) { Text(label, Modifier.padding(14.dp), fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }
                when (tab) {
                    0 -> {
                        val upcoming = queue.withIndex().filter { it.index > qIndex }
                        if (upcoming.isEmpty()) item { Text("There are no more songs in the queue.", color = Muted, modifier = Modifier.padding(16.dp)) }
                        val firstAuto = upcoming.firstOrNull { it.value.id in autoIds }?.index
                        items(upcoming) { iv ->
                            Column {
                                if (iv.index == firstAuto) {
                                    Row(Modifier.padding(16.dp, 14.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.AutoAwesome, null, tint = Accent, modifier = Modifier.size(16.dp))
                                        Text("Autoplay: similar songs", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
                                    }
                                }
                                QueueRow(iv.value, { vm.skipTo(iv.index) }, { vm.removeFromQueue(iv.index) })
                            }
                        }
                    }
                    1 -> when {
                        lyrLoading -> item {
                            Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) }
                        }
                        ly == null -> item { Text("No lyrics found for this song.", color = Muted, modifier = Modifier.padding(16.dp)) }
                        else -> itemsIndexed(ly.lines) { i, line ->
                            LyricRow(line.text, active = ly.synced && i == curLine) {
                                if (ly.synced && line.timeMs >= 0) vm.seekTo(line.timeMs)
                            }
                        }
                    }
                    else -> {
                        item { Text("You might also like", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp)) }
                        if (related.isEmpty()) item { Text("No related songs found.", color = Muted, modifier = Modifier.padding(16.dp)) }
                        itemsIndexed(related) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(related, i) } }
                        if (pubs.isNotEmpty()) {
                            item { Text("Recommended playlists", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp)) }
                            item {
                                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(pubs) { p -> PlaylistCard(p) { openPlaylist(p) } }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
