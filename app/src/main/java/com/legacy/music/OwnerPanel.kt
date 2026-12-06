package com.legacy.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun OwnerPanel(vm: AppViewModel, onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { vm.loadUsers() }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text("Owner panel", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }) { Text("Users", Modifier.padding(14.dp)) }
            Tab(tab == 1, { tab = 1 }) { Text("Playlists", Modifier.padding(14.dp)) }
            Tab(tab == 2, { tab = 2 }) { Text("App control", Modifier.padding(14.dp)) }
        }
        when (tab) { 0 -> UsersTab(vm); 1 -> PlaylistsTab(vm); else -> ControlTab(vm) }
    }
}

@Composable
private fun UsersTab(vm: AppViewModel) {
    val users by vm.users.collectAsState()
    val me by vm.profile.collectAsState()
    var q by remember { mutableStateOf("") }
    val shown = users.filter { (it.discordName ?: "").contains(q, ignoreCase = true) }
    Column(Modifier.fillMaxSize()) {
        Text("${users.size} users • ${users.count { it.isPremium }} premium", color = Muted, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp))
        OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Search user") }, modifier = Modifier.fillMaxWidth().padding(16.dp))
        LazyColumn {
            items(shown) { u ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(16.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(u.avatarUrl, 44)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(u.discordName ?: u.id.take(8), fontWeight = FontWeight.SemiBold, maxLines = 1)
                        val tags = buildList {
                            if (u.isOwner) add("OWNER")
                            else if (u.isPremium) add("PREMIUM till ${u.premiumUntil?.take(10)}") else add("FREE")
                            if (u.banned) add("BANNED")
                        }
                        Text(tags.joinToString(" • "), color = Muted, fontSize = 12.sp)
                    }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, "Actions") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Premium +30 days") }, onClick = { menu = false; vm.grantPremium(u, 30) })
                            DropdownMenuItem(text = { Text("Premium +1 year") }, onClick = { menu = false; vm.grantPremium(u, 365) })
                            DropdownMenuItem(text = { Text("Remove premium") }, onClick = { menu = false; vm.grantPremium(u, null) })
                            if (u.id != me?.id) {
                                DropdownMenuItem(text = { Text(if (u.banned) "Unban" else "Ban") }, onClick = { menu = false; vm.setBanned(u, !u.banned) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ControlTab(vm: AppViewModel) {
    val saved by vm.config.collectAsState()
    var maintenance by remember(saved) { mutableStateOf(saved.maintenance) }
    var dlOn by remember(saved) { mutableStateOf(saved.downloadsEnabled) }
    var note by remember(saved) { mutableStateOf(saved.announcement) }
    var limit by remember(saved) { mutableStateOf(saved.freePlaylistLimit.toString()) }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Maintenance mode"); Text("The app is closed for everyone except the owner", color = Muted, fontSize = 12.sp) }
            Switch(maintenance, { maintenance = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Downloads enabled"); Text("When off, nobody can download songs", color = Muted, fontSize = 12.sp) }
            Switch(dlOn, { dlOn = it })
        }
        OutlinedTextField(limit, { limit = it.filter(Char::isDigit) }, label = { Text("Free playlist limit") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        OutlinedTextField(note, { note = it }, label = { Text("Announcement (shown on Home)") }, modifier = Modifier.fillMaxWidth())
        Button({
            vm.saveConfig(AppConfig(1, maintenance, note.trim(), dlOn, limit.toIntOrNull() ?: 1))
        }, Modifier.fillMaxWidth()) { Text("Save") }
    }
}

@Composable
private fun PlaylistsTab(vm: AppViewModel) {
    val pubs by vm.publicPlaylists.collectAsState()
    LaunchedEffect(Unit) { vm.refreshPublic() }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text("Public playlists. Yellow tick = Official playlist (can only be given from here).",
                color = Muted, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        }
        if (pubs.isEmpty()) item { Text("There are no public playlists yet.", color = Muted, modifier = Modifier.padding(16.dp)) }
        items(pubs) { p ->
            Row(Modifier.fillMaxWidth().padding(16.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PlaylistCover(p, 48)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(4.dp)); Tick(p, 16)
                    }
                    Text("by ${p.ownerName}", color = Muted, fontSize = 12.sp, maxLines = 1)
                }
                if (p.official) OutlinedButton({ vm.setOfficial(p, false) }) { Text("Remove") }
                else Button({ vm.setOfficial(p, true) }) { Text("Official") }
            }
        }
    }
}
