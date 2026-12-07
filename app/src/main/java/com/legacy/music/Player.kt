package com.legacy.music

import android.content.Intent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage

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
            Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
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
    val sleep by vm.sleepMinutes.collectAsState()
    val queue by vm.queueList.collectAsState()
    val qIndex by vm.queueIndex.collectAsState()
    val pubs by vm.publicPlaylists.collectAsState()
    val lyr by vm.lyrics.collectAsState()
    val lyrLoading by vm.lyricsLoading.collectAsState()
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
    // Lyrics tab: the list follows the song (first lyric item sits after the 8 header items)
    LaunchedEffect(curLine, tab) {
        if (tab == 1 && curLine >= 0) listState.animateScrollToItem(8 + curLine, -300)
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

    val mood by animateColorAsState(moodColor(n.id), tween(900), label = "mood")
    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        Crossfade(targetState = n.image, animationSpec = tween(700), label = "playerBg") { img ->
            AsyncImage(
                model = img.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().blur(50.dp),
            )
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color(0xFF0A0A0A)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(mood.copy(alpha = .28f), Color.Transparent))))
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "Close", Modifier.size(32.dp)) }
                        Text("Now playing", color = Muted, fontSize = 13.sp)
                    }
                }
                item {
                    Box(Modifier.padding(horizontal = 40.dp, vertical = 8.dp).fillMaxWidth().aspectRatio(1f)) {
                        // Soft glow that pulses while the music plays
                        Box(
                            Modifier.fillMaxSize()
                                .graphicsLayer { scaleX = artScale * 1.04f; scaleY = artScale * 1.04f; alpha = if (n.isPlaying) glowAlpha else 0f }
                                .blur(36.dp).background(Accent, RoundedCornerShape(16.dp)),
                        )
                        Crossfade(targetState = n.image, animationSpec = tween(500), label = "art") { img ->
                            AsyncImage(
                                model = img.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                                    .graphicsLayer { scaleX = artScale; scaleY = artScale }
                                    .clip(RoundedCornerShape(16.dp)).background(Color(0xFF222222)),
                            )
                        }
                    }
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
                        items(upcoming) { iv -> QueueRow(iv.value, { vm.skipTo(iv.index) }, { vm.removeFromQueue(iv.index) }) }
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
