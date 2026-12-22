package com.matazonic.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

class SearchState {
    var query by mutableStateOf("")
    var result by mutableStateOf<SearchResult?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

@Composable
fun SearchPane(
    api: Subsonic, state: SearchState,
    onAlbum: (String) -> Unit, onArtist: (String) -> Unit, onPlaylist: (String) -> Unit,
    playlists: List<Playlist>, onNowPlaying: () -> Unit,
) {
    // Search as you type, after a short pause.
    LaunchedEffect(state.query) {
        val q = state.query.trim()
        if (q.length < 2) { state.result = null; return@LaunchedEffect }
        delay(450)
        state.busy = true; state.error = null
        try { state.result = api.search(q) } catch (e: Exception) { state.error = e.message }
        state.busy = false
    }
    // Voice search: Android's speech input where the box has it; otherwise the keyboard's own mic.
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { res ->
        res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { state.query = it }
    }
    val speech = remember {
        android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a song, artist or album")
    }
    val canSpeak = remember { speech.resolveActivity(ctx.packageManager) != null }
    val field = remember { androidx.compose.ui.focus.FocusRequester() }
    val q = state.query.trim()
    val matchingPlaylists = if (q.length < 2) emptyList() else playlists.filter { it.name.contains(q, ignoreCase = true) }
    val r = state.result

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 60.dp)) {
        item {
            OutlinedTextField(
                value = state.query, onValueChange = { state.query = it }, singleLine = true,
                label = { Text("Search songs, artists, albums and playlists") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Pink, unfocusedBorderColor = PanelHi,
                    focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
                    focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
                ),
                modifier = Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 18.dp, bottom = 8.dp)
                    .focusRequester(field)
                    .onPreviewKeyEvent {
                        // The remote's mic / search button starts voice search.
                        val k = it.nativeKeyEvent.keyCode
                        if (canSpeak && it.type == androidx.compose.ui.input.key.KeyEventType.KeyUp &&
                            (k == android.view.KeyEvent.KEYCODE_SEARCH || k == android.view.KeyEvent.KEYCODE_VOICE_ASSIST)
                        ) { runCatching { voice.launch(speech) }; true } else false
                    },
            )
            Row(Modifier.padding(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Pill("🎤  Voice search") {
                    if (canSpeak && runCatching { voice.launch(speech) }.isSuccess) return@Pill
                    // Fire TV: open the keyboard, whose mic button does speech-to-text.
                    runCatching { field.requestFocus() }
                    PlayerConn.toast = "Press OK on the search box, then hold the mic button on your remote and speak"
                }
                if (state.query.isNotEmpty()) Pill("Clear") { state.query = "" }
            }
        }
        when {
            q.length < 2 -> item { Hint("Press OK on the box above and start typing") }
            state.error != null -> item { Hint(state.error ?: "", Pink) }
            r == null -> item { Hint("Searching…") }
            r.artists.isEmpty() && r.albums.isEmpty() && r.songs.isEmpty() && matchingPlaylists.isEmpty() -> item { Hint("Nothing found for \"$q\"") }
        }
        if (r != null && r.artists.isNotEmpty()) item {
            Header("Artists")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(22.dp), contentPadding = PaddingValues(horizontal = 50.dp, vertical = 12.dp)) {
                items(r.artists, key = { it.id }) { a -> ArtistBubble(api, a) { onArtist(a.id) } }
            }
        }
        if (r != null && r.songs.isNotEmpty()) item {
            Header("Songs")
            Column(Modifier.padding(horizontal = 56.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                r.songs.take(10).forEachIndexed { i, s ->
                    Focusable({ PlayerConn.play(api, r.songs, i); onNowPlaying() }, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), focusScale = 1.02f,
                        background = { if (it) PanelHi else Panel.copy(alpha = 0.55f) }) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AsyncImage(api.coverUrl(s.coverArt, 120), null, Modifier.size(48.dp).clip(RoundedCornerShape(6.dp)).background(PanelHi), contentScale = ContentScale.Crop)
                            Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                                Text(s.title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${s.artist} · ${s.album}", color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(formatTime(s.duration * 1000L), color = Muted, fontSize = 14.sp, modifier = Modifier.padding(end = 8.dp))
                        }
                    }
                }
            }
        }
        if (r != null && r.albums.isNotEmpty()) item {
            Header("Albums")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 50.dp, vertical = 12.dp)) {
                items(r.albums, key = { it.id }) { a -> AlbumCard(api, a, null) { onAlbum(a.id) } }
            }
        }
        if (matchingPlaylists.isNotEmpty()) item {
            Header("Playlists")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), contentPadding = PaddingValues(horizontal = 50.dp, vertical = 12.dp)) {
                items(matchingPlaylists, key = { it.id }) { p ->
                    Column(Modifier.width(150.dp)) {
                        ArtTile(api, p.coverArt, p.name, 150.dp, null) { onPlaylist(p.id) }
                        Text(p.name, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(text: String) =
    Text(text, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 56.dp, top = 14.dp, bottom = 4.dp))

@Composable
private fun Hint(text: String, color: Color = Muted) =
    Text(text, color = color, fontSize = 17.sp, modifier = Modifier.padding(horizontal = 56.dp, vertical = 8.dp))

@Composable
fun ArtistBubble(api: Subsonic, a: Artist, onClick: () -> Unit) {
    Column(Modifier.width(140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Focusable(onClick, Modifier.size(130.dp), CircleShape, focusScale = 1.1f, background = { PanelHi }) {
            AsyncImage(api.coverUrl(a.coverArt, 300), a.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (a.coverArt == null) Text(a.name.take(1).uppercase(), Modifier.align(Alignment.Center), color = Ink, fontSize = 40.sp, fontWeight = FontWeight.Bold)
        }
        Text(a.name, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

// ---------------------------------------------------------------- Artist page

@Composable
fun ArtistScreen(api: Subsonic, id: String, onAlbum: (String) -> Unit, onNowPlaying: () -> Unit = {}) {
    var data by remember { mutableStateOf<Pair<Artist, List<Album>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var info by remember { mutableStateOf<ArtistInfo?>(null) }
    var bioOpen by remember { mutableStateOf(false) }
    LaunchedEffect(id) { try { data = api.artist(id) } catch (e: Exception) { error = e.message ?: "Couldn't load artist" } }
    LaunchedEffect(id) { info = runCatching { api.artistInfo(id) }.getOrNull() }
    val d = data ?: run { Centered(error ?: "Loading…"); return }
    val (artist, albums) = d
    Column(Modifier.fillMaxSize().padding(top = 36.dp)) {
        Row(Modifier.padding(horizontal = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(110.dp).clip(CircleShape).background(PanelHi)) {
                AsyncImage(info?.imageUrl ?: api.coverUrl(artist.coverArt, 300), artist.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Spacer(Modifier.width(24.dp))
            Column(Modifier.weight(1f)) {
                Text(artist.name, color = Ink, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("Artist · ${albums.size} albums", color = Cyan, fontSize = 18.sp)
                info?.bio?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, end = 24.dp))
                }
            }
            if (info?.bio?.isNotBlank() == true) { Pill("About") { bioOpen = true }; Spacer(Modifier.width(12.dp)) }
            Pill("Artist radio") { PlayerConn.artistRadio(api, artist, onNowPlaying) }
        }
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            contentPadding = PaddingValues(horizontal = 56.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(albums.sortedByDescending { it.year }, key = { it.id }) { a -> AlbumCard(api, a, null, size = 170.dp) { onAlbum(a.id) } }
        }
    }
    if (bioOpen) MenuDialog(artist.name, "Biography", { bioOpen = false }) {
        // Scrolls with the remote: each paragraph can be focused.
        LazyColumn(Modifier.height(380.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(info?.bio.orEmpty().split(Regex("(?<=[.!?])\\s+")).chunked(3).map { it.joinToString(" ").trim() }.filter { it.isNotBlank() }) { para ->
                Focusable({}, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), focusScale = 1f,
                    background = { if (it) PanelHi else Color.Transparent }) {
                    Text(para, color = Ink, fontSize = 16.sp, modifier = Modifier.padding(10.dp))
                }
            }
        }
    }
}
