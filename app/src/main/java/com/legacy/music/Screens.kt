package com.legacy.music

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val tracks by vm.home.collectAsState()
    val pubs by vm.publicPlaylists.collectAsState()
    val cfg by vm.config.collectAsState()
    LazyColumn(Modifier.fillMaxSize()) {
        if (cfg.announcement.isNotBlank()) item {
            Card(Modifier.padding(16.dp).fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Accent.copy(alpha = .25f))) {
                Text(cfg.announcement, Modifier.padding(16.dp))
            }
        }
        if (pubs.isNotEmpty()) {
            item { SectionTitle("Public playlists") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(pubs) { p ->
                        Column(Modifier.width(130.dp).clickable { open(Overlay.Pl(p)) }) {
                            Box(Modifier.size(130.dp).clip(RoundedCornerShape(10.dp)).background(CardBg), Alignment.Center) {
                                Icon(Icons.Default.QueueMusic, null, tint = Accent, modifier = Modifier.size(48.dp))
                            }
                            Text(p.name, maxLines = 1, fontWeight = FontWeight.SemiBold)
                            Text("by ${p.ownerName}", color = Muted, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
        item { SectionTitle("Trending this week") }
        itemsIndexed(tracks) { i, t -> TrackRow(vm, t) { vm.play(tracks, i) } }
    }
}

@Composable
fun SearchScreen(vm: AppViewModel) {
    val results by vm.results.collectAsState()
    var q by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true,
            placeholder = { Text("Song, artist...") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.search(q) }),
            modifier = Modifier.fillMaxWidth().padding(16.dp),
        )
        LazyColumn { itemsIndexed(results) { i, t -> TrackRow(vm, t) { vm.play(results, i) } } }
    }
}

@Composable
fun LibraryScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val mine by vm.myPlaylists.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    val profile by vm.profile.collectAsState()
    val premium = profile?.isPremium == true
    var create by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Library", fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                FilledTonalButton({ create = true }) { Icon(Icons.Default.Add, null); Text(" Playlist") }
            }
        }
        if (!premium) item {
            Text("Free plan: sirf 1 private playlist. Premium me public playlists + downloads.", color = Muted,
                modifier = Modifier.padding(horizontal = 16.dp), fontSize = 13.sp)
        }
        items(mine) { p ->
            Row(Modifier.fillMaxWidth().clickable { open(Overlay.Pl(p)) }.padding(16.dp, 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.QueueMusic, null, tint = Accent)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(p.name, fontWeight = FontWeight.SemiBold)
                    Text(if (p.isPublic) "Public" else "Private", color = Muted, fontSize = 12.sp)
                }
            }
        }
        if (premium) {
            item { SectionTitle("Downloads") }
            item { Text("${dls.size} songs • play without internet", color = Muted, modifier = Modifier.padding(horizontal = 16.dp), fontSize = 13.sp) }
            itemsIndexed(dls) { i, t -> TrackRow(vm, t) { vm.play(dls, i) } }
        }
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
fun PlaylistScreen(vm: AppViewModel, p: Playlist, onBack: () -> Unit) {
    val me by vm.profile.collectAsState()
    val mine = p.ownerId == me?.id
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var isPublic by remember { mutableStateOf(p.isPublic) }
    LaunchedEffect(p.id) { tracks = vm.playlistTracks(p.id) }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "back") }
            Text(p.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            if (mine) IconButton({ vm.deletePlaylist(p); onBack() }) { Icon(Icons.Default.Delete, "delete") }
        }
        Text("by ${p.ownerName} • ${if (isPublic) "Public" else "Private"}", color = Muted, modifier = Modifier.padding(horizontal = 16.dp))
        if (mine) Row(Modifier.padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (me?.isPremium == true) "Public playlist" else "Public (Premium only)", Modifier.weight(1f))
            Switch(isPublic, { isPublic = it; vm.setPublic(p, it) }, enabled = me?.isPremium == true)
        }
        Button({ if (tracks.isNotEmpty()) vm.play(tracks, 0) }, Modifier.padding(horizontal = 16.dp)) {
            Icon(Icons.Default.PlayArrow, null); Text(" Play all")
        }
        LazyColumn { itemsIndexed(tracks) { i, t -> TrackRow(vm, t) { vm.play(tracks, i) } } }
    }
}

@Composable
fun YouScreen(vm: AppViewModel, open: (Overlay) -> Unit) {
    val me by vm.profile.collectAsState()
    val dls by vm.downloads.items.collectAsState()
    val p = me
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(p?.avatarUrl, 64)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(p?.discordName ?: "", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when { p?.isOwner == true -> "Owner • Discord login"; p?.isPremium == true -> "Premium • Discord login"; else -> "Free • Discord login" },
                        color = Muted, fontSize = 13.sp,
                    )
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = CardBg), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Premium", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Accent)
                    Text(
                        if (p?.isOwner == true) "Owner: lifetime premium"
                        else if (p?.isPremium == true) "Active until ${p.premiumUntil?.take(10)}"
                        else "Free plan", color = Muted, fontSize = 13.sp,
                    )
                    listOf("Download songs, listen offline", "Public playlists", "Unlimited playlists limit set by owner", "No ads (for everyone)")
                        .forEach { Text("✓  $it", fontSize = 14.sp) }
                    Text("Downloads: ${dls.size} songs", color = Muted, fontSize = 13.sp)
                }
            }
        }
        if (p?.isOwner == true) item {
            Button({ open(Overlay.Owner) }, Modifier.fillMaxWidth()) {
                Icon(Icons.Default.AdminPanelSettings, null); Text("  Owner panel")
            }
        }
        item { OutlinedButton({ vm.refreshAll() }, Modifier.fillMaxWidth()) { Text("Refresh") } }
        item { OutlinedButton({ vm.logout() }, Modifier.fillMaxWidth()) { Text("Log out") } }
    }
}
