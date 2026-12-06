package com.legacy.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

val Accent = Color(0xFF8B7BFF)
val Muted = Color(0xFF9A9A9A)
val DiscordBlue = Color(0xFF5865F2)
val BlueTick = Color(0xFF1D9BF0)   // owner ki public playlist
val GoldTick = Color(0xFFFFC107)   // Official playlist (owner panel se)

sealed interface Overlay {
    data class Pl(val p: Playlist) : Overlay
    data object Liked : Overlay
    data object Downloads : Overlay
    data object Owner : Overlay
    data object Player : Overlay
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val auth by vm.authState.collectAsState()
    val profile by vm.profile.collectAsState()
    val cfg by vm.config.collectAsState()
    val mode by vm.theme.collectAsState()
    val dark = when (mode) { 1, 3 -> true; 2 -> false; else -> isSystemInDarkTheme() }
    val scheme = when {
        !dark -> lightColorScheme(
            primary = Accent, background = Color(0xFFF6F6FA), surface = Color.White,
            surfaceVariant = Color(0xFFE6E6EE), onBackground = Color(0xFF111111), onSurface = Color(0xFF111111),
        )
        mode == 3 -> darkColorScheme(
            primary = Accent, background = Color.Black, surface = Color(0xFF0D0D0D),
            surfaceVariant = Color(0xFF1E1E1E), onBackground = Color.White, onSurface = Color.White,
        )
        else -> darkColorScheme(
            primary = Accent, background = Color(0xFF121212), surface = Color(0xFF1A1A1A),
            surfaceVariant = Color(0xFF262626), onBackground = Color.White, onSurface = Color.White,
        )
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            when {
                auth == AuthState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                auth == AuthState.LoggedOut -> LoginScreen(vm)
                cfg.maintenance && profile?.isOwner != true -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                    Text("App maintenance me hai. Thodi der baad aao.", textAlign = TextAlign.Center, fontSize = 18.sp)
                }
                else -> MainScreen(vm)
            }
        }
    }
}

@Composable
fun LoginScreen(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Image(painterResource(R.drawable.ic_nova_foreground), "Nova Music", Modifier.size(120.dp))
            Spacer(Modifier.height(12.dp))
            Text("Nova Music", fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Text("No ads. Ever.", color = Muted)
            Spacer(Modifier.height(40.dp))
            Button(
                onClick = { vm.loginDiscord() },
                colors = ButtonDefaults.buttonColors(containerColor = DiscordBlue, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("Continue with Discord", fontSize = 16.sp) }
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { MadeBy() }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 48.dp))
    }
}

@Composable
fun MadeBy() {
    Text(
        "Made by Sarthak34", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(24.dp),
    )
}

@Composable
fun MainScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    BackHandler(overlay != null) { overlay = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            if (overlay != Overlay.Player) Column {
                MiniPlayer(vm) { overlay = Overlay.Player }
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    listOf(
                        Icons.Default.Home to "Home", Icons.Default.Search to "Search",
                        Icons.Default.LibraryMusic to "Library", Icons.Default.Person to "You",
                    ).forEachIndexed { i, (ic, label) ->
                        NavigationBarItem(
                            selected = tab == i && overlay == null,
                            onClick = { tab = i; overlay = null },
                            icon = { Icon(ic, label) }, label = { Text(label) },
                        )
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (val o = overlay) {
                is Overlay.Pl -> PlaylistScreen(vm, o.p) { overlay = null }
                Overlay.Liked -> {
                    val l by vm.liked.collectAsState()
                    TrackListScreen(vm, "Liked songs", l) { overlay = null }
                }
                Overlay.Downloads -> {
                    val d by vm.downloads.items.collectAsState()
                    TrackListScreen(vm, "Downloads", d) { overlay = null }
                }
                Overlay.Owner -> OwnerPanel(vm) { overlay = null }
                Overlay.Player -> PlayerScreen(vm, { overlay = null }) { overlay = Overlay.Pl(it) }
                null -> when (tab) {
                    0 -> HomeScreen(vm) { overlay = it }
                    1 -> SearchScreen(vm)
                    2 -> LibraryScreen(vm) { overlay = it }
                    else -> YouScreen(vm) { overlay = it }
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(vm: AppViewModel, onOpen: () -> Unit) {
    val now by vm.nowPlaying.collectAsState()
    val liked by vm.liked.collectAsState()
    val n = now ?: return
    val isLiked = liked.any { it.id == n.id }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onOpen).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(n.image, 44)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(n.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
        }
        IconButton({ vm.likeCurrent() }) {
            Icon(
                if (isLiked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "like",
                tint = if (isLiked) Accent else LocalContentColor.current,
            )
        }
        IconButton({ vm.prev() }) { Icon(Icons.Default.SkipPrevious, "prev") }
        IconButton({ vm.togglePlay() }) {
            Icon(if (n.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow, "play")
        }
        IconButton({ vm.next() }) { Icon(Icons.Default.SkipNext, "next") }
    }
}

@Composable
fun Cover(url: String?, size: Int) {
    AsyncImage(
        model = url?.takeIf { it.isNotBlank() }, contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/** Playlist ka cover (GIF bhi chalta hai). Cover nahi hai to icon dikhta hai. */
@Composable
fun PlaylistCover(p: Playlist, size: Int) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        if (p.coverUrl.isNotBlank()) {
            AsyncImage(
                model = p.coverUrl, contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Default.QueueMusic, null, tint = Accent, modifier = Modifier.size((size / 2.5f).dp))
        }
    }
}

/**
 * Yellow = Official playlist (owner panel se).
 * Blue = owner ki public playlist.
 * Baaki public/private playlists pe koi tick nahi.
 */
@Composable
fun Tick(p: Playlist, size: Int = 16) {
    if (p.official) {
        Icon(Icons.Default.Verified, "Official playlist", tint = GoldTick, modifier = Modifier.size(size.dp))
    } else if (p.isPublic && p.ownerVerified) {
        Icon(Icons.Default.Verified, "Owner", tint = BlueTick, modifier = Modifier.size(size.dp))
    }
}

@Composable
fun PlaylistCard(p: Playlist, width: Int = 130, onClick: () -> Unit) {
    Column(Modifier.width(width.dp).clickable(onClick = onClick)) {
        PlaylistCover(p, width)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(4.dp))
            Tick(p, 16)
        }
        Text(
            if (p.official) "Official playlist" else "by ${p.ownerName}",
            color = if (p.official) GoldTick else Muted, fontSize = 12.sp, maxLines = 1,
        )
    }
}

@Composable
fun TrackRow(vm: AppViewModel, t: Track, onPlay: () -> Unit) {
    val dl by vm.downloads.items.collectAsState()
    val busy by vm.downloading.collectAsState()
    val likedList by vm.liked.collectAsState()
    val isDl = dl.any { it.id == t.id }
    val isLiked = likedList.any { it.id == t.id }
    var menu by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(t.localImage ?: t.image, 52)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(t.artist + if (isDl) "  •  downloaded" else "", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.id in busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "menu") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (isLiked) "Unlike" else "Like") }, onClick = { menu = false; vm.toggleLike(t) })
                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { menu = false; pick = true })
                DropdownMenuItem(
                    text = { Text(if (isDl) "Remove download" else if (vm.isPremium) "Download" else "Download (Premium)") },
                    onClick = { menu = false; if (isDl) vm.removeDownload(t) else vm.download(t) },
                )
            }
        }
    }
    if (pick) {
        val pls by vm.myPlaylists.collectAsState()
        AlertDialog(
            onDismissRequest = { pick = false },
            confirmButton = { TextButton({ pick = false }) { Text("Close") } },
            title = { Text("Add to playlist") },
            text = {
                if (pls.isEmpty()) Text("Pehle Library me playlist banao.")
                else Column { pls.forEach { p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable { vm.addToPlaylist(p, t); pick = false }.padding(vertical = 12.dp))
                } }
            },
        )
    }
}

@Composable
fun SectionTitle(text: String) =
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp))
