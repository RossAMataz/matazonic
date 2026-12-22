package com.matazonic.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A remote-friendly menu: a title and a column of options. */
@Composable
fun MenuDialog(title: String, subtitle: String? = null, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(500.dp).background(Bg.copy(alpha = 1f), RoundedCornerShape(20.dp))
                .background(Panel, RoundedCornerShape(20.dp))
                .border(2.dp, PanelHi, RoundedCornerShape(20.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, color = Muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}

@Composable
fun MenuItem(text: String, focus: FocusRequester? = null, onClick: () -> Unit) {
    Focusable(onClick, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), focus, focusScale = 1.02f,
        background = { if (it) Pink else PanelHi.copy(alpha = 0.6f) }) { f ->
        Text(text, Modifier.padding(horizontal = 18.dp, vertical = 13.dp), color = if (f) OnAccent else Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Options for one song: play next, queue, playlist, radio, favourite, go to album/artist. */
@Composable
fun TrackActionsDialog(
    api: Subsonic, song: Song, onDismiss: () -> Unit,
    onAlbum: ((String) -> Unit)? = null, onArtist: ((String) -> Unit)? = null, onNowPlaying: () -> Unit = {},
) {
    var picking by remember { mutableStateOf(false) }
    var starred by remember { mutableStateOf(song.starred) }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    var rating by remember { mutableStateOf(PlayerConn.songFor(song.id)?.rating ?: song.rating) }
    var rating_open by remember { mutableStateOf(false) }
    if (picking) { PlaylistPickerDialog(api, listOf(song), onDismiss); return }
    if (rating_open) { RatingDialog(api, song, rating, onDismiss); return }
    MenuDialog(song.title, song.artist, onDismiss) {
        MenuItem("Play next", first) { PlayerConn.playNext(api, listOf(song)); onDismiss() }
        MenuItem("Add to queue") { PlayerConn.addToQueue(api, listOf(song)); onDismiss() }
        MenuItem("Add to playlist…") { picking = true }
        MenuItem("Rate  " + stars(rating)) { rating_open = true }
        MenuItem("Song radio") { onDismiss(); PlayerConn.songRadio(api, song, onNowPlaying) }
        MenuItem(if (starred) "♥  Remove from favourites" else "♡  Add to favourites") {
            scope.launch {
                runCatching { api.star(song.id, !starred) }.onSuccess {
                    starred = !starred
                    PlayerConn.toast = if (starred) "Added to favourites" else "Removed from favourites"
                }
            }
        }
        if (onAlbum != null && song.albumId.isNotBlank()) MenuItem("Go to album") { onDismiss(); onAlbum(song.albumId) }
        if (onArtist != null && song.artistId.isNotBlank()) MenuItem("Go to artist") { onDismiss(); onArtist(song.artistId) }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { first.requestFocus() } }
}

/** Choose a server playlist to add songs to, or make a new one. */
@Composable
fun PlaylistPickerDialog(api: Subsonic, songs: List<Song>, onDismiss: () -> Unit) {
    var lists by remember { mutableStateOf<List<Playlist>?>(null) }
    var naming by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { lists = runCatching { api.playlists() }.getOrDefault(emptyList()) }
    fun done(msg: String) { PlayerConn.toast = msg; onDismiss() }
    MenuDialog("Add to playlist", if (songs.size == 1) songs[0].title else "${songs.size} songs", onDismiss) {
        if (naming) {
            OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Playlist name") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Pink, unfocusedBorderColor = PanelHi, focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
                    focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            MenuItem("Create playlist") {
                if (name.isBlank()) return@MenuItem
                scope.launch {
                    runCatching { api.createPlaylist(name.trim(), songs.map { it.id }) }
                        .onSuccess { done("Created \"${name.trim()}\"") }
                        .onFailure { done("Couldn't create playlist: ${it.message}") }
                }
            }
            return@MenuDialog
        }
        val l = lists
        if (l == null) Text("Loading…", color = Muted, fontSize = 16.sp)
        else LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
            item { MenuItem("+  New playlist…", first) { naming = true } }
            items(l, key = { it.id }) { p ->
                MenuItem(p.name) {
                    scope.launch {
                        runCatching { api.addToPlaylist(p.id, songs.map { it.id }) }
                            .onSuccess { done("Added to ${p.name}") }
                            .onFailure { done("Couldn't add: ${it.message}") }
                    }
                }
            }
        }
    }
    LaunchedEffect(lists) { delay(150); runCatching { first.requestFocus() } }
}

/** Options for a song waiting in the queue. */
@Composable
fun QueueActionsDialog(item: QueueItem, onDismiss: () -> Unit) {
    val first = remember { FocusRequester() }
    MenuDialog(item.title, item.artist, onDismiss) {
        MenuItem("Play now", first) { PlayerConn.jumpTo(item.index); onDismiss() }
        MenuItem("Play next") { PlayerConn.moveToNext(item.index); onDismiss() }
        MenuItem("Remove from queue") { PlayerConn.removeAt(item.index); onDismiss() }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { first.requestFocus() } }
}

/** Pick a speaker on the network to play to. */
@Composable
fun CastDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (Cast.active == null) Cast.discover(ctx) }
    MenuDialog("Play on a speaker", Cast.active?.let { "Playing on ${it.name}" } ?: "DLNA / UPnP speakers on your Wi-Fi", onDismiss) {
        Cast.active?.let { dev ->
            MenuItem("Stop playing on ${dev.name}", first) { Cast.stop(resumeHere = true); onDismiss() }
            return@MenuDialog
        }
        if (Cast.searching) Text("Searching your network…", color = Muted, fontSize = 16.sp)
        Cast.devices.forEachIndexed { i, d -> MenuItem(d.name, if (i == 0) first else null) { Cast.start(d); onDismiss() } }
        Cast.status?.let { Text(it, color = Muted, fontSize = 14.sp) }
        if (!Cast.searching) MenuItem("Search again", if (Cast.devices.isEmpty()) first else null) {
            Cast.status = null
            Cast.devices = emptyList()
        }
    }
    LaunchedEffect(Cast.devices, Cast.searching) {
        if (!Cast.searching && Cast.devices.isEmpty() && Cast.active == null && Cast.status == null) Cast.discover(ctx)
        delay(150); runCatching { first.requestFocus() }
    }
}

/** Small message that appears for a few seconds at the bottom of the screen. */
@Composable
fun ToastHost() {
    val msg = PlayerConn.toast ?: Cast.status?.takeIf { it.startsWith("Couldn't") }
    LaunchedEffect(PlayerConn.toast) { if (PlayerConn.toast != null) { delay(3000); PlayerConn.toast = null } }
    if (msg != null) Box(Modifier.fillMaxSize().padding(bottom = 36.dp), contentAlignment = Alignment.BottomCenter) {
        Row(Modifier.background(PanelHi, RoundedCornerShape(50)).border(1.dp, Pink, RoundedCornerShape(50)).padding(horizontal = 22.dp, vertical = 12.dp)) {
            Text(msg, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

fun stars(n: Int) = if (n <= 0) "☆☆☆☆☆" else "★".repeat(n.coerceAtMost(5)) + "☆".repeat(5 - n.coerceAtMost(5))

/** Pick 1–5 stars for a song (saved on the server). */
@Composable
fun RatingDialog(api: Subsonic, song: Song, current: Int, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    MenuDialog("Rate song", song.title, onDismiss) {
        (5 downTo 1).forEach { n ->
            MenuItem(stars(n) + if (n == current) "   (current)" else "", if (n == current.coerceAtLeast(1).let { if (current == 0) 5 else it }) first else null) {
                scope.launch {
                    runCatching { api.setRating(song.id, n) }
                        .onSuccess { PlayerConn.updateRating(song.id, n); PlayerConn.toast = "Rated ${stars(n)}" }
                        .onFailure { PlayerConn.toast = "Couldn't save rating: ${it.message}" }
                    onDismiss()
                }
            }
        }
        if (current > 0) MenuItem("Clear rating") {
            scope.launch {
                runCatching { api.setRating(song.id, 0) }.onSuccess { PlayerConn.updateRating(song.id, 0); PlayerConn.toast = "Rating cleared" }
                onDismiss()
            }
        }
    }
    LaunchedEffect(Unit) { delay(120); runCatching { first.requestFocus() } }
}
