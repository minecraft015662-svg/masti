package com.legacy.music

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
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
    Column(Modifier.width(104.dp).bounceClick(onClick)) {
        Cover(t.localImage ?: t.image, 104)
        Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text(t.displayArtist(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
    }
}

/** "Album of the week": official playlist with its cover on the left. */
@Composable
private fun FeaturedBanner(p: Playlist, onClick: () -> Unit) {
    Box(
        Modifier.padding(16.dp, 6.dp).fillMaxWidth().height(88.dp).clip(RoundedCornerShape(16.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF16233F), Color(0xFF2A1F4A))))
            .bounceClick(onClick),
    ) {
        val img = p.bgUrl.ifBlank { p.coverUrl }
        if (img.isNotBlank()) {
            AsyncImage(model = img, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().kenBurns())
        }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)))
        Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                PlaylistCover(p, 64)
                Box(Modifier.align(Alignment.TopEnd).padding(3.dp)) { Tick(p, 16) }
            }
            Column(Modifier.padding(start = 14.dp)) {
                Text("ALBUM OF THE WEEK", color = GoldTick, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text(p.name, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("by ${p.ownerName}", color = Color.White.copy(alpha = .7f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun StatBox(value: Int, label: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    val shown by animateIntAsState(value, tween(900, easing = FastOutSlowInEasing), label = "stat")
    Column(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .10f), shape).padding(14.dp),
    ) {
        Text(shown.toString(), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Muted, fontSize = 12.sp)
    }
}

private fun sizeText(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb < 1) "${bytes / 1024} KB" else String.format(java.util.Locale.US, "%.0f MB", mb)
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

/** Two-column grid of songs you can start with one tap (the song that plays is highlighted). */
@Composable
private fun QuickPicks(vm: AppViewModel, list: List<Track>) {
    val now by vm.nowPlaying.collectAsState()
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list.take(6).chunked(2).forEachIndexed { r, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEachIndexed { c, t ->
                    val index = r * 2 + c
                    val current = now?.id == t.id
                    val bg by animateColorAsState(
                        if (current) Accent.copy(alpha = .22f) else MaterialTheme.colorScheme.onBackground.copy(alpha = .07f),
                        tween(300), label = "quickBg",
                    )
                    Row(
                        Modifier.weight(1f).entrance(index).clip(RoundedCornerShape(10.dp)).background(bg).bounceClick { vm.playFrom(list, index) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(t.localImage ?: t.image, 52, radius = 0)
                        Text(
                            t.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            color = if (current) Accent else Color.Unspecified, modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        if (current) EqBars(now?.isPlaying == true, Modifier.padding(end = 10.dp))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun HomeScreen(vm: AppViewModel, open: (Overlay) -> Unit, goTab: (Int) -> Unit = {}) {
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

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 8.dp)) {
        item { NovaBar() }
        item {
            Row(Modifier.padding(16.dp, 10.dp, 16.dp, 0.dp).entrance(0), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    greeting(me?.discordName), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Icon(Icons.Default.AutoAwesome, null, tint = GoldTick, modifier = Modifier.size(18.dp).spin(6000))
            }
        }
        if (cfg.announcement.isNotBlank()) item {
            Card(Modifier.padding(16.dp, 8.dp).fillMaxWidth().entrance(1), colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f))) {
                Text(cfg.announcement, Modifier.padding(16.dp))
            }
        }
        if (featured != null) item { Box(Modifier.entrance(1)) { FeaturedBanner(featured) { open(Overlay.Pl(featured)) } } }
        item {
            val shape = RoundedCornerShape(16.dp)
            Row(
                Modifier.padding(16.dp, 4.dp).fillMaxWidth().entrance(2).clip(shape)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF231417), Color(0xFF3A2316))))
                    .border(1.dp, Color.White.copy(alpha = .08f), shape)
                    .bounceClick { vm.dailyMix() }.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Shuffle, null, tint = Color(0xFFFF8A65), modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text("Daily Mix", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    Text("${vm.mixCount()} songs you love • tap to play", color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
                }
                Icon(Icons.Default.PlayArrow, "Play", tint = Color.White, modifier = Modifier.size(30.dp).pulse(amount = 0.15f))
            }
        }
        val picks = (recent + tracks).distinctBy { it.id }
        if (picks.size >= 2) item { QuickPicks(vm, picks) }
        if (recent.isNotEmpty()) {
            item { SectionHeader("Recently played", "Clear", { vm.clearRecent() }, icon = Icons.Default.Schedule) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(recent) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.play(recent, i) } } }
                }
            }
        }
        if (mine.isNotEmpty()) {
            item { SectionHeader("Your playlists", "See all", { goTab(3) }) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(mine) { i, p -> Box(Modifier.entrance(i)) { PlaylistCard(p) { open(Overlay.Pl(p)) } } }
                }
            }
        }
        if (pubs.isNotEmpty()) {
            item { SectionHeader("Top playlists", "Most played", {}, link = false) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(pubs) { i, p -> Box(Modifier.entrance(i)) { PlaylistCard(p) { open(Overlay.Pl(p)) } } }
                }
            }
        }
        if (liked.isNotEmpty()) {
            item { SectionHeader("Listen again", "", {}) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(liked) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.play(liked, i) } } }
                }
            }
        }
        if (hits.isNotEmpty()) {
            item { SectionHeader("Top this month", "", {}) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(hits) { i, t -> Box(Modifier.entrance(i)) { TrackTile(t) { vm.playFrom(hits, i) } } }
                }
            }
        }
        item { SectionHeader("Trending now", "Play all", { vm.play(tracks, 0) }) }
        when {
            tracks.isNotEmpty() -> itemsIndexed(tracks) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.playFrom(tracks, i) } }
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

/** The Nova Music logo (same picture everywhere in the app). */
@Composable
fun NovaMark(size: Int = 34, radius: Int = 9, modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.nova_logo), "Nova Music", contentScale = ContentScale.Crop,
        modifier = modifier.size(size.dp).clip(RoundedCornerShape(radius.dp)),
    )
}

/** Logo + app name row shown at the top of Home, Library and You (Search has its own bar with the same logo). */
@Composable
fun NovaBar(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(16.dp, 10.dp, 16.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
        NovaMark()
        Spacer(Modifier.width(10.dp))
        Text("Nova Music", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Top bar of the Search tab: logo + app name on the left, bell, search and profile photo on the right. */
@Composable
private fun SearchHeader(avatar: String?, premium: Boolean, onBell: () -> Unit, onSearch: () -> Unit, onProfile: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp, 12.dp, 0.dp), verticalAlignment = Alignment.CenterVertically) {
        NovaMark()
        Spacer(Modifier.width(10.dp))
        Text("Nova Music", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        IconButton(onBell) { Icon(Icons.Outlined.NotificationsNone, "Notifications", modifier = Modifier.size(26.dp)) }
        IconButton(onSearch) { Icon(Icons.Default.Search, "Search", modifier = Modifier.size(26.dp)) }
        Box(Modifier.padding(start = 4.dp).clip(CircleShape).clickable(onClick = onProfile)) { Avatar(avatar, 34, premium) }
    }
}

@Composable
private fun AlbumTile(a: AlbumHit, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Column(modifier.width(124.dp).bounceClick(onClick)) {
        Box(Modifier.then(if (selected) Modifier.border(2.dp, Accent, shape) else Modifier)) { Cover(a.image, 124, radius = 10) }
        Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
        Text(if (a.isAlbum) a.artist else "Playlist · ${a.artist}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SearchScreen(vm: AppViewModel, open: (Overlay) -> Unit, goTab: (Int) -> Unit = {}) {
    val results by vm.results.collectAsState()
    val discordRows by vm.discordSearchResults.collectAsState()
    val mainstreamTracks by vm.mainstreamCatalogResults.collectAsState()
    val exactMatches by vm.exactMatchResults.collectAsState()
    val discoveryTracks by vm.discoveryResults.collectAsState()
    val providerErrors by vm.searchProviderErrors.collectAsState()
    val artistHits by vm.artistResults.collectAsState()
    val albums by vm.albumResults.collectAsState()
    val albumSongs by vm.albumSongs.collectAsState()
    val searching by vm.searching.collectAsState()
    val missing by vm.missingSongs.collectAsState()
    val recent by vm.recent.collectAsState()
    val history by vm.searchHistory.collectAsState()
    val explore by vm.explore.collectAsState()
    val hits by vm.hits.collectAsState()
    val home by vm.home.collectAsState()
    val online by vm.online.collectAsState()
    val me by vm.profile.collectAsState()
    val cfg by vm.config.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    var q by rememberSaveable { mutableStateOf("") }
    val suggestions = explore.ifEmpty { hits }.ifEmpty { home }
    val focus = remember { FocusRequester() }

    val pendingArtist by vm.pendingQuery.collectAsState()
    LaunchedEffect(pendingArtist) {
        pendingArtist?.let { q = it; if (online) vm.search(it, save = true); vm.pendingQuery.value = null }
    }
    val following by vm.following.collectAsState()

    LaunchedEffect(Unit) { vm.ensureExplore() }
    // Live search: starts by itself shortly after you stop typing
    LaunchedEffect(q) {
        // Cancel/clear the prior query immediately; the ViewModel also cancels the underlying
        // iTunes OkHttp call so late metadata cannot overwrite the newer input.
        vm.clearResults()
        if (q.isNotBlank() && online) { delay(250); vm.search(q, save = false) }
    }

    // The album under "Album songs": the first (most played) album, or the one the person tapped
    var pickedAlbum by remember(albums) { mutableStateOf<String?>(null) }
    val shownAlbum = albums.firstOrNull { it.id == pickedAlbum } ?: albums.firstOrNull()
    LaunchedEffect(shownAlbum?.id) { vm.loadAlbum(shownAlbum?.id) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            SearchHeader(
                avatar = me?.avatarUrl, premium = me?.isPremium == true,
                onBell = { vm.message.tryEmit(cfg.announcement.ifBlank { "No new notifications" }) },
                onSearch = { focus.requestFocus() },
                onProfile = { goTab(4) },
            )
        }
        item { Text("Search", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 14.dp, 16.dp, 0.dp).entrance(0)) }
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Songs, artists, albums...", color = Muted) },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = Muted) },
                trailingIcon = {
                    AnimatedVisibility(q.isNotEmpty(), enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                        IconButton({ q = "" }) { Icon(Icons.Default.Close, "Clear", tint = Accent, modifier = Modifier.size(20.dp)) }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface, unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .25f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = .12f),
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(q, save = true) }),
                modifier = Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 12.dp).focusRequester(focus),
            )
        }
        item {
            AnimatedVisibility(searching, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                GradientLoader(Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
        }

        item {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { PillChip("Recently Played", q.isBlank()) { q = "" } }
                items(listOf("Punjabi", "Hindi", "English", "Old Hindi", "Lofi", "Party", "Romantic")) { c ->
                    PillChip(c, q == c) { q = c; if (online) vm.search(c, save = true) }
                }
            }
        }
        if (!online) {
            // ----- Offline: only downloaded songs can be searched and played -----
            val local = if (q.isBlank()) dls else dls.filter { it.title.contains(q, true) || it.artist.contains(q, true) }
            item { SectionHeader("Downloaded songs", if (dls.isEmpty()) "" else "${local.size} songs", {}, link = false) }
            if (local.isEmpty()) item {
                Text(
                    if (dls.isEmpty()) "You are offline and have no downloaded songs yet." else "No downloaded song matches \"$q\".",
                    color = Muted, modifier = Modifier.padding(16.dp),
                )
            }
            itemsIndexed(local) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(local, i) } }
        } else if (q.isBlank()) {
            // ----- Nothing typed yet: the recently played list comes first, like Legacy Music -----
            if (recent.isNotEmpty()) {
                item { SectionHeader("Recently played", "Clear", { vm.clearRecent() }, icon = Icons.Default.Schedule) }
                itemsIndexed(recent.take(12)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(recent, i) } }
            }
            if (dls.isNotEmpty()) {
                item { SectionHeader("Downloads", "See all", { open(Overlay.Downloads) }, icon = Icons.Default.Download) }
                itemsIndexed(dls.take(4)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(dls, i) } }
            }
            if (history.isNotEmpty()) {
                item { SectionHeader("Recent searches", "Clear", { vm.clearHistory() }, icon = Icons.Default.History) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(history) { h -> PillChip(h, false) { q = h; vm.search(h, save = true) } }
                    }
                }
            }
            if (suggestions.isNotEmpty()) {
                item { SectionTitle("Trending now") }
                itemsIndexed(suggestions.take(10)) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.playFrom(suggestions.take(10), i) } }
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
        } else {
            // ----- Results: Artist, Album, Album songs, then every matching song (most played first) -----
            val hasAny = results.isNotEmpty() || discordRows.isNotEmpty() || mainstreamTracks.isNotEmpty() || exactMatches.isNotEmpty() || discoveryTracks.isNotEmpty() ||
                artistHits.isNotEmpty() || albums.isNotEmpty()
            if (searching && !hasAny) items(5) { SkeletonRow() }
            if (!searching && !hasAny) item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.SearchOff, null, tint = Muted, modifier = Modifier.size(48.dp))
                    Text(if (providerErrors.isNotEmpty()) "Search incomplete" else "No songs found",
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                    val message = when {
                        providerErrors.isNotEmpty() -> "One or more catalog providers could not be reached, so results may be incomplete. Check your connection and try again."
                        missing.isNotEmpty() -> "\"${missing.first()}\" exists, but no authorized full-length stream was found in Nova's sources."
                        else -> "Try another spelling or include the artist name."
                    }
                    Text(message, color = Muted, fontSize = 13.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    if (providerErrors.isNotEmpty()) {
                        Text("Provider diagnostics: ${providerErrors.entries.joinToString { "${it.key} (${it.value})" }}",
                            color = Muted, fontSize = 10.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            if (discordRows.isNotEmpty()) {
                item { SectionHeader("Discord website results", "${discordRows.size}", {}, link = false) }
                item {
                    Text(
                        "Same search results as music.sarthak.bond. The app finds a matching authorized stream before playing; website URLs are not played directly.",
                        color = Muted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 3.dp),
                    )
                }
                itemsIndexed(discordRows) { i, t ->
                    TrackRow(vm, t, Modifier.entrance(i)) { vm.playWebsiteTrack(t) }
                }
            }

            if (mainstreamTracks.isNotEmpty()) {
                item { SectionHeader("Mainstream Catalog · Metadata only", "${mainstreamTracks.size}", {}, link = false) }
                itemsIndexed(mainstreamTracks) { i, t ->
                    TrackRow(vm, t, Modifier.entrance(i)) {
                        vm.message.tryEmit("This catalog row is metadata only; no authorized full-length stream is available.")
                    }
                }
            }

            // Real artist accounts first; if none match the words, the artists of the top songs
            // Audius searchArtists returns creator accounts, not verified performers.
            // Do not promote track uploaders to singer/artist identities.
            val artists = artistHits.map { it.name to it.image }
            if (artists.isNotEmpty()) {
                item { SectionHeader("Audius creators", "", {}) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        itemsIndexed(artists) { i, (name, image) ->
                            val fol = name in following
                            val starScale by animateFloatAsState(
                                if (fol) 1.2f else 1f, spring(dampingRatio = Spring.DampingRatioHighBouncy, stiffness = Spring.StiffnessMedium), label = "star",
                            )
                            Column(
                                Modifier.width(104.dp).entrance(i).bounceClick { q = name; vm.search(name, save = true) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Box {
                                    Avatar(image, 104, false)
                                    Box(
                                        Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f))
                                            .clickable { vm.toggleFollow(name) },
                                        Alignment.Center,
                                    ) {
                                        Icon(
                                            if (fol) Icons.Default.Star else Icons.Default.StarBorder, "Follow",
                                            tint = if (fol) GoldTick else Color.White,
                                            modifier = Modifier.size(16.dp).graphicsLayer { scaleX = starScale; scaleY = starScale },
                                        )
                                    }
                                }
                                Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                                Text("Creator account", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }

            if (albums.isNotEmpty()) {
                item { SectionHeader("Albums & Playlists", "", {}) }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        itemsIndexed(albums) { i, a ->
                            AlbumTile(a, a.id == shownAlbum?.id, Modifier.entrance(i)) { pickedAlbum = a.id }
                        }
                    }
                }
                if (albumSongs.isNotEmpty()) {
                    item { SectionHeader(if (shownAlbum?.isAlbum == false) "Playlist songs" else "Album songs", "${albumSongs.size} ${if (albumSongs.size == 1) "song" else "songs"}", {}, link = false) }
                    itemsIndexed(albumSongs) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(albumSongs, i) } }
                }
            }

            if (providerErrors.isNotEmpty() && hasAny) item {
                Text("Some catalogs could not be reached: ${providerErrors.entries.joinToString { "${it.key} (${it.value})" }}",
                    color = Muted, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            if (exactMatches.isNotEmpty()) {
                item { SectionHeader("Exact Match", "${exactMatches.size}", {}, link = false) }
                itemsIndexed(exactMatches) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(exactMatches, i) } }
            }
            if (discoveryTracks.isNotEmpty()) {
                item { SectionHeader("Songs", "${discoveryTracks.size}", {}, link = false) }
                if (results.isNotEmpty()) item {
                    Row(Modifier.padding(16.dp, 0.dp, 16.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GradientPill("Play all", Icons.Default.PlayArrow) { vm.play(results, 0) }
                        PillButton("Shuffle", Icons.Default.Shuffle) { vm.shufflePlay(results) }
                    }
                }
                itemsIndexed(discoveryTracks.filter { it.playbackStatus == "PLAYABLE" }) { i, t ->
                    TrackRow(vm, t, Modifier.entrance(i)) { vm.playFrom(results, results.indexOfFirst { it.id == t.id }.coerceAtLeast(0)) }
                }
            }
        }
        item { MadeBy() }
    }
}

@Composable
private fun LibRow(brush: Brush, icon: ImageVector, title: String, sub: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.fillMaxWidth().bounceClick(onClick).padding(16.dp, 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(brush), Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.pulse(amount = 0.1f))
        }
        Column(Modifier.padding(start = 14.dp)) {
            Text(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
            Text(sub, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
fun PlaylistsHubScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val mine by vm.myPlaylists.collectAsState()
    val communityPlaylists by vm.publicPlaylists.collectAsState()
    val loading by vm.playlistsLoading.collectAsState()
    val liked by vm.liked.collectAsState()
    val profile by vm.profile.collectAsState()
    LaunchedEffect(Unit) { vm.refreshPlaylists() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { NovaBar() }
        item {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                Text("Your sound, your way", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Playlists", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Text("Collections for every mood and moment", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(Modifier.weight(1f).height(104.dp).bounceClick { open(Overlay.Liked) }, colors = CardDefaults.cardColors(containerColor = Color(0xFF30205A)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Icon(Icons.Default.Favorite, null, tint = Color(0xFFFF9CCB))
                        Column {
                            Text("Liked Songs", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("${liked.size} tracks", color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
                        }
                    }
                }
                Card(Modifier.weight(1f).height(104.dp).bounceClick { open(Overlay.NewPlaylist) }, colors = CardDefaults.cardColors(containerColor = Color(0xFF172B4A)), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Icon(Icons.Default.Add, null, tint = Color(0xFF9BC7FF))
                        Column {
                            Text("Create playlist", color = Color.White, fontWeight = FontWeight.Bold)
                            Text("Start a new collection", color = Color.White.copy(alpha = .7f), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your playlists", fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${mine.size}", color = Muted, fontSize = 12.sp)
            }
        }
        if (loading && mine.isEmpty()) item { Box(Modifier.fillMaxWidth().padding(28.dp), Alignment.Center) { CircularProgressIndicator() } }
        if (!loading && mine.isEmpty()) item {
            Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.QueueMusic, null, tint = Accent2, modifier = Modifier.size(42.dp))
                Text("Your next favorite collection starts here", fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 10.dp))
                Text("Create a playlist and bring your favorite tracks together.", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                GradientButton("Create playlist", Modifier.padding(top = 14.dp)) { open(Overlay.NewPlaylist) }
            }
        }
        itemsIndexed(mine) { i, playlist ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).entrance(i).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surface).bounceClick { open(Overlay.Pl(playlist)) }.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(playlist, 62)
                Column(Modifier.weight(1f).padding(start = 13.dp)) {
                    Text(playlist.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${if (playlist.isPublic) "Public" else "Private"} · by ${playlist.ownerName.ifBlank { profile?.discordName ?: "You" }}", color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Icons.Default.ChevronRight, null, tint = Muted)
            }
        }
        if (communityPlaylists.isNotEmpty()) {
            item { SectionHeader("Community playlists", "", {}) }
            itemsIndexed(communityPlaylists) { i, playlist -> Box(Modifier.entrance(i)) { PlaylistCard(playlist, width = 136) { open(Overlay.Pl(playlist)) } } }
        }
        item { MadeBy() }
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
    var deleting by remember { mutableStateOf<Playlist?>(null) }

    // Always reload playlists when the Library opens
    LaunchedEffect(Unit) { vm.refreshPlaylists() }

    LazyColumn(Modifier.fillMaxSize()) {
        item { NovaBar() }
        item { Text("Library", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 10.dp)) }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GradientPill("Playlist", Icons.Default.Add) { open(Overlay.NewPlaylist) }
            }
        }
        if (!premium) item {
            Text("Free plan: 1 private playlist. Premium unlocks public playlists and downloads.", color = Muted,
                modifier = Modifier.padding(16.dp, 8.dp), fontSize = 13.sp)
        }
        item {
            LibRow(
                Brush.linearGradient(listOf(Color(0xFF6D5BD0), Color(0xFF4D8DFF))), Icons.Default.Favorite,
                "Liked songs", "${liked.size} songs", Modifier.entrance(0),
            ) { open(Overlay.Liked) }
        }
        item {
            LibRow(
                Brush.linearGradient(listOf(Color(0xFF1ABC9C), Color(0xFF0E8E8A))), Icons.Default.Download, "Downloads",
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
            var menu by remember { mutableStateOf(false) }
            Row(
                Modifier.fillMaxWidth().entrance(i + 2).bounceClick { open(Overlay.Pl(p)) }.padding(16.dp, 3.dp, 4.dp, 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistCover(p, 44)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.Medium, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(4.dp))
                        Tick(p, 16)
                    }
                    Text(if (p.isPublic) "Public" else "Private", color = Muted, fontSize = 12.sp)
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More options") }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Open") }, onClick = { menu = false; open(Overlay.Pl(p)) })
                        DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; deleting = p })
                    }
                }
            }
        }
        item { MadeBy() }
    }

    deleting?.let { p ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete playlist?") },
            text = { Text("\"${p.name}\" will be deleted permanently.") },
            confirmButton = { TextButton({ deleting = null; vm.deletePlaylist(p) }) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } },
        )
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
        else Row(Modifier.padding(16.dp, 4.dp, 16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            GradientPill("Play", Icons.Default.PlayArrow) { vm.play(list, 0) }
            PillButton("Shuffle", Icons.Default.Shuffle) { vm.shufflePlay(list) }
            Spacer(Modifier.weight(1f))
            Text("${list.size} songs", color = Muted, fontSize = 13.sp)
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
    val ctx = LocalContext.current
    LaunchedEffect(p.id, version) {
        loading = true
        if (p.id.startsWith("webpanel:") || p.id.startsWith("discord:")) {
            // Webpanel playlists: always show the latest cover / banner / name sent by the website.
            val loaded = runCatching { vm.webPlaylist(p.id) }.getOrNull()
            if (loaded != null) {
                loaded.first?.let { info ->
                    p = p.copy(
                        name = info.name.ifBlank { p.name },
                        coverUrl = info.coverUrl.ifBlank { p.coverUrl },
                        bgUrl = info.bgUrl.ifBlank { p.bgUrl },
                    )
                }
                tracks = loaded.second
            } else tracks = vm.playlistTracks(p.id)
        } else tracks = vm.playlistTracks(p.id)
        loading = false
    }
    val hasBg = p.bgUrl.isNotBlank()
    val pageColor = MaterialTheme.colorScheme.background

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().clipToBounds()) {
                // Banner photo that fades into the page background
                if (hasBg) {
                    AsyncImage(model = p.bgUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize().kenBurns())
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.verticalGradient(listOf(Color.Black.copy(alpha = .15f), Color.Black.copy(alpha = .4f), pageColor)),
                        ),
                    )
                }
                CompositionLocalProvider(LocalContentColor provides (if (hasBg) Color.White else LocalContentColor.current)) {
                    Column(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                            Spacer(Modifier.weight(1f))
                            if (mine) IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, "Delete") }
                        }
                        Spacer(Modifier.height(if (hasBg) 70.dp else 0.dp))
                        Row(Modifier.padding(16.dp, 0.dp), verticalAlignment = Alignment.Bottom) {
                            Box {
                                PlaylistCover(p, 120)
                                Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) { Tick(p, 26) }
                            }
                            Column(Modifier.padding(start = 16.dp)) {
                                Text(p.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (p.official) Text("Official playlist", color = GoldTick, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier.size(24.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
                                        Alignment.Center,
                                    ) { Text(p.ownerName.take(1).uppercase(), fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                    Spacer(Modifier.width(8.dp))
                                    Text(if (p.source == "discord") "Discord • ${p.ownerName}" else p.ownerName, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                    if (p.ownerVerified) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Default.Verified, null, tint = GoldTick, modifier = Modifier.size(14.dp))
                                    }
                                }
                                Text("@${p.ownerName} • ${if (p.isPublic) "Public" else "Private"}", color = Muted, fontSize = 12.sp)
                                Text("${tracks.size} songs", color = Muted, fontSize = 12.sp)
                            }
                        }
                        Row(Modifier.padding(16.dp, 10.dp, 16.dp, 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GradientPill("Play", Icons.Default.PlayArrow, enabled = tracks.isNotEmpty()) {
                                if (p.source == "discord") vm.playWebsitePlaylist(tracks) else vm.play(tracks, 0)
                            }
                            PillButton("Shuffle", Icons.Default.Shuffle, enabled = tracks.isNotEmpty()) {
                                if (p.source == "discord") vm.playWebsitePlaylist(tracks, shuffle = true) else vm.shufflePlay(tracks)
                            }
                            if (mine) PillButton("Edit", Icons.Default.Edit) { edit = true }
                        }
                        Row(Modifier.padding(16.dp, 8.dp, 16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PillButton("Share", Icons.Default.Share) {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, if (p.source == "discord") "${Config.WEBPANEL_URL.trimEnd('/')}/p/${p.shareCode}" else "Listen to \"${p.name}\" by ${p.ownerName} on Nova Music (${tracks.size} songs)")
                                }
                                ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                            if (p.source != "discord") PillButton("Download", Icons.Default.Download) { vm.downloadAll(tracks) }
                        }
                    }
                }
            }
        }
        when {
            loading && tracks.isEmpty() -> items(4) { SkeletonRow() }
            tracks.isEmpty() -> item {
                Text(
                    if (mine) "This playlist is empty. Open the ⋮ menu on any song and choose \"Add to playlist\"."
                    else "This playlist has no songs yet.",
                    color = Muted, modifier = Modifier.padding(16.dp),
                )
            }
            else -> itemsIndexed(tracks) { i, t ->
                TrackRow(
                    vm, t, Modifier.entrance(i),
                    onRemove = if (mine) ({ vm.removeFromPlaylist(p.id, t.id) }) else null,
                ) { if (p.source == "discord") vm.playWebsiteTrack(t) else vm.play(tracks, i) }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(if (me?.isPremium == true) "Public playlist" else "Public (Premium only)", Modifier.weight(1f))
                        Switch(p.isPublic, { v -> p = p.copy(isPublic = v); vm.setPublic(p, v) }, enabled = me?.isPremium == true)
                    }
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

/** Segmented control (Auto | Dark | White | AMOLED). */
@Composable
private fun Segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(3.dp)) {
        val cell = maxWidth / options.size
        val x by animateDpAsState(cell * selected, spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow), label = "segX")
        Box(
            Modifier.offset(x = x).width(cell).height(36.dp).clip(RoundedCornerShape(10.dp))
                .background(Brush.horizontalGradient(listOf(Accent.copy(alpha = .35f), Accent2.copy(alpha = .35f)))),
        )
        Row {
            options.forEachIndexed { i, label ->
                val sel = i == selected
                Box(
                    Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp)).clickable { onSelect(i) },
                    Alignment.Center,
                ) {
                    Text(
                        label, fontSize = 14.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal,
                        color = if (sel) MaterialTheme.colorScheme.onBackground else Muted,
                    )
                }
            }
        }
    }
}

/** Dark card with a thin border (Look & feel, stats...). */
@Composable
private fun SettingsCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .10f), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun ActionRow(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, modifier = Modifier.size(22.dp))
        Text(text, fontSize = 15.sp, modifier = Modifier.padding(start = 16.dp))
    }
}

private fun dateText(iso: String?): String =
    iso?.take(10)?.split("-")?.takeIf { it.size == 3 }?.reversed()?.joinToString("/") ?: ""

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
    val autoplay by vm.autoplay.collectAsState()
    val followed by vm.following.collectAsState()
    val theme by vm.theme.collectAsState()
    val p = me
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Row(verticalAlignment = Alignment.CenterVertically) { NovaMark(); Spacer(Modifier.width(10.dp)); Text("Nova Music", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) } }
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
                Avatar(p?.avatarUrl, 64, p?.isPremium == true)
                Column(Modifier.padding(start = 14.dp)) {
                    NameWithBadge(p?.discordName ?: "", p?.isOwner == true, 20)
                    Text(
                        "@${p?.discordName ?: ""} · " + when { p?.isOwner == true -> "Owner"; p?.isPremium == true -> "Premium"; else -> "Free" } + " · Discord login",
                        color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        item {
            val shape = RoundedCornerShape(16.dp)
            val shineT = rememberInfiniteTransition(label = "shine")
            val shine by shineT.animateFloat(
                initialValue = -400f, targetValue = 1200f,
                animationSpec = infiniteRepeatable(tween(3800, easing = LinearEasing)), label = "shineX",
            )
            Column(
                Modifier.fillMaxWidth().entrance(1).clip(shape)
                    .background(Brush.linearGradient(listOf(Color(0xFF241A45), Color(0xFF3A1A2C), Color(0xFF2C1A12))))
                    .background(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = .07f), Color.Transparent), start = Offset(shine, 0f), end = Offset(shine + 300f, 300f)))
                    .border(1.dp, Color(0xFFB04A7A).copy(alpha = .55f), shape).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.WorkspacePremium, null, tint = GoldTick, modifier = Modifier.size(22.dp))
                    Text("Premium", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.padding(start = 8.dp))
                }
                Text(
                    when {
                        p?.isOwner == true -> "Owner: lifetime premium"
                        p?.isPremium == true -> "You have Premium. Thank you!"
                        else -> "Free plan"
                    }, color = Color.White.copy(alpha = .7f), fontSize = 13.sp,
                )
                if (p?.isPremium == true && p.isOwner.not()) Text("Active until ${dateText(p.premiumUntil)}", color = Color.White.copy(alpha = .7f), fontSize = 13.sp)
                Spacer(Modifier.height(2.dp))
                listOf(
                    "Create & edit playlists", "Download songs, listen offline", "Premium ring around your profile photo",
                    "Public playlists stay public", "No ads (for everyone)",
                ).forEach {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Check, null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(18.dp))
                        Text(it, fontSize = 14.sp, color = Color.White, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
        item {
            SettingsCard(Modifier.entrance(2)) {
                Text("Look & feel", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Segmented(listOf("Auto", "Dark", "White", "AMOLED"), theme) { vm.setTheme(it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Autoplay", fontWeight = FontWeight.Medium)
                        Text("When your songs end, similar songs keep playing.", color = Muted, fontSize = 12.sp)
                    }
                    Switch(autoplay, { vm.setAutoplay(it) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Vibration feedback", fontWeight = FontWeight.Medium)
                        Text("A tiny vibration when you tap buttons.", color = Muted, fontSize = 12.sp)
                    }
                    Switch(vibration, { vm.setVibration(it) })
                }
            }
        }
        item { Column {
            Text("Your stats", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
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
            Column {
                Text("Followed artists", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (followed.isEmpty()) Text("Search an artist and tap Follow. They will show up here.", color = Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                else LazyRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(followed) { a -> PillChip(a, false) { vm.openArtist(a) } }
                }
            }
        }
        item {
            Column {
                if (p?.isOwner == true) ActionRow(Icons.Default.AdminPanelSettings, "Owner panel") { open(Overlay.Owner) }
                ActionRow(Icons.Default.Refresh, "Refresh") { vm.refreshAll() }
                ActionRow(Icons.Default.Download, "Downloads · ${sizeText(vm.downloads.sizeBytes())} used") { open(Overlay.Downloads) }
                ActionRow(Icons.Default.History, "Clear search history") { vm.clearHistory() }
                ActionRow(Icons.Default.Delete, "Clear recently played") { vm.clearRecent() }
                ActionRow(Icons.AutoMirrored.Filled.Logout, "Log out") { vm.logout() }
            }
        }
        item { Text("Nova Music v2.0", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
        item { MadeBy() }
    }
}
