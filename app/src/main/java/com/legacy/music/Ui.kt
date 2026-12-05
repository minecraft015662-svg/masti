package com.legacy.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
val CardBg = Color(0xFF141414)
val Muted = Color(0xFF9A9A9A)
val DiscordBlue = Color(0xFF5865F2)

sealed interface Overlay {
    data class Pl(val p: Playlist) : Overlay
    data object Owner : Overlay
}

@Composable
fun AppRoot(vm: AppViewModel) {
    val auth by vm.authState.collectAsState()
    val profile by vm.profile.collectAsState()
    val cfg by vm.config.collectAsState()
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent, background = Color.Black, surface = Color(0xFF0D0D0D),
        onBackground = Color.White, onSurface = Color.White,
    )) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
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
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

@Composable
fun MainScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    BackHandler(overlay != null) { overlay = null }

    Scaffold(
        containerColor = Color.Black,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            Column {
                MiniPlayer(vm)
                NavigationBar(containerColor = Color(0xFF0D0D0D)) {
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
                Overlay.Owner -> OwnerPanel(vm) { overlay = null }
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
fun MiniPlayer(vm: AppViewModel) {
    val now by vm.nowPlaying.collectAsState()
    val n = now ?: return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp)).background(Color(0xFF2A2A2A)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(n.image, 44)
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(n.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Text(n.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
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
        modifier = Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF222222)),
    )
}

@Composable
fun TrackRow(vm: AppViewModel, t: Track, onPlay: () -> Unit) {
    val dl by vm.downloads.items.collectAsState()
    val busy by vm.downloading.collectAsState()
    val isDl = dl.any { it.id == t.id }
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
