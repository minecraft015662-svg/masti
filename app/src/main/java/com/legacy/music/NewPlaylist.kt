package com.legacy.music

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/** A dashed picture box with an "Upload photo" button. Picks a picture from the phone and uploads it. */
@Composable
fun PhotoField(title: String, url: String, wide: Boolean, vm: AppViewModel, onUrl: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            vm.uploadImage(uri)?.let(onUrl)
            busy = false
        }
    }
    val dash = MaterialTheme.colorScheme.onSurface.copy(alpha = .35f)
    Column {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(if (wide) 150.dp else 100.dp, 100.dp).clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .drawBehind {
                        drawRoundRect(
                            dash, cornerRadius = CornerRadius(16.dp.toPx()),
                            style = Stroke(width = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                        )
                    },
                Alignment.Center,
            ) {
                when {
                    busy -> CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
                    url.isNotBlank() -> AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    else -> Icon(Icons.Default.AddPhotoAlternate, null, tint = Muted)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                OutlinedButton({ if (!busy) picker.launch("image/*") }, shape = RoundedCornerShape(24.dp)) {
                    Icon(Icons.Default.Edit, null, Modifier.size(18.dp)); Text("  Upload photo")
                }
                if (url.isNotBlank()) TextButton({ onUrl("") }) { Text("Remove") }
            }
        }
    }
}

/** Full screen "New playlist": name, cover photo, background photo. */
@Composable
fun NewPlaylistScreen(vm: AppViewModel, onClose: () -> Unit) {
    val me by vm.profile.collectAsState()
    var name by rememberSaveable { mutableStateOf("") }
    var cover by rememberSaveable { mutableStateOf("") }
    var bg by rememberSaveable { mutableStateOf("") }
    var pub by rememberSaveable { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val premium = me?.isPremium == true

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(bottom = 24.dp)) {
        IconButton(onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        Text("New playlist", fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp).entrance(0))

        Row(
            Modifier.padding(16.dp).fillMaxWidth().entrance(1).clip(RoundedCornerShape(22.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Accent, Accent2))),
                Alignment.Center,
            ) { Icon(Icons.Default.MusicNote, null, tint = Color.White, modifier = Modifier.size(30.dp)) }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text("PLAYLIST NAME", fontSize = 12.sp, color = Muted, fontWeight = FontWeight.SemiBold)
                TextField(
                    value = name, onValueChange = { if (it.length <= 60) name = it },
                    placeholder = { Text("Give your playlist a name") }, singleLine = true,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth().offset(x = (-16).dp),
                )
            }
            Text("${name.length}/60", color = Muted, fontSize = 13.sp)
        }

        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).entrance(2)) { PhotoField("Cover photo", cover, false, vm) { cover = it } }
        Box(Modifier.padding(horizontal = 16.dp, vertical = 6.dp).entrance(3)) { PhotoField("Background", bg, true, vm) { bg = it } }

        Row(Modifier.padding(16.dp, 8.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Public playlist", fontWeight = FontWeight.SemiBold)
                Text(if (premium) "Everyone can find and play it" else "Premium only", color = Muted, fontSize = 12.sp)
            }
            Switch(pub, { pub = it }, enabled = premium)
        }

        Row(Modifier.padding(16.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            GradientButton(if (creating) "Creating..." else "Create playlist", enabled = name.isNotBlank() && !creating) {
                scope.launch {
                    creating = true
                    if (vm.createPlaylist(name.trim(), pub, cover, bg)) onClose()
                    creating = false
                }
            }
            OutlinedButton(onClose, Modifier.height(48.dp), shape = RoundedCornerShape(24.dp)) { Text("Cancel", fontSize = 16.sp) }
        }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Avatar(me?.avatarUrl, 24, me?.isPremium == true)
            Spacer(Modifier.width(10.dp))
            Text("Created by ${me?.discordName ?: ""}", color = Muted, fontSize = 15.sp)
            if (me?.isOwner == true) {
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.Verified, "Owner", tint = BlueTick, modifier = Modifier.size(16.dp))
            }
        }
    }
}
