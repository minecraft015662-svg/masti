package com.legacy.music

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay

val Accent = Color(0xFF4D8DFF)
val Accent2 = Color(0xFF8B5CF6)
val PremiumGreen = Color(0xFF3DDC84)
val Muted = Color(0xFF9A9A9A)
val DiscordBlue = Color(0xFF5865F2)
val BlueTick = Color(0xFF1D9BF0)   // public playlist of the owner
val GoldTick = Color(0xFFFFC107)   // Official playlist (given from the Owner panel)

sealed interface Overlay {
    data class Pl(val p: Playlist) : Overlay
    data object Liked : Overlay
    data object Downloads : Overlay
    data object Owner : Overlay
    data object NewPlaylist : Overlay
    data object Player : Overlay
}

private data class ScreenKey(val tab: Int, val overlay: Overlay?)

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
            surfaceVariant = Color(0xFF1B1C22), onBackground = Color.White, onSurface = Color.White,
        )
        else -> darkColorScheme(
            primary = Accent, background = Color(0xFF121212), surface = Color(0xFF181A20),
            surfaceVariant = Color(0xFF23252D), onBackground = Color.White, onSurface = Color.White,
        )
    }
    val screen = when {
        auth == AuthState.Loading -> 0
        auth == AuthState.LoggedOut -> 1
        cfg.maintenance && profile?.isOwner != true -> 2
        else -> 3
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Crossfade(targetState = screen, animationSpec = tween(400), label = "root") { s ->
                when (s) {
                    0 -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    1 -> LoginScreen(vm)
                    2 -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
                        Text("The app is under maintenance. Please come back in a little while.", textAlign = TextAlign.Center, fontSize = 18.sp)
                    }
                    else -> MainScreen(vm)
                }
            }
        }
    }
}

@Composable
fun LoginScreen(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    val pulse = rememberInfiniteTransition(label = "pulse")
    val glow by pulse.animateFloat(
        initialValue = 1f, targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "glow",
    )
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Image(
                painterResource(R.drawable.ic_nova_foreground), "Nova Music",
                Modifier.size(120.dp).graphicsLayer { scaleX = glow; scaleY = glow }.entrance(0),
            )
            Spacer(Modifier.height(12.dp))
            Text("Nova Music", fontSize = 30.sp, fontWeight = FontWeight.Bold, modifier = Modifier.entrance(1))
            Text("No ads. Ever.", color = Muted, modifier = Modifier.entrance(2))
            Spacer(Modifier.height(40.dp))
            Button(
                onClick = { vm.loginDiscord() },
                colors = ButtonDefaults.buttonColors(containerColor = DiscordBlue, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth().height(52.dp).entrance(3),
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

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun MainScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    // Keeps the progress bar of the mini player and the full player up to date
    val hasSong by vm.nowPlaying.collectAsState()
    LaunchedEffect(hasSong != null) { while (hasSong != null) { vm.tick(); delay(500) } }
    BackHandler(overlay != null) { overlay = null }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        bottomBar = {
            AnimatedVisibility(
                visible = overlay != Overlay.Player,
                enter = expandVertically(tween(300)) + fadeIn(tween(300)),
                exit = shrinkVertically(tween(250)) + fadeOut(tween(200)),
            ) {
                Column {
                    MiniPlayer(vm) { overlay = Overlay.Player }
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        listOf(
                            Icons.Default.Home to "Home", Icons.Default.Search to "Search",
                            Icons.Default.LibraryMusic to "Library", Icons.Default.Person to "You",
                        ).forEachIndexed { i, (ic, label) ->
                            NavigationBarItem(
                                selected = tab == i && overlay == null,
                                onClick = { tab = i; overlay = null },
                                icon = {
                                    val sel = tab == i && overlay == null
                                    val sc by animateFloatAsState(
                                        if (sel) 1.25f else 1f,
                                        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                        label = "navIcon",
                                    )
                                    Icon(ic, label, Modifier.graphicsLayer { scaleX = sc; scaleY = sc })
                                },
                                label = { Text(label) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = Accent.copy(alpha = .22f), selectedIconColor = Accent, selectedTextColor = Accent,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
        OfflineBanner(vm)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AnimatedContent(
                targetState = ScreenKey(tab, overlay),
                transitionSpec = {
                    val toPlayer = targetState.overlay == Overlay.Player
                    val fromPlayer = initialState.overlay == Overlay.Player
                    when {
                        toPlayer ->
                            (slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(250))) togetherWith
                                fadeOut(tween(200))
                        fromPlayer ->
                            fadeIn(tween(250)) togetherWith
                                (slideOutVertically(tween(320, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(250)))
                        targetState.overlay != null && initialState.overlay == null ->
                            (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { it / 4 } + fadeIn(tween(320))) togetherWith
                                fadeOut(tween(150))
                        targetState.overlay == null && initialState.overlay != null ->
                            fadeIn(tween(300)) togetherWith
                                (slideOutHorizontally(tween(260)) { it / 4 } + fadeOut(tween(220)))
                        else -> {
                            val dir = if (targetState.tab > initialState.tab) 1 else -1
                            (slideInHorizontally(tween(320, easing = FastOutSlowInEasing)) { dir * it / 6 } + fadeIn(tween(320))) togetherWith
                                (slideOutHorizontally(tween(260)) { -dir * it / 6 } + fadeOut(tween(200)))
                        }
                    }
                },
                label = "screens",
            ) { key ->
                when (val o = key.overlay) {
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
                    Overlay.NewPlaylist -> NewPlaylistScreen(vm) { overlay = null }
                    Overlay.Player -> PlayerScreen(vm, { overlay = null }) { overlay = Overlay.Pl(it) }
                    null -> when (key.tab) {
                        0 -> HomeScreen(vm) { overlay = it }
                        1 -> SearchScreen(vm) { overlay = it }
                        2 -> LibraryScreen(vm) { overlay = it }
                        else -> YouScreen(vm) { overlay = it }
                    }
                }
            }
        }
        }
    }
}

@Composable
fun MiniPlayer(vm: AppViewModel, onOpen: () -> Unit) {
    val now by vm.nowPlaying.collectAsState()
    val liked by vm.liked.collectAsState()
    val pos by vm.position.collectAsState()
    val dur by vm.duration.collectAsState()
    AnimatedVisibility(
        visible = now != null,
        enter = slideInVertically(tween(350, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(300)),
        exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(200)),
    ) {
        val n = now ?: return@AnimatedVisibility
        val isLiked = liked.any { it.id == n.id }
        val progress = if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onOpen),
        ) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(n.image, 44)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    AnimatedContent(
                        targetState = n.title,
                        transitionSpec = {
                            (slideInVertically(tween(250)) { it / 2 } + fadeIn(tween(250))) togetherWith
                                (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(150)))
                        },
                        label = "miniTitle",
                    ) { title -> Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) }
                    Text(n.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
                }
                LikeButton(isLiked) { vm.likeCurrent() }
                IconButton({ vm.prev() }) { Icon(Icons.Default.SkipPrevious, "Previous") }
                IconButton({ vm.togglePlay() }) {
                    AnimatedContent(
                        targetState = n.isPlaying,
                        transitionSpec = { (scaleIn(tween(180)) + fadeIn(tween(180))) togetherWith (scaleOut(tween(120)) + fadeOut(tween(120))) },
                        label = "miniPlayPause",
                    ) { playing -> Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play") }
                }
                IconButton({ vm.next() }) { Icon(Icons.Default.SkipNext, "Next") }
            }
            SeekBar(progress, enabled = dur > 0, modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 4.dp)) { vm.seekTo((it * dur).toLong()) }
        }
    }
}

@Composable
private fun rememberImageRequest(url: String?, sizeDp: Int = 0): ImageRequest {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { sizeDp.dp.roundToPx() }
    return remember(url, px) {
        ImageRequest.Builder(ctx).data(url?.takeIf { it.isNotBlank() }).crossfade(250)
            .apply { if (px > 0) size(px) }.build()
    }
}

@Composable
fun Cover(url: String?, size: Int) {
    AsyncImage(
        model = rememberImageRequest(url, size), contentDescription = null, contentScale = ContentScale.Crop,
        modifier = Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
    )
}

/** Profile photo. Premium users get a green ring around it. */
@Composable
fun Avatar(url: String?, size: Int, premium: Boolean) {
    val ring = if (premium) 3 else 0
    Box(
        Modifier.size(size.dp).clip(CircleShape)
            .then(if (premium) Modifier.background(PremiumGreen) else Modifier)
            .padding(ring.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = rememberImageRequest(url, size), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Display name followed by the blue tick when the person is the owner. */
@Composable
fun NameWithBadge(name: String, owner: Boolean, fontSize: Int = 16, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontSize = fontSize.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
        if (owner) {
            Spacer(Modifier.width(5.dp))
            Icon(Icons.Default.Verified, "Owner", tint = BlueTick, modifier = Modifier.size((fontSize + 2).dp))
        }
    }
}

/** Playlist cover (GIFs work too). Shows an icon when there is no cover. */
@Composable
fun PlaylistCover(p: Playlist, size: Int) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        if (p.coverUrl.isNotBlank()) {
            AsyncImage(
                model = rememberImageRequest(p.coverUrl, size), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Default.QueueMusic, null, tint = Accent, modifier = Modifier.size((size / 2.5f).dp))
        }
    }
}

/**
 * Yellow = Official playlist (given from the Owner panel).
 * Blue = public playlist of the owner.
 * Other playlists have no tick.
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
    Column(Modifier.width(width.dp).bounceClick(onClick)) {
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
fun TrackRow(
    vm: AppViewModel,
    t: Track,
    modifier: Modifier = Modifier,
    onRemove: (() -> Unit)? = null,
    onPlay: () -> Unit,
) {
    val dl by vm.downloads.items.collectAsState()
    val busy by vm.downloading.collectAsState()
    val likedList by vm.liked.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val ctx = LocalContext.current
    val isDl = dl.any { it.id == t.id }
    val isLiked = likedList.any { it.id == t.id }
    val isCurrent = now?.id == t.id
    var menu by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().bounceClick(onPlay).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(t.localImage ?: t.image, 52)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(
                t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold,
                color = if (isCurrent) Accent else Color.Unspecified,
            )
            Text(t.artist + if (isDl) "  •  downloaded" else "", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimatedVisibility(isCurrent, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
            EqBars(now?.isPlaying == true, Modifier.padding(end = 8.dp))
        }
        if (t.id in busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        else LikeButton(isLiked, size = 20) { vm.toggleLike(t) }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (isLiked) "Unlike" else "Like") }, onClick = { menu = false; vm.toggleLike(t) })
                DropdownMenuItem(text = { Text("Play next") }, onClick = { menu = false; vm.playNext(t) })
                DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; vm.addToQueue(t) })
                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { menu = false; pick = true })
                DropdownMenuItem(text = { Text("Share") }, onClick = {
                    menu = false
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "${t.title} - ${t.artist} (Nova Music)")
                    }
                    ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                })
                DropdownMenuItem(
                    text = { Text(if (isDl) "Remove download" else if (vm.isPremium) "Download" else "Download (Premium)") },
                    onClick = { menu = false; if (isDl) vm.removeDownload(t) else vm.download(t) },
                )
                if (onRemove != null) {
                    DropdownMenuItem(text = { Text("Remove from this playlist") }, onClick = { menu = false; onRemove() })
                }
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
                if (pls.isEmpty()) Text("Create a playlist in the Library tab first.")
                else Column { pls.forEach { p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable { vm.addToPlaylist(p, t); pick = false }.padding(vertical = 12.dp))
                } }
            },
        )
    }
}

@Composable
fun SectionHeader(text: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 16.dp, 16.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(action, color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onAction).padding(4.dp))
    }
}

/** Slides in at the top while the phone has no internet. */
@Composable
fun OfflineBanner(vm: AppViewModel) {
    val online by vm.online.collectAsState()
    AnimatedVisibility(!online, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF3A2A12)).padding(16.dp, 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.CloudOff, null, tint = Color(0xFFFFB74D), modifier = Modifier.size(22.dp))
            Column(Modifier.padding(start = 12.dp)) {
                Text("You are offline", fontWeight = FontWeight.Bold, color = Color.White)
                Text("Your downloaded songs still play. Everything else needs internet.", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun SectionTitle(text: String) =
    Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 4.dp))
