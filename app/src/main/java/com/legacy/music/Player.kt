package com.legacy.music

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private fun fmt(ms: Long): String {
    val s = (ms / 1000).toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

@Composable
private fun QueueRow(t: Track, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Cover(t.localImage ?: t.image, 52)
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 13.sp)
        }
    }
}

/** Mini player pe click karne par khulne wala poora player. */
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
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var related by remember { mutableStateOf<List<Track>>(emptyList()) }
    var drag by remember { mutableStateOf<Float?>(null) }
    var sleepMenu by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { while (true) { vm.tick(); delay(500) } }
    val n = now
    LaunchedEffect(n?.id) { related = n?.let { vm.related(it.artist, it.id) } ?: emptyList() }

    if (n == null) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "close") }
            Text("Abhi kuch play nahi ho raha.", color = Muted, modifier = Modifier.padding(16.dp))
        }
        return
    }

    val isLiked = liked.any { it.id == n.id }
    val isDl = dls.any { it.id == n.id }
    val progress = if (dur > 0) (drag ?: (pos.toFloat() / dur)).coerceIn(0f, 1f) else 0f
    val speedText = if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()

    Box(Modifier.fillMaxSize().background(Color(0xFF0A0A0A))) {
        AsyncImage(
            model = n.image.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(50.dp),
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color(0xFF0A0A0A)))))
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClose) { Icon(Icons.Default.KeyboardArrowDown, "close", Modifier.size(32.dp)) }
                        Text("Now playing", color = Muted, fontSize = 13.sp)
                    }
                }
                item {
                    AsyncImage(
                        model = n.image.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.padding(horizontal = 40.dp, vertical = 8.dp).fillMaxWidth().aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp)).background(Color(0xFF222222)),
                    )
                }
                item {
                    Row(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(n.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton({ vm.likeCurrent() }) {
                            Icon(
                                if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "like",
                                tint = if (isLiked) Accent else Color.White, modifier = Modifier.size(30.dp),
                            )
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
                        IconButton({ vm.toggleShuffle() }) { Icon(Icons.Default.Shuffle, "shuffle", tint = if (shuffle) Accent else Color.White) }
                        IconButton({ vm.prev() }) { Icon(Icons.Default.SkipPrevious, "prev", Modifier.size(36.dp)) }
                        Box(Modifier.size(76.dp).clip(CircleShape).background(Color.White).clickable { vm.togglePlay() }, Alignment.Center) {
                            Icon(if (n.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "play", tint = Color.Black, modifier = Modifier.size(42.dp))
                        }
                        IconButton({ vm.next() }) { Icon(Icons.Default.SkipNext, "next", Modifier.size(36.dp)) }
                        Box {
                            IconButton({ sleepMenu = true }) { Icon(Icons.Default.Timer, "sleep timer", tint = if (sleep > 0) Accent else Color.White) }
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
                                if (isDl) Icons.Default.CheckCircle else Icons.Default.Download, "download",
                                tint = if (isDl) Color(0xFF3DDC84) else Color.White,
                            )
                        }
                        IconButton({ vm.cycleRepeat() }) {
                            Icon(
                                if (repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "repeat",
                                tint = if (repeat == Player.REPEAT_MODE_OFF) Color.White else Accent,
                            )
                        }
                        IconButton({
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "${n.title} - ${n.artist} (Nova Music)")
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share"))
                        }) { Icon(Icons.Default.Share, "share") }
                        IconButton({ tab = 0 }) { Icon(Icons.Default.QueueMusic, "queue") }
                    }
                }
                item {
                    Row(Modifier.padding(16.dp, 20.dp, 16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(n.image, 64)
                        Column(Modifier.padding(start = 16.dp)) {
                            Text(n.artist.substringBefore(" •"), fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
                        if (upcoming.isEmpty()) item { Text("Queue me aur gaane nahi hain.", color = Muted, modifier = Modifier.padding(16.dp)) }
                        items(upcoming) { iv -> QueueRow(iv.value) { vm.skipTo(iv.index) } }
                    }
                    1 -> item { Text("Lyrics abhi available nahi hain.", color = Muted, modifier = Modifier.padding(16.dp)) }
                    else -> {
                        item { Text("You might also like", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp)) }
                        if (related.isEmpty()) item { Text("Related gaane nahi mile.", color = Muted, modifier = Modifier.padding(16.dp)) }
                        itemsIndexed(related) { i, t -> TrackRow(vm, t) { vm.play(related, i) } }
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
