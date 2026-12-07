package com.legacy.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/** Global switch for the "Vibration feedback" setting. */
object Haptics { @Volatile var enabled = true }

/** Clickable that shrinks slightly while pressed and springs back (bouncy press feedback). */
fun Modifier.bounceClick(onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    val haptic = LocalHapticFeedback.current
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = LocalIndication.current) {
            if (Haptics.enabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
        }
}

/** List item entrance: fades in and slides up, staggered by the item's index. Plays once per item. */
fun Modifier.entrance(index: Int = 0): Modifier = composed {
    val played = rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (played.value) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!played.value) {
            delay(index.coerceIn(0, 8) * 40L)
            progress.animateTo(1f, tween(320, easing = FastOutSlowInEasing))
            played.value = true
        }
    }
    this.graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 28f
    }
}

/** Thin seek bar with a round thumb. Tap or drag to jump forward / back in the song. */
@Composable
fun SeekBar(
    progress: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    activeBrush: Brush = Brush.horizontalGradient(listOf(Accent, Accent2)),
    inactiveColor: Color = Color.White.copy(alpha = .22f),
    thumb: Dp = 14.dp,
    onSeek: (Float) -> Unit,
) {
    var width by remember { mutableIntStateOf(1) }
    var drag by remember { mutableStateOf<Float?>(null) }
    val shown = (drag ?: progress).coerceIn(0f, 1f)
    val density = LocalDensity.current
    Box(
        modifier.height(24.dp).fillMaxWidth()
            .onSizeChanged { width = it.width.coerceAtLeast(1) }
            .pointerInput(enabled) {
                if (enabled) detectTapGestures { off -> onSeek((off.x / width).coerceIn(0f, 1f)) }
            }
            .pointerInput(enabled) {
                if (enabled) detectHorizontalDragGestures(
                    onDragStart = { off -> drag = (off.x / width).coerceIn(0f, 1f) },
                    onDragEnd = { drag?.let(onSeek); drag = null },
                    onDragCancel = { drag = null },
                ) { change, amount ->
                    change.consume()
                    drag = ((drag ?: progress) + amount / width).coerceIn(0f, 1f)
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(inactiveColor))
        Box(Modifier.fillMaxWidth(shown).height(3.dp).clip(RoundedCornerShape(2.dp)).background(activeBrush))
        if (enabled) {
            val half = with(density) { (thumb / 2).roundToPx() }
            Box(
                Modifier.offset { IntOffset((shown * width).roundToInt() - half, 0) }
                    .size(thumb).clip(CircleShape).background(Color.White),
            )
        }
    }
}

/** Gradient (blue to violet) primary button. */
@Composable
fun GradientButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (enabled) Brush.horizontalGradient(listOf(Accent, Accent2)) else Brush.horizontalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF3A3A3A))))
            .then(if (enabled) Modifier.bounceClick(onClick) else Modifier)
            .padding(horizontal = 24.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
}

/** Compact gradient pill with an icon (Play / Play all). */
@Composable
fun GradientPill(text: String, icon: ImageVector, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        modifier.height(42.dp).clip(RoundedCornerShape(21.dp))
            .background(if (enabled) Brush.horizontalGradient(listOf(Accent, Accent2)) else Brush.horizontalGradient(listOf(Color(0xFF3A3A3A), Color(0xFF3A3A3A))))
            .then(if (enabled) Modifier.bounceClick(onClick) else Modifier)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

/** Dark outlined pill with an icon (Shuffle / Edit / Share / Download). */
@Composable
fun PillButton(text: String, icon: ImageVector, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(21.dp)
    Row(
        modifier.height(42.dp).clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = .12f), shape)
            .then(if (enabled) Modifier.bounceClick(onClick) else Modifier)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val c = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .4f)
        Icon(icon, null, tint = c, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, color = c, fontWeight = FontWeight.Medium, fontSize = 14.sp)
    }
}

/** Small rounded chip used for the search categories. */
@Composable
fun PillChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.clip(shape)
            .background(if (selected) Accent.copy(alpha = .22f) else Color.Transparent)
            .border(1.dp, if (selected) Accent else MaterialTheme.colorScheme.onSurface.copy(alpha = .15f), shape)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 13.sp, maxLines = 1, color = if (selected) Accent else MaterialTheme.colorScheme.onSurface) }
}

/** Moving highlight used for loading placeholders. */
@Composable
fun shimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -300f, targetValue = 1200f,
        animationSpec = infiniteRepeatable(tween(1300, easing = LinearEasing)),
        label = "shimmerX",
    )
    val base = MaterialTheme.colorScheme.surfaceVariant
    val light = Color.White.copy(alpha = 0.12f).compositeOver(base)
    return Brush.linearGradient(
        colors = listOf(base, light, base),
        start = Offset(x, 0f), end = Offset(x + 300f, 0f),
    )
}

/** Placeholder row shown while songs are loading. */
@Composable
fun SkeletonRow() {
    val brush = shimmerBrush()
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(brush))
        Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth(0.6f).height(14.dp).clip(RoundedCornerShape(4.dp)).background(brush))
            Box(Modifier.fillMaxWidth(0.35f).height(12.dp).clip(RoundedCornerShape(4.dp)).background(brush))
        }
    }
}

/** Little equalizer bars shown next to the song that is playing. */
@Composable
fun EqBars(playing: Boolean, modifier: Modifier = Modifier, color: Color = Accent) {
    val transition = rememberInfiniteTransition(label = "eq")
    val durations = listOf(450, 620, 520)
    Row(
        modifier.height(16.dp).width(16.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        durations.forEachIndexed { i, d ->
            val h by transition.animateFloat(
                initialValue = 0.25f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(d, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "bar$i",
            )
            Box(
                Modifier.width(3.dp).fillMaxHeight(if (playing) h else 0.3f)
                    .clip(RoundedCornerShape(1.dp)).background(color)
            )
        }
    }
}

/** Heart button that pops when a song gets liked. */
@Composable
fun LikeButton(liked: Boolean, size: Int = 24, idleTint: Color = LocalContentColor.current, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    var first by remember { mutableStateOf(true) }
    LaunchedEffect(liked) {
        if (first) {
            first = false
        } else if (liked) {
            scale.animateTo(1.4f, tween(120))
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
        }
    }
    IconButton(onClick) {
        Icon(
            if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Like",
            tint = if (liked) Accent else idleTint,
            modifier = Modifier.size(size.dp).graphicsLayer { scaleX = scale.value; scaleY = scale.value },
        )
    }
}


// ======================= Extra effects =======================

/** A colour that belongs to a song (same song = same colour). Used for the glow that follows the music. */
fun moodColor(seed: String?): Color {
    if (seed.isNullOrBlank()) return Accent
    val hue = ((seed.hashCode() and 0x7fffffff) % 360).toFloat()
    return Color.hsv(hue, 0.6f, 0.95f)
}

/** Slow zoom in and out (Ken Burns). Put it on an image inside a clipped parent. */
@Composable
fun Modifier.kenBurns(): Modifier {
    val t = rememberInfiniteTransition(label = "kenBurns")
    val s by t.animateFloat(
        initialValue = 1f, targetValue = 1.12f,
        animationSpec = infiniteRepeatable(tween(14000, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "kenBurnsScale",
    )
    return this.graphicsLayer { scaleX = s; scaleY = s }
}

/** Gentle heartbeat. */
@Composable
fun Modifier.pulse(active: Boolean = true, amount: Float = 0.12f): Modifier {
    val t = rememberInfiniteTransition(label = "pulse")
    val s by t.animateFloat(
        initialValue = 1f, targetValue = 1f + amount,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "pulseScale",
    )
    val v = if (active) s else 1f
    return this.graphicsLayer { scaleX = v; scaleY = v }
}

/** Slow endless rotation. */
@Composable
fun Modifier.spin(durationMs: Int = 6000): Modifier {
    val t = rememberInfiniteTransition(label = "spin")
    val a by t.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMs, easing = LinearEasing)), label = "spinAngle",
    )
    return this.graphicsLayer { rotationZ = a }
}

/** Dancing bars. They move while the music plays and sink down when it is paused. */
@Composable
fun Visualizer(playing: Boolean, modifier: Modifier = Modifier, bars: Int = 32) {
    val t = rememberInfiniteTransition(label = "viz")
    val phase by t.animateFloat(
        initialValue = 0f, targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing)), label = "vizPhase",
    )
    val amp by animateFloatAsState(if (playing) 1f else 0f, tween(500), label = "vizAmp")
    Canvas(modifier.fillMaxWidth().height(36.dp)) {
        val gap = 4.dp.toPx()
        val bw = (size.width - gap * (bars - 1)) / bars
        for (i in 0 until bars) {
            val wave = (kotlin.math.sin(phase + i * 0.45f) * 0.5f + 0.5f) * (kotlin.math.sin(phase * 2f + i * 0.9f) * 0.3f + 0.7f)
            val hgt = size.height * (0.1f + 0.9f * wave * amp)
            drawRoundRect(
                Brush.verticalGradient(listOf(Accent2, Accent), startY = size.height - hgt, endY = size.height),
                topLeft = Offset(i * (bw + gap), size.height - hgt), size = Size(bw, hgt),
                cornerRadius = CornerRadius(bw / 2f, bw / 2f),
            )
        }
    }
}

/** Thin moving gradient line shown while something is loading. */
@Composable
fun GradientLoader(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "loader")
    val p by t.animateFloat(
        initialValue = -0.35f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "loaderP",
    )
    BoxWithConstraints(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .08f))) {
        Box(
            Modifier.offset(x = maxWidth * p).width(maxWidth * 0.35f).height(3.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.horizontalGradient(listOf(Accent, Accent2))),
        )
    }
}
