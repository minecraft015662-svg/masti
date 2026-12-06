package com.legacy.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun greeting(name: String?): String {
    val h = java.time.LocalTime.now().hour
    val g = when { h < 12 -> "Good morning"; h < 17 -> "Good afternoon"; else -> "Good evening" }
    return if (name.isNullOrBlank()) g else "$g, $name"
}

@Composable
private fun TrackTile(t: Track, onClick: () -> Unit) {
    Column(Modifier.width(120.dp).bounceClick(onClick)) {
        Cover(t.localImage ?: t.image, 120)
        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text(t.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
    }
}

@Composable
private fun QuickTile(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .bounceClick(onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Accent)
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun FeaturedBanner(p: Playlist, onClick: () -> Unit) {
    Box(
        Modifier.padding(16.dp, 8.dp).fillMaxWidth().height(110.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF1E2A5A), Color(0xFF3B2A6B))))
            .bounceClick(onClick),
    ) {
        val img = p.bgUrl.ifBlank { p.coverUrl }
        if (img.isNotBlank()) {
            AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .45f)))
        Column(Modifier.align(Alignment.CenterStart).padding(16.dp)) {
            Text("ALBUM OF THE WEEK", color = GoldTick, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(p.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(4.dp))
                Tick(p, 20)
            }
            Text("by ${p.ownerName}", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
        }
    }
}

@Composable
private fun StatBox(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp)) {
        Text(value.toString(), fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

private fun storageText(bytes: Long, count: Int): String {
    val mb = bytes / (1024.0 * 1024.0)
    val size = if (mb < 1) "${bytes / 1024} KB" else String.format(java.util.Locale.US, "%.0f MB", mb)
    return "$count songs • $size used"
}

@Composable
private fun OfflineHome(vm: AppViewModel) {
    val dls by vm.downloads.items.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().padding(24.dp, 28.dp, 24.dp, 8.dp).entrance(0), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(84.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Accent, Accent2))),
                    Alignment.Center,
                ) { Icon(Icons.Default.CloudOff, null, tint = Color.White, modifier = Modifier.size(42.dp)) }
                Text("You are offline", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                Text(
                    if (dls.isEmpty()) "You have no downloaded songs yet. Download songs while you are online (Premium) to listen without internet."
                    else "No internet, but your downloaded songs are ready to play.",
                    color = Muted, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
        if (dls.isNotEmpty()) {
            item {
                Row(Modifier.padding(16.dp, 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GradientButton("Play downloads") { vm.play(dls, 0) }
                    OutlinedButton({ vm.shufflePlay(dls) }, Modifier.height(48.dp), shape = RoundedCornerShape(24.dp)) {
                        Icon(Icons.Default.Shuffle, null); Text(" Shuffle")
                    }
                }
            }
            item { SectionTitle("Downloaded songs") }
            itemsIndexed(dls) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(dls, i) } }
        }
        item { MadeBy() }
    }
}

@Composable
fun HomeScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val tracks by vm.home.collectAsState()
    val loading by vm.homeLoading.collectAsState()
    val pubs by vm.publicPlaylists.collectAsState()
    val mine by vm.myPlaylists.collectAsState()
    val recent by vm.recent.collectAsState()
    val hits by vm.hits.collectAsState()
    val liked by vm.liked.collectAsState()
    val me by vm.profile.collectAsState()
    val cfg by vm.config.collectAsState()
    val featured = pubs.firstOrNull { it.official }
    val online by vm.online.collectAsState()
    if (!online) { OfflineHome(vm); return }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp).entrance(0), verticalAlignment = Alignment.CenterVertically) {
                Avatar(me?.avatarUrl, 40, me?.isPremium == true)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(greeting(null), color = Muted, fontSize = 13.sp)
                    NameWithBadge(me?.discordName ?: "", me?.isOwner == true, 20)
                }
            }
        }
        if (cfg.announcement.isNotBlank()) item {
            Card(Modifier.padding(16.dp, 8.dp).fillMaxWidth().entrance(1), colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f))) {
                Text(cfg.announcement, Modifier.padding(16.dp))
            }
        }
        if (featured != null) item { Box(Modifier.entrance(1)) { FeaturedBanner(featured) { open(Overlay.Pl(featured)) } } }
        item {
            Column(Modifier.padding(16.dp, 4.dp).entrance(1), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile(Icons.Default.Favorite, "Liked songs", Modifier.weight(1f)) { open(Overlay.Liked) }
                    QuickTile(Icons.Default.Download, "Downloads", Modifier.weight(1f)) { open(Overlay.Downloads) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickTile(Icons.Default.Shuffle, "Shuffle all", Modifier.weight(1f)) { vm.shufflePlay(tracks.ifEmpty { hits }) }
                    QuickTile(Icons.Default.Whatshot, "Top hits", Modifier.weight(1f)) { if (hits.isNotEmpty()) vm.play(hits, 0) }
                }
            }
        }
        item {
            Row(
                Modifier.padding(16.dp, 4.dp).fillMaxWidth().entrance(2).clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant).bounceClick { vm.dailyMix() }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily Mix", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("${vm.mixCount()} songs for you • tap to play", color = Muted, fontSize = 12.sp)
                }
                Icon(Icons.Default.PlayArrow, "Play", tint = Accent, modifier = Modifier.size(32.dp))
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recently played", "Clear") { vm.clearRecent() } }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(recent) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.play(recent, i) } } }
                }
            }
        }
        if (hits.isNotEmpty()) {
            item { SectionTitle("Top this month") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(hits) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.play(hits, i) } } }
                }
            }
        }
        if (mine.isNotEmpty()) {
            item { SectionTitle("Your playlists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(mine) { i, p -> Box(Modifier.entrance(i)) { PlaylistCard(p) { open(Overlay.Pl(p)) } } }
                }
            }
        }
        if (liked.isNotEmpty()) {
            item { SectionTitle("Listen again") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(liked) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.play(liked, i) } } }
                }
            }
        }
        if (pubs.isNotEmpty()) {
            item { SectionTitle("Top playlists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(pubs) { i, p -> Box(Modifier.entrance(i)) { PlaylistCard(p) { open(Overlay.Pl(p)) } } }
                }
            }
        }
        item { SectionHeader("Trending now", "Most played on the app") { vm.play(tracks, 0) } }
        when {
            tracks.isNotEmpty() -> itemsIndexed(tracks) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(tracks, i) } }
            loading -> items(6) { SkeletonRow() }
            else -> item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Couldn't load songs.", color = Muted)
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton({ vm.retryHome() }) { Icon(Icons.Default.Refresh, null); Text(" Try again") }
                }
            }
        }
        item { MadeBy() }
    }
}

private data class Genre(val name: String, val a: Color, val b: Color)

private val genres = listOf(
    Genre("Punjabi", Color(0xFFE8590C), Color(0xFFFFA94D)),
    Genre("Hindi", Color(0xFF7048E8), Color(0xFFB197FC)),
    Genre("Bollywood", Color(0xFFD6336C), Color(0xFFFF8787)),
    Genre("Desi hip hop", Color(0xFF212529), Color(0xFF6C757D)),
    Genre("Bhojpuri", Color(0xFF2B8A3E), Color(0xFF8CE99A)),
    Genre("Tamil", Color(0xFF1864AB), Color(0xFF74C0FC)),
    Genre("Telugu", Color(0xFF0B7285), Color(0xFF66D9E8)),
    Genre("Old Hindi", Color(0xFF8D6E63), Color(0xFFD7B899)),
    Genre("Lofi", Color(0xFF3B5BDB), Color(0xFF9775FA)),
    Genre("Romantic", Color(0xFFC2255C), Color(0xFFFFC9C9)),
    Genre("Sad songs", Color(0xFF364FC7), Color(0xFF495057)),
    Genre("Party", Color(0xFFF03E3E), Color(0xFFFFD43B)),
    Genre("Workout", Color(0xFFE67700), Color(0xFFFF6B6B)),
    Genre("Devotional", Color(0xFFF59F00), Color(0xFFFFE066)),
    Genre("Ghazal", Color(0xFF5F3DC4), Color(0xFF343A40)),
    Genre("EDM", Color(0xFF9C36B5), Color(0xFF22B8CF)),
)

@Composable
private fun GenreCard(g: Genre, index: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.entrance(index).height(84.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(g.a, g.b))).bounceClick(onClick).padding(14.dp),
    ) {
        Text(g.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.align(Alignment.TopStart))
        Icon(
            Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = .35f),
            modifier = Modifier.align(Alignment.BottomEnd).size(38.dp),
        )
    }
}

@Composable
fun SearchScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val results by vm.results.collectAsState()
    val searching by vm.searching.collectAsState()
    val recent by vm.recent.collectAsState()
    val history by vm.searchHistory.collectAsState()
    val explore by vm.explore.collectAsState()
    val hits by vm.hits.collectAsState()
    val home by vm.home.collectAsState()
    val online by vm.online.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val suggestions = explore.ifEmpty { hits }.ifEmpty { home }

    LaunchedEffect(Unit) { vm.ensureExplore() }
    // Live search: starts by itself shortly after you stop typing
    LaunchedEffect(q) {
        if (q.isBlank()) vm.clearResults()
        else if (online) { delay(450); vm.search(q, save = false) }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item { Text("Search", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 0.dp).entrance(0)) }
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Songs, artists...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    AnimatedVisibility(q.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                        IconButton({ q = "" }) { Icon(Icons.Default.Close, "Clear") }
                    }
                },
                shape = RoundedCornerShape(28.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(q, save = true) }),
                modifier = Modifier.fillMaxWidth().padding(16.dp),
            )
        }
        item {
            AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }

        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("Punjabi", "Hindi", "English", "Old Hindi", "Lofi", "Party", "Romantic")) { c ->
                    FilterChip(selected = q == c, onClick = { q = c; if (online) vm.search(c, save = true) }, label = { Text(c) })
                }
            }
        }
        if (!online) {
            // ----- Offline: only downloaded songs can be searched and played -----
            val local = if (q.isBlank()) dls else dls.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
            item { SectionHeader("Downloaded songs", if (dls.isEmpty()) "" else "${local.size} songs") {} }
            if (local.isEmpty()) item {
                Text(
                    if (dls.isEmpty()) "You are offline and have no downloaded songs yet." else "No downloaded song matches \"$q\".",
                    color = Muted, modifier = Modifier.padding(16.dp),
                )
            }
            itemsIndexed(local) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(local, i) } }
        } else if (q.isBlank()) {
            // ----- Nothing typed yet: show songs and ways to browse -----
            if (history.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp, 4.dp, 8.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recent searches", fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton({ vm.clearHistory() }) { Text("Clear") }
                    }
                }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(history) { h ->
                            AssistChip(
                                onClick = { q = h; vm.search(h, save = true) },
                                label = { Text(h) },
                                leadingIcon = { Icon(Icons.Default.History, null, Modifier.size(16.dp)) },
                            )
                        }
                    }
                }
            }
            if (suggestions.isNotEmpty()) {
                item { SectionTitle("Trending now") }
                itemsIndexed(suggestions.take(10)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(suggestions.take(10), i) } }
            } else item { Column { repeat(4) { SkeletonRow() } } }

            item { SectionTitle("Browse all") }
            items(genres.chunked(2)) { pair ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEach { g ->
                        GenreCard(g, genres.indexOf(g) / 2, Modifier.weight(1f)) { q = g.name; vm.search(g.name, save = true) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            if (recent.isNotEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 8.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recently played", fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        TextButton({ vm.clearRecent() }) { Text("Clear") }
                    }
                }
                itemsIndexed(recent.take(8)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(recent, i) } }
            }
            if (dls.isNotEmpty()) {
                item { SectionHeader("Downloads", "See all") { open(Overlay.Downloads) } }
                itemsIndexed(dls.take(4)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(dls, i) } }
            }
        } else {
            // ----- Results -----
            if (searching && results.isEmpty()) items(5) { SkeletonRow() }
            if (!searching && results.isEmpty()) item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.SearchOff, null, tint = Muted, modifier = Modifier.size(48.dp))
                    Text("No songs found", fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                    Text("Try another spelling, or search for the artist.", color = Muted, fontSize = 13.sp)
                }
            }
            if (results.isNotEmpty()) {
                item {
                    Row(Modifier.padding(16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${results.size} songs", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        FilledTonalButton({ vm.play(results, 0) }) { Icon(Icons.Default.PlayArrow, null); Text(" Play all") }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton({ vm.shufflePlay(results) }) { Icon(Icons.Default.Shuffle, null); Text(" Shuffle") }
                    }
                }
            }
            itemsIndexed(results) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(results, i) } }
        }
        item { MadeBy() }
    }
}

@Composable
private fun LibRow(icon: ImageVector, title: String, sub: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().bounceClick(onClick).padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant), Alignment.Center) {
            Icon(icon, null, tint = Accent)
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun LibraryScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val mine by vm.myPlaylists.collectAsState()
    val loading by vm.playlistsLoading.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    val liked by vm.liked.collectAsState()
    val profile by vm.profile.collectAsState()
    val premium = profile?.isPremium == true

    // Always reload playlists when the Library opens
    LaunchedEffect(Unit) { vm.refreshPlaylists() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Library", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                FilledTonalButton({ open(Overlay.NewPlaylist) }) { Icon(Icons.Default.Add, null); Text(" Playlist") }
            }
        }
        if (!premium) item {
            Text("Free plan: 1 private playlist. Premium unlocks public playlists and downloads.", color = Muted,
                modifier = Modifier.padding(horizontal = 16.dp), fontSize = 13.sp)
        }
        item { LibRow(Icons.Default.Favorite, "Liked songs", "${liked.size} songs", Modifier.entrance(0)) { open(Overlay.Liked) } }
        item {
            LibRow(
                Icons.Default.Download, "Downloads",
                if (premium) "${dls.size} songs • play without internet" else "Premium only",
                Modifier.entrance(1),
            ) { open(Overlay.Downloads) }
        }
        if (loading && mine.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) { CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp) }
        }
        if (!loading && mine.isEmpty()) item {
            Text("You don't have any playlists yet. Tap \"+ Playlist\" to create one.", color = Muted,
                modifier = Modifier.padding(16.dp).entrance(2))
        }
        itemsIndexed(mine) { i, p ->
            Row(Modifier.fillMaxWidth().entrance(i + 2).bounceClick { open(Overlay.Pl(p)) }.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(p, 48)
                Column(Modifier.padding(start = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(4.dp))
                        Tick(p, 16)
                    }
                    Text(if (p.isPublic) "Public" else "Private", color = Muted, fontSize = 12.sp)
                }
            }
        }
        item { MadeBy() }
    }

}

@Composable
fun TrackListScreen(vm: AppViewModel, title: String, list: List<Track>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        if (list.isEmpty()) Text("There's nothing here yet.", color = Muted, modifier = Modifier.padding(16.dp))
        else Row(Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GradientButton("Play") { vm.play(list, 0) }
            OutlinedButton({ vm.shufflePlay(list) }) { Icon(Icons.Default.Shuffle, null); Text(" Shuffle") }
            Spacer(Modifier.weight(1f))
            Text("${list.size} songs", color = Muted, fontSize = 13.sp, modifier = Modifier.align(Alignment.CenterVertically))
        }
        LazyColumn { itemsIndexed(list) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(list, i) } } }
    }
}

@Composable
fun PlaylistScreen(vm: AppViewModel, start: Playlist, onBack: () -> Unit) {
    val me by vm.profile.collectAsState()
    val version by vm.playlistVersion.collectAsState()
    var p by remember(start.id) { mutableStateOf(start) }
    val mine = p.ownerId == me?.id
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var edit by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(p.id, version) {
        loading = true
        tracks = vm.playlistTracks(p.id)
        loading = false
    }

    Box(Modifier.fillMaxSize()) {
        val hasBg = p.bgUrl.isNotBlank()
        if (hasBg) {
            AsyncImage(model = p.bgUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .6f)))
        }
        CompositionLocalProvider(LocalContentColor provides (if (hasBg) Color.White else LocalContentColor.current)) {
            Column(Modifier.fillMaxSize()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                    Spacer(Modifier.weight(1f))
                    if (mine) IconButton({ edit = true }) { Icon(Icons.Default.Edit, "Edit") }
                    if (mine) IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
                }
                Row(Modifier.padding(16.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
                    PlaylistCover(p, 110)
                    Column(Modifier.padding(start = 16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(p.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(6.dp))
                            Tick(p, 20)
                        }
                        if (p.official) Text("Official playlist", color = GoldTick, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("by ${p.ownerName} • ${if (p.isPublic) "Public" else "Private"}", color = Muted, fontSize = 13.sp)
                        Text("${tracks.size} songs", color = Muted, fontSize = 13.sp)
                    }
                }
                if (mine) Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (me?.isPremium == true) "Public playlist" else "Public (Premium only)", Modifier.weight(1f))
                    Switch(p.isPublic, { v -> p = p.copy(isPublic = v); vm.setPublic(p, v) }, enabled = me?.isPremium == true)
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GradientButton("Play all", enabled = tracks.isNotEmpty()) { vm.play(tracks, 0) }
                    OutlinedButton({ vm.shufflePlay(tracks) }, enabled = tracks.isNotEmpty()) {
                        Icon(Icons.Default.Shuffle, null); Text(" Shuffle")
                    }
                }
                when {
                    loading && tracks.isEmpty() -> Column { repeat(4) { SkeletonRow() } }
                    tracks.isEmpty() -> Text(
                        if (mine) "This playlist is empty. Open the ⋮ menu on any song and choose \"Add to playlist\"."
                        else "This playlist has no songs yet.",
                        color = Muted, modifier = Modifier.padding(16.dp),
                    )
                    else -> LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(tracks) { i, t ->
                            TrackRow(
                                vm, t, Modifier.entrance(i),
                                onRemove = if (mine) ({ vm.removeFromPlaylist(p.id, t.id) }) else null,
                            ) { vm.play(tracks, i) }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete playlist?") },
            text = { Text("\"${p.name}\" will be deleted permanently.") },
            confirmButton = { TextButton({ confirmDelete = false; vm.deletePlaylist(p); onBack() }) { Text("Delete") } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
        )
    }

    if (edit) {
        var name by remember { mutableStateOf(p.name) }
        var cover by remember { mutableStateOf(p.coverUrl) }
        var bg by remember { mutableStateOf(p.bgUrl) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("Edit playlist") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    PhotoField("Cover photo", cover, false, vm) { cover = it }
                    PhotoField("Background", bg, true, vm) { bg = it }
                }
            },
            confirmButton = {
                TextButton({
                    if (name.isNotBlank()) {
                        scope.launch { vm.savePlaylistLook(p, name.trim(), cover.trim(), bg.trim())?.let { p = it } }
                        edit = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton({ edit = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun YouScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val me by vm.profile.collectAsState()
    val synced by vm.profileSynced.collectAsState()
    val profileError by vm.profileError.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    val liked by vm.liked.collectAsState()
    val plays by vm.plays.collectAsState()
    val weekPlays by vm.weekPlays.collectAsState()
    val topArtist by vm.topArtist.collectAsState()
    val vibration by vm.vibration.collectAsState()
    val theme by vm.theme.collectAsState()
    val p = me
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            AnimatedVisibility(p == null || !synced, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Card(colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Couldn't load your profile", fontWeight = FontWeight.Bold)
                        Text("Run supabase/fix_permissions.sql (then supabase/full_setup.sql) in the Supabase SQL Editor, then tap Refresh below.", fontSize = 13.sp)
                        if (profileError != null) Text(profileError!!, fontSize = 11.sp, color = Muted)
                    }
                }
            }
        }
        item {
            Row(Modifier.entrance(0), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p?.avatarUrl, 76, p?.isPremium == true)
                Column(Modifier.padding(start = 16.dp)) {
                    NameWithBadge(p?.discordName ?: "", p?.isOwner == true, 22)
                    Text(
                        when { p?.isOwner == true -> "Owner • Discord login"; p?.isPremium == true -> "Premium • Discord login"; else -> "Free • Discord login" },
                        color = if (p?.isPremium == true) PremiumGreen else Muted, fontSize = 13.sp,
                    )
                    if (p?.discordId != null) Text("Discord ID: ${p.discordId}", color = Muted, fontSize = 11.sp)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().entrance(1)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Premium", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Accent)
                    Text(
                        if (p?.isOwner == true) "Owner: lifetime premium"
                        else if (p?.isPremium == true) "Active until ${p.premiumUntil?.take(10)}"
                        else "Free plan", color = Muted, fontSize = 13.sp,
                    )
                    listOf(
                        "Download songs, listen offline", "Public playlists stay public",
                        "Green ring around your profile photo", "No ads (for everyone)",
                    ).forEach {
                        Row { Text("✓  ", color = PremiumGreen, fontWeight = FontWeight.Bold); Text(it, fontSize = 14.sp) }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().entrance(2)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Look & feel", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    listOf(listOf("Auto" to 0, "Dark" to 1), listOf("Light" to 2, "AMOLED" to 3)).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (label, mode) ->
                                FilterChip(
                                    selected = theme == mode, onClick = { vm.setTheme(mode) },
                                    label = { Text(label, maxLines = 1) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().entrance(3)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Vibration feedback", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("A tiny vibration when you tap buttons.", color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Switch(vibration, { vm.setVibration(it) })
                    }
                }
            }
        }
        item { Column {
            Text("Your stats", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox(weekPlays, "Plays this week", Modifier.weight(1f))
                    StatBox(plays, "Plays in total", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatBox(liked.size, "Liked songs", Modifier.weight(1f))
                    StatBox(dls.size, "Downloads", Modifier.weight(1f))
                }
            }
            if (topArtist != null) Text("Your top artist: $topArtist", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        } }
        item {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Download, null, tint = Accent)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text("Downloads", fontWeight = FontWeight.SemiBold)
                    Text(storageText(vm.downloads.sizeBytes(), dls.size), color = Muted, fontSize = 12.sp)
                }
            }
        }
        if (p?.isOwner == true) item {
            Button({ open(Overlay.Owner) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AdminPanelSettings, null); Text("  Owner panel")
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth().entrance(4)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Clean up", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    TextButton({ vm.clearHistory() }) { Icon(Icons.Default.History, null); Text("  Clear search history") }
                    TextButton({ vm.clearRecent() }) { Icon(Icons.Default.Delete, null); Text("  Clear recently played") }
                }
            }
        }
        item { OutlinedButton({ vm.refreshAll() }, Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Text("  Refresh") } }
        item { OutlinedButton({ vm.logout() }, Modifier.fillMaxWidth()) { Text("Log out") } }
        item { Text("Nova Music v2.0", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
        item { MadeBy() }
    }
}
