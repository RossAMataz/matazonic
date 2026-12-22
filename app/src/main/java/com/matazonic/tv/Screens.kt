package com.matazonic.tv

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.media3.common.Player
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Login

@Composable
fun LoginScreen(prefs: Prefs, onDone: (Subsonic) -> Unit) {
    var server by remember { mutableStateOf(prefs.server) }
    var away by remember { mutableStateOf(prefs.awayServer) }
    var user by remember { mutableStateOf(prefs.user) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copying by remember { mutableStateOf(false) }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }

    Box(Modifier.fillMaxSize()) {
        Image(painterResource(R.drawable.bg), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.55f)
        Column(
            Modifier.align(Alignment.Center).width(600.dp).background(Bg.copy(alpha = 0.85f), RoundedCornerShape(20.dp)).padding(26.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Wordmark(44)
            Text("Connect to your Navidrome server", color = Muted, fontSize = 18.sp)
            Field("Server address (e.g. http://192.168.1.20:4533)", server, { server = it }, KeyboardType.Uri, focus = if (server.isEmpty()) first else null)
            Field("Away address (optional, e.g. your Tailscale address)", away, { away = it }, KeyboardType.Uri)
            Field("Username", user, { user = it }, KeyboardType.Text)
            Field("Password", pass, { pass = it }, KeyboardType.Password, password = true)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(if (busy) "Connecting…" else "Connect", focusRequester = if (server.isEmpty()) null else first) {
                if (busy) return@Pill
                scope.launch {
                    busy = true; error = null
                    val api = Subsonic(server, user.trim(), pass, away.trim(), prefs.salt)
                    try {
                        api.ping()
                        prefs.server = server.trim(); prefs.awayServer = away.trim(); prefs.user = user.trim(); prefs.password = pass
                        onDone(api)
                    } catch (e: Exception) {
                        error = e.message ?: "Couldn't connect"
                    }
                    busy = false
                }
            }
            Pill("Copy from another TV") { copying = true }
            }
            error?.let { Text(it, color = Pink, fontSize = 16.sp) }
        }
    }
    if (copying) CopySetupDialog({ copying = false }) {
        (ctx as? android.app.Activity)?.recreate()
    }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
}

@Composable
private fun Field(
    label: String, value: String, onChange: (String) -> Unit, type: KeyboardType,
    password: Boolean = false, focus: FocusRequester? = null,
) {
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true,
        label = { Text(label) },
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Pink, unfocusedBorderColor = PanelHi,
            focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
            focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
        ),
        modifier = Modifier.fillMaxWidth()
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused },
    )
}


@Composable
fun Centered(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, color = Muted, fontSize = 20.sp) }
}

// ---------------------------------------------------------------- Library picker

@Composable
fun LibraryPicker(libraries: List<Library>, selected: Set<String>, onDismiss: () -> Unit, onDone: (Set<String>) -> Unit) {
    var sel by remember { mutableStateOf(selected) }
    val allIds = libraries.map { it.id }.toSet()
    val effective = if (sel.isEmpty()) allIds else sel
    val doneFocus = remember { FocusRequester() }
    val firstFocus = remember { FocusRequester() }

    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(560.dp).background(Bg, RoundedCornerShape(20.dp)).border(2.dp, PanelHi, RoundedCornerShape(20.dp)).padding(28.dp)) {
            Text("Libraries", color = Ink, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("Choose what shows on your home screen", color = Muted, fontSize = 15.sp)
            Spacer(Modifier.height(14.dp))
            LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(6.dp)) {
                item { CheckRow("All libraries", sel.isEmpty(), firstFocus) { sel = emptySet() } }
                items(libraries, key = { it.id }) { lib ->
                    CheckRow(lib.name, lib.id in effective) {
                        val n = if (lib.id in effective) effective - lib.id else effective + lib.id
                        if (n.isNotEmpty()) sel = if (n == allIds) emptySet() else n
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill("Done", focusRequester = doneFocus) { onDone(sel) }
                Pill("Cancel", onClick = onDismiss)
            }
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { firstFocus.requestFocus() } }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, focus: FocusRequester? = null, onClick: () -> Unit) {
    Focusable(onClick, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), focus, focusScale = 1.02f) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (checked) Pink else Color.Transparent)
                    .border(2.dp, if (checked) Pink else Muted, RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) { if (checked) Text("✓", color = OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(16.dp))
            Text(label, color = Ink, fontSize = 18.sp)
        }
    }
}

// ---------------------------------------------------------------- Album & playlist pages

@Composable
fun AlbumScreen(api: Subsonic, id: String, onPlayed: () -> Unit, onAlbum: (String) -> Unit = {}, onArtist: (String) -> Unit = {}) {
    var data by remember(id) { mutableStateOf<Pair<Album, List<Song>>?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { try { data = api.album(id) } catch (e: Exception) { error = e.message ?: "Couldn't load album" } }
    val d = data ?: run { Centered(error ?: "Loading…"); return }
    val (album, songs) = d
    TrackListPage(
        api, album.coverArt, album.name, album.artist,
        listOfNotNull(album.year.takeIf { it > 0 }?.toString(), album.genre.ifBlank { null }, "${songs.size} tracks", "${songs.sumOf { it.duration } / 60} min").joinToString(" · "),
        songs, showArtist = { it.artist.isNotBlank() && it.artist != album.artist }, onPlayed = onPlayed,
        onAlbum = null, onArtist = onArtist,
        artistButton = album.artistId.takeIf { it.isNotBlank() }?.let { aid -> { onArtist(aid) } },
        extras = { AlbumExtras(api, album, onAlbum) },
    )
}

@Composable
fun PlaylistScreen(api: Subsonic, id: String, onPlayed: () -> Unit, onAlbum: (String) -> Unit = {}, onArtist: (String) -> Unit = {}) {
    var data by remember(id) { mutableStateOf<Pair<Playlist, List<Song>>?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(id) { try { data = api.playlist(id) } catch (e: Exception) { error = e.message ?: "Couldn't load playlist" } }
    val d = data ?: run { Centered(error ?: "Loading…"); return }
    val (pl, songs) = d
    TrackListPage(
        api, pl.coverArt, pl.name, "Playlist" + if (pl.owner.isNotBlank()) " · ${pl.owner}" else "",
        "${songs.size} tracks · ${songs.sumOf { it.duration } / 60} min",
        songs, showArtist = { true }, onPlayed = onPlayed, onAlbum = onAlbum, onArtist = onArtist,
    )
}

@Composable
private fun TrackListPage(
    api: Subsonic, coverArt: String?, title: String, subtitle: String, meta: String,
    songs: List<Song>, showArtist: (Song) -> Boolean, onPlayed: () -> Unit,
    onAlbum: ((String) -> Unit)?, onArtist: ((String) -> Unit)?,
    artistButton: (() -> Unit)? = null,
    extras: (@Composable () -> Unit)? = null,
) {
    val playFocus = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<Song?>(null) }
    var addAll by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        AsyncImage(api.coverUrl(coverArt, 900), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.16f)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Bg.copy(alpha = 0.5f), Bg))))
        Row(Modifier.fillMaxSize().padding(horizontal = 56.dp, vertical = 36.dp)) {
            Column(Modifier.width(340.dp)) {
                AsyncImage(
                    api.coverUrl(coverArt, 800), title,
                    Modifier.size(300.dp).clip(RoundedCornerShape(14.dp)).background(PanelHi), contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.height(14.dp))
                Text(title, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Cyan, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(meta, color = Muted, fontSize = 14.sp, maxLines = 2)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Play", focusRequester = playFocus) { PlayerConn.play(api, songs); onPlayed() }
                    Pill("Shuffle") { PlayerConn.play(api, songs, shuffle = true); onPlayed() }
                    Pill("•••") { addAll = true }
                }
                if (artistButton != null) {
                    Spacer(Modifier.height(10.dp))
                    Pill("Go to artist", onClick = artistButton)
                }
            }
            Spacer(Modifier.width(36.dp))
            LazyColumn(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(8.dp)) {
                itemsIndexed(songs, key = { i, s -> "$i-${s.id}" }) { i, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Focusable({ PlayerConn.play(api, songs, i); onPlayed() }, Modifier.weight(1f), RoundedCornerShape(10.dp), focusScale = 1.02f,
                            background = { if (it) PanelHi else Panel.copy(alpha = 0.6f) }) {
                            Row(Modifier.padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text((i + 1).toString(), color = Muted, fontSize = 16.sp, modifier = Modifier.width(40.dp))
                                Column(Modifier.weight(1f)) {
                                    Text((if (s.starred) "♥ " else "") + s.title, color = Ink, fontSize = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (showArtist(s)) Text(s.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(formatTime(s.duration * 1000L), color = Muted, fontSize = 16.sp)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        // Press right on a song to reach its options.
                        Focusable({ menuFor = s }, Modifier.size(46.dp), RoundedCornerShape(50), focusScale = 1.1f,
                            background = { if (it) Pink else Color.Transparent }) { f ->
                            Text("⋯", Modifier.align(Alignment.Center), color = if (f) OnAccent else Muted, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (extras != null) item { extras() }
            }
        }
    }
    menuFor?.let { TrackActionsDialog(api, it, { menuFor = null }, onAlbum, onArtist, onPlayed) }
    if (addAll) {
        var picking by remember { mutableStateOf(false) }
        if (picking) PlaylistPickerDialog(api, songs) { addAll = false }
        else MenuDialog(title, "${songs.size} songs", { addAll = false }) {
            val f = remember { FocusRequester() }
            MenuItem("Play next", f) { PlayerConn.playNext(api, songs); addAll = false }
            MenuItem("Add to queue") { PlayerConn.addToQueue(api, songs); addAll = false }
            MenuItem("Add all to playlist…") { picking = true }
            LaunchedEffect(Unit) { delay(120); runCatching { f.requestFocus() } }
        }
    }
    LaunchedEffect(songs) { delay(120); runCatching { playFocus.requestFocus() } }
}
