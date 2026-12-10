package com.legacy.music

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.CachePolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    val videos by vm.ytOpen.collectAsState()
    val adding by vm.addTarget.collectAsState()
    val ownLists by vm.myPlaylists.collectAsState()
    adding?.let { song ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { vm.addTarget.value = null },
            confirmButton = { androidx.compose.material3.TextButton({ vm.addTarget.value = null }) { androidx.compose.material3.Text("Close") } },
            title = { androidx.compose.material3.Text("Add to playlist") },
            text = {
                androidx.compose.foundation.layout.Column {
                    if (ownLists.isEmpty()) androidx.compose.material3.Text("Create a playlist first.")
                    ownLists.forEach { pl ->
                        androidx.compose.material3.TextButton({ vm.addToPlaylist(pl, song); vm.addTarget.value = null }) { androidx.compose.material3.Text(pl.name) }
                    }
                }
            },
        )
    }
    if (videos.isNotEmpty()) YouTubePlayerDialog(videos, 0) { vm.ytOpen.value = emptyList() }
    val dark = when (mode) { 1, 3 -> true; 2 -> false; else -> isSystemInDarkTheme() }
    val scheme = when {
        !dark -> lightColorScheme(
            primary = Accent, background = Color(0xFFF6F6FA), surface = Color.White,
            surfaceVariant = Color(0xFFE6E6EE), onBackground = Color(0xFF111111), onSurface = Color(0xFF111111),
        )
        mode == 3 -> darkColorScheme(
            primary = Accent, background = Color.Black, surface = Color(0xFF0E0F12),
            surfaceVariant = Color(0xFF1A1B20), onBackground = Color.White, onSurface = Color.White,
        )
        else -> darkColorScheme(
            primary = Accent, background = Color(0xFF0B0B0E), surface = Color(0xFF141519),
            surfaceVariant = Color(0xFF1E2025), onBackground = Color.White, onSurface = Color.White,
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

private fun frac(x: Float): Float = x - kotlin.math.floor(x)

/** Moving colour orbs, rising sparkles and a dancing equalizer behind the login screen. */
@Composable
private fun LoginBackground() {
    val t = rememberInfiniteTransition(label = "loginBg")
    val a by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(9000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "orbA",
    )
    val b by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(13000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "orbB",
    )
    val phase by t.animateFloat(
        initialValue = 0f, targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "eq",
    )
    val drift by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(16000, easing = LinearEasing)), label = "drift",
    )
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        drawRect(Brush.verticalGradient(listOf(Color(0xFF06060D), Color(0xFF0D0A24), Color(0xFF040408))))

        val c1 = Offset(w * (0.2f + 0.5f * a), h * (0.18f + 0.10f * b))
        drawCircle(Brush.radialGradient(listOf(Accent.copy(alpha = .5f), Color.Transparent), center = c1, radius = w * 0.75f), radius = w * 0.75f, center = c1)
        val c2 = Offset(w * (0.9f - 0.5f * b), h * (0.55f + 0.10f * a))
        drawCircle(Brush.radialGradient(listOf(Accent2.copy(alpha = .5f), Color.Transparent), center = c2, radius = w * 0.85f), radius = w * 0.85f, center = c2)
        val c3 = Offset(w * (0.3f + 0.3f * b), h * (0.95f - 0.15f * a))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFEC4899).copy(alpha = .35f), Color.Transparent), center = c3, radius = w * 0.7f), radius = w * 0.7f, center = c3)

        // sparkles drifting upwards
        for (k in 0 until 16) {
            val life = frac(drift + k * 0.0625f)
            val x = w * frac(k * 0.382f + 0.1f) + 12f * kotlin.math.sin(phase + k)
            val y = h * (1f - life)
            drawCircle(
                Color.White.copy(alpha = kotlin.math.sin(life * 3.1415927f).coerceIn(0f, 1f) * 0.6f),
                radius = (1.5f + (k % 3)) * density, center = Offset(x, y),
            )
        }

        // equalizer bars along the bottom
        val n = 28
        val gap = 6.dp.toPx()
        val bw = (w - gap * (n + 1)) / n
        for (i in 0 until n) {
            val amp = 0.25f + 0.75f * kotlin.math.abs(kotlin.math.sin(phase + i * 0.55f))
            val bh = 96.dp.toPx() * amp
            drawRoundRect(
                Brush.verticalGradient(listOf(Accent2.copy(alpha = 0f), Accent.copy(alpha = .4f)), startY = h - bh, endY = h),
                topLeft = Offset(gap + i * (bw + gap), h - bh), size = Size(bw, bh), cornerRadius = CornerRadius(bw / 2f, bw / 2f),
            )
        }
    }
}

/** Spinning record with little icons that circle around it. */
@Composable
private fun VinylHero() {
    val t = rememberInfiniteTransition(label = "vinyl")
    val orbit by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing)), label = "orbit",
    )
    val ring by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2800, easing = LinearEasing)), label = "ring",
    )
    Box(Modifier.size(270.dp), Alignment.Center) {
        // soft rings that grow outwards
        Canvas(Modifier.fillMaxSize()) {
            for (k in 0..1) {
                val p = frac(ring + k * 0.5f)
                drawCircle(Accent.copy(alpha = (1f - p) * .4f), radius = 84.dp.toPx() + p * 50.dp.toPx(), style = Stroke(width = 2.dp.toPx()))
            }
        }
        // icons circling around the record
        listOf(Icons.Default.MusicNote to 0f, Icons.Default.Favorite to 120f, Icons.Default.GraphicEq to 240f).forEach { (icon, offset) ->
            Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = orbit + offset }) {
                Box(
                    Modifier.align(Alignment.TopCenter).graphicsLayer { rotationZ = -(orbit + offset) }
                        .size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = .10f))
                        .border(1.dp, Color.White.copy(alpha = .18f), CircleShape),
                    Alignment.Center,
                ) { Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            }
        }
        // the record itself
        Canvas(Modifier.size(172.dp).spin(5000)) {
            val r = size.minDimension / 2f
            drawCircle(Color(0xFF0B0B12), radius = r)
            for (k in 1..6) drawCircle(Color.White.copy(alpha = .07f), radius = r * (0.36f + 0.10f * k), style = Stroke(width = 1.dp.toPx()))
            drawCircle(Brush.sweepGradient(listOf(Accent, Accent2, Color(0xFFEC4899), Accent)), radius = r * 0.33f)
            drawCircle(Color(0xFF0B0B12), radius = r * 0.06f)
        }
    }
}

@Composable
fun LoginScreen(vm: AppViewModel) {
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.message.collect { snack.showSnackbar(it) } }
    val t = rememberInfiniteTransition(label = "loginButton")
    val sweep by t.animateFloat(
        initialValue = -300f, targetValue = 1100f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "sweep",
    )
    val taglines = listOf("No ads. Ever.", "Full-length songs", "Download and listen offline", "Synced lyrics")
    var tag by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(2400); tag = (tag + 1) % taglines.size } }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        LoginBackground()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(0.6f))
            Box(Modifier.entrance(0).padding(bottom = 16.dp)) { NovaMark(size = 132, radius = 32) }
            Text(
                "Nova Music",
                style = TextStyle(
                    brush = Brush.horizontalGradient(listOf(Color.White, Color(0xFFB8C7FF), Accent2)),
                    fontSize = 36.sp, fontWeight = FontWeight.Bold,
                ),
                modifier = Modifier.entrance(1),
            )
            Box(Modifier.height(26.dp).padding(top = 4.dp).entrance(2), Alignment.Center) {
                AnimatedContent(
                    targetState = tag,
                    transitionSpec = {
                        (slideInVertically(tween(350)) { it / 2 } + fadeIn(tween(350))) togetherWith
                            (slideOutVertically(tween(250)) { -it / 2 } + fadeOut(tween(200)))
                    },
                    label = "tagline",
                ) { i -> Text(taglines[i], color = Color.White.copy(alpha = .7f), fontSize = 15.sp) }
            }
            Spacer(Modifier.weight(1f))
            // glass card with the login button
            val cardShape = RoundedCornerShape(28.dp)
            Column(
                Modifier.fillMaxWidth().entrance(3).clip(cardShape).background(Color.White.copy(alpha = .07f))
                    .border(1.dp, Color.White.copy(alpha = .14f), cardShape).padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Welcome", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Log in to sync your playlists and likes", color = Color.White.copy(alpha = .65f), fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp, bottom = 14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(Icons.Default.MusicNote to "Full songs", Icons.Default.Download to "Offline", Icons.Default.Block to "No ads").forEach { (ic, label) ->
                        Row(
                            Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White.copy(alpha = .08f))
                                .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(ic, null, tint = Color.White.copy(alpha = .85f), modifier = Modifier.size(14.dp))
                            Text(label, color = Color.White.copy(alpha = .85f), fontSize = 12.sp, modifier = Modifier.padding(start = 5.dp))
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(27.dp)).background(DiscordBlue)
                        .bounceClick { vm.loginDiscord() },
                    Alignment.Center,
                ) {
                    Box(
                        Modifier.matchParentSize().background(
                            Brush.linearGradient(
                                listOf(Color.Transparent, Color.White.copy(alpha = .28f), Color.Transparent),
                                start = Offset(sweep, 0f), end = Offset(sweep + 220f, 120f),
                            ),
                        ),
                    )
                    Text("Continue with Discord", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(48.dp))
        }
        Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding()) { MadeBy() }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 48.dp))
    }
}

/** Soft colour glow at the top of every tab that slowly changes between the two accent colours. */
@Composable
fun AmbientGlow(seed: String? = null) {
    val base by animateColorAsState(moodColor(seed), tween(1200), label = "mood")
    val t = rememberInfiniteTransition(label = "ambient")
    val f by t.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "ambientF",
    )
    val c = androidx.compose.ui.graphics.lerp(base, Accent2, f * 0.5f)
    Box(Modifier.fillMaxWidth().height(260.dp).background(Brush.verticalGradient(listOf(c.copy(alpha = .26f), Color.Transparent))))
}

/** Compact bottom bar: animated colour, bouncy icon and a small indicator line on the selected tab. */
@Composable
private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
    val items = listOf(
        Triple(Icons.Filled.Home, Icons.Outlined.Home, "Home"),
        Triple(Icons.Filled.Search, Icons.Outlined.Search, "Search"),
        Triple(Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic, "Library"),
        Triple(Icons.Filled.QueueMusic, Icons.Filled.QueueMusic, "Playlists"),
        Triple(Icons.Filled.Person, Icons.Outlined.Person, "Profile"),
    )
    val idle = MaterialTheme.colorScheme.onBackground.copy(alpha = .7f)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().height(54.dp)) {
        items.forEachIndexed { i, (on, off, label) ->
            val sel = selected == i
            val color by animateColorAsState(if (sel) Accent else idle, tween(250), label = "navColor")
            val sc by animateFloatAsState(
                if (sel) 1.15f else 1f,
                spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium), label = "navScale",
            )
            val line by animateFloatAsState(if (sel) 1f else 0f, tween(250), label = "navLine")
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Box(Modifier.width(18.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).graphicsLayer { alpha = line }.background(Accent))
                Spacer(Modifier.height(3.dp))
                Icon(if (sel) on else off, label, tint = color, modifier = Modifier.size(23.dp).graphicsLayer { scaleX = sc; scaleY = sc })
                Text(label, color = color, fontSize = 11.sp)
            }
        }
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
    LaunchedEffect(Unit) { vm.newPlaylistRequest.collect { overlay = Overlay.NewPlaylist } }
    val pendingArtist by vm.pendingQuery.collectAsState()
    LaunchedEffect(pendingArtist) { if (pendingArtist != null) { tab = 1; overlay = null } }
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
                    BottomBar(selected = if (overlay == null) tab else -1) { tab = it; overlay = null }
                }
            }
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
        OfflineBanner(vm)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AmbientGlow(hasSong?.id)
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
                        0 -> HomeScreen(vm, open = { overlay = it }, goTab = { tab = it; overlay = null })
                        1 -> SearchScreen(vm, open = { overlay = it }, goTab = { tab = it; overlay = null })
                        2 -> LibraryScreen(vm) { overlay = it }
                        3 -> PlaylistsHubScreen(vm) { overlay = it }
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
        // Swipe the mini player left for the next song or right for the previous one
        val shift = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)
                .graphicsLayer { translationX = shift.value }
                .clip(RoundedCornerShape(16.dp)).background(Color(0xFF8A8A8E).copy(alpha = .94f))
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, dx ->
                            change.consume()
                            scope.launch { shift.snapTo((shift.value + dx * 0.6f).coerceIn(-240f, 240f)) }
                        },
                        onDragEnd = {
                            val x = shift.value
                            scope.launch {
                                if (x < -100f) vm.nextSong() else if (x > 100f) vm.prevSong()
                                shift.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium))
                            }
                        },
                        onDragCancel = { scope.launch { shift.animateTo(0f, spring()) } },
                    )
                }
                .clickable(onClick = onOpen),
        ) {
          CompositionLocalProvider(LocalContentColor provides Color.White) {
            Row(Modifier.padding(start = 6.dp, end = 0.dp, top = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                val coverScale by animateFloatAsState(
                    if (n.isPlaying) 1f else 0.9f, spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessLow), label = "miniCover",
                )
                Box(Modifier.graphicsLayer { scaleX = coverScale; scaleY = coverScale }) { Cover(n.image, 38, radius = 6) }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    AnimatedContent(
                        targetState = n.title,
                        transitionSpec = {
                            (slideInVertically(tween(250)) { it / 2 } + fadeIn(tween(250))) togetherWith
                                (slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(150)))
                        },
                        label = "miniTitle",
                    ) { title -> Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold) }
                    Text(n.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Color.White.copy(alpha = .8f), fontSize = 12.sp)
                }
                LikeButton(isLiked, idleTint = Color.White) { vm.likeCurrent() }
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
            SeekBar(
                progress, enabled = dur > 0, modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 0.dp),
                activeBrush = SolidColor(Color.White), inactiveColor = Color.White.copy(alpha = .25f), thumb = 8.dp,
            ) { vm.seekTo((it * dur).toLong()) }
          }
        }
    }
}

private fun artworkThumbnailUrl(url: String?, targetPx: Int): String? {
    if (url.isNullOrBlank()) return null
    if (targetPx <= 0 || !(url.contains("mzstatic.com") || url.contains("itunes.apple.com"))) return url
    val edge = when { targetPx <= 180 -> 150; targetPx <= 360 -> 300; else -> 600 }
    return url.replace(Regex("\\d+x\\d+bb"), "${edge}x${edge}bb")
}

@Composable
private fun rememberImageRequest(url: String?, sizeDp: Int = 0): ImageRequest {
    val ctx = LocalContext.current
    val px = with(LocalDensity.current) { sizeDp.dp.roundToPx() }
    val sizedUrl = artworkThumbnailUrl(url, px)
    return remember(sizedUrl, px) {
        ImageRequest.Builder(ctx).data(sizedUrl).crossfade(160)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .networkCachePolicy(CachePolicy.ENABLED)
            .apply { if (px > 0) size(px) }.build()
    }
}

@Composable
fun Cover(url: String?, size: Int, radius: Int = 8) {
    if (url.isNullOrBlank()) {
        Box(
            Modifier.size(size.dp).clip(RoundedCornerShape(radius.dp))
                .background(Brush.linearGradient(listOf(Accent.copy(alpha = .55f), Accent2.copy(alpha = .55f)))),
            Alignment.Center,
        ) { Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = .85f), modifier = Modifier.size((size / 2).dp)) }
        return
    }
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(radius.dp))
            .background(Brush.linearGradient(listOf(moodColor(url).copy(alpha = .45f), Accent2.copy(alpha = .35f)))),
        Alignment.Center,
    ) {
        Icon(Icons.Default.MusicNote, null, tint = Color.White.copy(alpha = .5f), modifier = Modifier.size((size / 2).dp))
        AsyncImage(
            model = rememberImageRequest(url, size), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Profile photo. Premium users get a green ring around it. */
@Composable
fun Avatar(url: String?, size: Int, premium: Boolean) {
    val ring = if (premium) 3 else 0
    Box(Modifier.size(size.dp)) {
        if (premium) {
            Box(
                Modifier.matchParentSize().spin(4000).clip(CircleShape)
                    .background(Brush.sweepGradient(listOf(PremiumGreen, Accent, Accent2, PremiumGreen))),
            )
        }
        AsyncImage(
            model = rememberImageRequest(url, size), contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().padding(ring.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant),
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
        Modifier.size(size.dp).clip(RoundedCornerShape(if (size >= 100) 8.dp else 6.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
        Alignment.Center,
    ) {
        Icon(Icons.Default.QueueMusic, null, tint = Accent, modifier = Modifier.size((size / 2.5f).dp))
        if (p.coverUrl.isNotBlank()) {
            AsyncImage(
                model = rememberImageRequest(p.coverUrl, size), contentDescription = null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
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
fun PlaylistCard(p: Playlist, width: Int = 104, onClick: () -> Unit) {
    Column(Modifier.width(width.dp).bounceClick(onClick)) {
        Box {
            PlaylistCover(p, width)
            // small round play button, bottom-left of the cover
            Box(
                Modifier.align(Alignment.BottomStart).padding(8.dp).size(28.dp).clip(CircleShape).background(Color.Black.copy(alpha = .55f)),
                Alignment.Center,
            ) { Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
            // tick, top-right of the cover
            Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { Tick(p, 22) }
            // playlists that come from the Discord bot are labelled
            if (p.isDiscord) SourcePill("Discord", Modifier.align(Alignment.TopStart).padding(5.dp))
        }
        Text(
            p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            when {
                p.official -> "Official playlist"
                p.isDiscord -> "by ${p.ownerName}"
                else -> "by ${p.ownerName}"
            },
            color = if (p.official) GoldTick else Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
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
    val following by vm.following.collectAsState()
    val isDl = dl.any { it.id == t.id }
    val isLiked = likedList.any { it.id == t.id }
    val isCurrent = now?.id == t.id
    var menu by remember { mutableStateOf(false) }
    var pick by remember { mutableStateOf(false) }
    val rowBg by animateColorAsState(if (isCurrent) Accent.copy(alpha = .12f) else Color.Transparent, tween(350), label = "rowBg")
    Row(
        modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp)).background(rowBg)
            .bounceClick(onPlay).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Cover(t.localImage ?: t.image, 44, radius = 6)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(isCurrent, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
                    EqBars(now?.isPlaying == true, Modifier.padding(end = 6.dp))
                }
                Text(
                    t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 15.sp,
                    color = if (isCurrent) Accent else Color.Unspecified, modifier = Modifier.weight(1f, fill = false),
                )
                if (isDl) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Check, "Downloaded", tint = PremiumGreen, modifier = Modifier.size(15.dp))
                }
            }
            Text(t.displayArtist(),
                color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (t.id in busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        if (t.duration > 0) Text("%d:%02d".format(t.duration / 60, t.duration % 60), color = Muted, fontSize = 12.sp)
        Box {
            IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "More options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (isLiked) "Unlike" else "Like") }, onClick = { menu = false; vm.toggleLike(t) })
                DropdownMenuItem(text = { Text("Play next") }, onClick = { menu = false; vm.playNext(t) })
                DropdownMenuItem(text = { Text("Add to queue") }, onClick = { menu = false; vm.addToQueue(t) })
                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { menu = false; pick = true })
                DropdownMenuItem(
                    text = { Text(if (t.providerId == "audius") {
                        if (t.artist in following) "Unfollow creator ${t.artist}" else "Follow creator ${t.artist}"
                    } else if (t.artist in following) "Unfollow ${t.artist}" else "Follow ${t.artist}") },
                    onClick = { menu = false; vm.toggleFollow(t.artist) },
                )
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
        val added = remember { mutableStateListOf<String>() }
        AlertDialog(
            onDismissRequest = { pick = false },
            confirmButton = { TextButton({ pick = false }) { Text("Done") } },
            dismissButton = { TextButton({ pick = false; vm.newPlaylistRequest.tryEmit(Unit) }) { Icon(Icons.Default.Add, null); Text(" New playlist") } },
            title = { Text("Add to playlist") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(t.localImage ?: t.image, 40)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(t.displayArtist(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = Muted, fontSize = 12.sp)
                        }
                    }
                    if (pls.isEmpty()) Text("You have no playlists yet. Tap \"New playlist\" to create one.", color = Muted)
                    pls.forEach { p ->
                        val done = p.id in added
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !done) { vm.addToPlaylist(p, t); added.add(p.id) }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PlaylistCover(p, 44)
                            Text(p.name, Modifier.weight(1f).padding(horizontal = 12.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            if (done) Icon(Icons.Default.CheckCircle, "Added", tint = PremiumGreen)
                            else Icon(Icons.Default.Add, "Add", tint = Muted)
                        }
                    }
                }
            },
        )
    }
}

/**
 * Section title with an optional icon on the left and an optional action on the right.
 * link = true: blue tappable text ("See all", "Clear"). link = false: grey caption ("Most played").
 */
@Composable
fun SectionHeader(text: String, action: String, onAction: () -> Unit, icon: ImageVector? = null, link: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Icon(icon, null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action.isNotBlank()) {
            if (link) Text(action, color = Accent, fontSize = 14.sp, modifier = Modifier.clickable(onClick = onAction).padding(4.dp))
            else Text(action, color = Muted, fontSize = 13.sp)
        }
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
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 6.dp))
