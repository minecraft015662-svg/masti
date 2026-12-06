package com.legacy.music

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
            Text("OFFICIAL PLAYLIST", color = GoldTick, fontSize = 11.sp, fontWeight = FontWeight.Bold)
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

    LazyColumn(Modifier.fillMaxSize()) {
        item { Text(greeting(me?.discordName), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp).entrance(0)) }
        if (cfg.announcement.isNotBlank()) item {
            Card(Modifier.padding(16.dp, 8.dp).fillMaxWidth().entrance(1), colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f))) {
                Text(cfg.announcement, Modifier.padding(16.dp))
            }
        }
        if (featured != null) item { Box(Modifier.entrance(1)) { FeaturedBanner(featured) { open(Overlay.Pl(featured)) } } }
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
            item { SectionTitle("Recently played") }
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
            item { SectionTitle("Playlists for you") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    itemsIndexed(pubs) { i, p -> Box(Modifier.entrance(i)) { PlaylistCard(p) { open(Overlay.Pl(p)) } } }
                }
            }
        }
        item { SectionTitle("Indian vibes") }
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

@Composable
fun SearchScreen(vm: AppViewModel) {
    val results by vm.results.collectAsState()
    val searching by vm.searching.collectAsState()
    val recent by vm.recent.collectAsState()
    var q by remember { mutableStateOf("") }
    val chips = listOf("Punjabi", "Hindi", "Bollywood", "Desi hip hop", "Bhojpuri", "Tamil", "Telugu", "Old Hindi", "Lofi Hindi")
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Songs, artists...") },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    AnimatedVisibility(q.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                        IconButton({ q = "" }) { Icon(Icons.Default.Close, "Clear") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.search(q) }),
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
                items(chips) { c -> AssistChip(onClick = { q = c; vm.search(c) }, label = { Text(c) }) }
            }
        }
        if (searching && results.isEmpty()) items(5) { SkeletonRow() }
        if (results.isEmpty() && !searching && recent.isNotEmpty()) {
            item { SectionTitle("Recently played") }
            itemsIndexed(recent) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(recent, i) } }
        }
        itemsIndexed(results) { i, t -> TrackRow(vm, t, Modifier.entrance(i)) { vm.play(results, i) } }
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
    var create by remember { mutableStateOf(false) }

    // Always reload playlists when the Library opens
    LaunchedEffect(Unit) { vm.refreshPlaylists() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Library", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                FilledTonalButton({ create = true }) { Icon(Icons.Default.Add, null); Text(" Playlist") }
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

    if (create) {
        var name by remember { mutableStateOf("") }
        var pub by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { create = false },
            title = { Text("New playlist") },
            text = {
                Column {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (premium) "Public" else "Public (Premium only)", Modifier.weight(1f))
                        Switch(pub, { pub = it }, enabled = premium)
                    }
                }
            },
            confirmButton = { TextButton({ if (name.isNotBlank()) { vm.createPlaylist(name.trim(), pub); create = false } }) { Text("Create") } },
            dismissButton = { TextButton({ create = false }) { Text("Cancel") } },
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
                Button({ if (tracks.isNotEmpty()) vm.play(tracks, 0) }, Modifier.padding(horizontal = 16.dp), enabled = tracks.isNotEmpty()) {
                    Icon(Icons.Default.PlayArrow, null); Text(" Play all")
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
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                    OutlinedTextField(cover, { cover = it }, label = { Text("Photo / GIF link") }, singleLine = true)
                    OutlinedTextField(bg, { bg = it }, label = { Text("Background photo / GIF link") }, singleLine = true)
                    Text("Paste a direct link (like .../abc.gif or .jpg). Leave a field empty to remove it.", color = Muted, fontSize = 12.sp)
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
    val dls by vm.downloads.items.collectAsState()
    val liked by vm.liked.collectAsState()
    val plays by vm.plays.collectAsState()
    val theme by vm.theme.collectAsState()
    val p = me
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            AnimatedVisibility(p == null || !synced, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Card(colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Couldn't load your profile", fontWeight = FontWeight.Bold)
                        Text("Run supabase/full_setup.sql in the Supabase SQL Editor, then tap Refresh below.", fontSize = 13.sp)
                    }
                }
            }
        }
        item {
            Row(Modifier.entrance(0), verticalAlignment = Alignment.CenterVertically) {
                Cover(p?.avatarUrl, 64)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(p?.discordName ?: "", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when { p?.isOwner == true -> "Owner • Discord login"; p?.isPremium == true -> "Premium • Discord login"; else -> "Free • Discord login" },
                        color = Muted, fontSize = 13.sp,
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
                    listOf("Download songs, listen offline", "Public playlists", "No ads (for everyone)")
                        .forEach { Text("✓  $it", fontSize = 14.sp) }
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
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Your stats", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Total plays: $plays", color = Muted, fontSize = 14.sp)
                    Text("Liked songs: ${liked.size}", color = Muted, fontSize = 14.sp)
                    Text("Downloads: ${dls.size}", color = Muted, fontSize = 14.sp)
                }
            }
        }
        if (p?.isOwner == true) item {
            Button({ open(Overlay.Owner) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AdminPanelSettings, null); Text("  Owner panel")
            }
        }
        item { OutlinedButton({ vm.refreshAll() }, Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Text("  Refresh") } }
        item { OutlinedButton({ vm.logout() }, Modifier.fillMaxWidth()) { Text("Log out") } }
        item { MadeBy() }
    }
}
