package com.matazonic.remote

import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Celebration
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var model: RemoteModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        model = RemoteModel(this)
        handleLink(intent)
        setContent { App(model) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(i: Intent?) {
        val u = i?.data ?: return
        if (u.scheme == "matazonic" && u.host == "connect") {
            val host = u.getQueryParameter("host") ?: return
            model.openLink(host, u.getQueryParameter("port")?.toIntOrNull() ?: 8484)
            model.goTo = Tab.Tvs
        }
    }

    override fun onStart() { super.onStart(); model.startPolling(); NowService.stop(this) }
    override fun onStop() {
        model.stopPolling()
        // Keep TV controls in the notification shade while music is playing and the app is in the background.
        if (model.now.playing && model.now.paired) NowService.start(this)
        super.onStop()
    }

    // The phone's volume buttons turn the TV up and down.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val vol = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (vol && model.store.volumeKeys && model.now.paired && model.connected) {
            if (event.action == KeyEvent.ACTION_DOWN) model.cmd(if (event.keyCode == KeyEvent.KEYCODE_VOLUME_UP) "volup" else "voldown")
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

enum class Tab { Remote, Library, Party, Tvs }

@Composable
fun App(m: RemoteModel) {
    var tab by remember { mutableStateOf(if (m.tv == null) Tab.Tvs else Tab.Remote) }
    var queue by remember { mutableStateOf(false) }
    LaunchedEffect(m.goTo) { m.goTo?.let { tab = it; m.goTo = null } }
    val bg by animateColorAsState(T.p.bg, label = "bg")
    Box(Modifier.fillMaxSize().background(bg).background(Brush.verticalGradient(listOf(T.p.panelHi.copy(alpha = 0.55f), bg, bg)))) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    queue -> { BackHandler { queue = false }; QueueScreen(m) { queue = false } }
                    tab == Tab.Remote -> RemoteScreen(m, onTvs = { tab = Tab.Tvs }, onQueue = { queue = true })
                    tab == Tab.Library -> LibraryScreen(m)
                    tab == Tab.Party -> PartyScreen(m)
                    else -> TvsScreen(m)
                }
            }
            NavBar(tab) { tab = it; queue = false }
        }
        ToastHost(m)
    }
}

@Composable
private fun NavBar(tab: Tab, onPick: (Tab) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(T.p.bg.copy(alpha = 0.95f)).navigationBarsPadding().padding(top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceAround,
    ) {
        listOf(Tab.Remote to (Icons.Filled.SettingsRemote to "Remote"), Tab.Library to (Icons.Filled.LibraryMusic to "Library"),
            Tab.Party to (Icons.Filled.Celebration to "Party"), Tab.Tvs to (Icons.Filled.Tv to "TVs")).forEach { (t, v) ->
            val on = t == tab
            Press({ onPick(t) }, Modifier.width(76.dp), RoundedCornerShape(14.dp), Color.Transparent, label = v.second) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(vertical = 4.dp)) {
                    IconView(v.first, if (on) T.p.accent else T.p.muted, 24.dp)
                    Text(v.second, color = if (on) T.p.accent else T.p.muted, fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun ToastHost(m: RemoteModel) {
    val t = m.toast ?: return
    LaunchedEffect(t) { delay(2500); if (m.toast == t) m.toast = null }
    Box(Modifier.fillMaxSize().padding(bottom = 110.dp), contentAlignment = Alignment.BottomCenter) {
        Text(t, color = T.p.ink, fontSize = 14.sp, modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(T.p.panelHi).padding(horizontal = 16.dp, vertical = 10.dp))
    }
}

// ------------------------------------------------------------------------------------ Remote

@Composable
private fun TopBar(m: RemoteModel, onTvs: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("MATAZONIC", style = TextStyle(brush = Wordmark, fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp))
        Spacer(Modifier.weight(1f))
        Press(onTvs, shape = RoundedCornerShape(18.dp), label = "Choose TV") {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(if (m.connected) Color(0xFF39F2A0) else Color(0xFFFF5A5A)))
                Spacer(Modifier.width(8.dp))
                Text(m.tv?.name ?: "No TV", color = T.p.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp))
            }
        }
    }
}

@Composable
fun RemoteScreen(m: RemoteModel, onTvs: () -> Unit, onQueue: () -> Unit) {
    val n = m.now
    var typing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        TopBar(m, onTvs)
        if (m.tv != null && m.connected && !n.paired) {
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.p.panelHi).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Pair to use the D-pad, volume and library", color = T.p.ink, fontSize = 13.sp, modifier = Modifier.weight(1f))
                PillBtn("Pair", primary = true) { onTvs() }
            }
            Spacer(Modifier.height(8.dp))
        }
        // Now playing
        Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(T.p.panel).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(m.art(n.art), null, Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)).background(T.p.panelHi), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(n.title.ifBlank { if (m.connected) "Nothing playing" else "Not connected" }, color = T.p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(n.artist, color = T.p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val f = if (n.dur > 0) (n.pos.toFloat() / n.dur).coerceIn(0f, 1f) else 0f
                Box(Modifier.padding(top = 9.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(T.p.panelHi)) {
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Brush.horizontalGradient(listOf(T.p.accent, T.p.accent2))))
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(fmt(n.pos), color = T.p.muted, fontSize = 11.sp); Spacer(Modifier.weight(1f)); Text(fmt(n.dur), color = T.p.muted, fontSize = 11.sp)
                }
            }
            Press({ m.cmd("love") }, Modifier.size(44.dp), CircleShape, Color.Transparent, label = "Love") {
                IconView(if (n.loved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, T.p.accent, 24.dp)
            }
        }
        // Transport
        Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundBtn(Icons.Filled.SkipPrevious, "Previous") { m.cmd("prev") }
            Box(Modifier.shadow(20.dp, CircleShape, ambientColor = T.p.accent, spotColor = T.p.accent)) {
                RoundBtn(if (n.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause", 72.dp, primary = true) { m.cmd("toggle") }
            }
            RoundBtn(Icons.Filled.SkipNext, "Next") { m.cmd("next") }
        }
        // D-pad and volume
        Row(Modifier.padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            DPad(m)
            Column(
                Modifier.width(60.dp).height(236.dp).clip(RoundedCornerShape(30.dp)).background(T.p.panel).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Press({ m.cmd("volup") }, Modifier.size(52.dp, 64.dp), CircleShape, Color.Transparent, label = "Volume up") { IconView(Icons.Filled.Add, T.p.ink, 28.dp) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    IconView(if (n.muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp, T.p.muted, 20.dp)
                    Text(if (n.muted) "MUTE" else "${(100 * n.volume / n.volumeMax)}%", color = T.p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                Press({ m.cmd("voldown") }, Modifier.size(52.dp, 64.dp), CircleShape, Color.Transparent, label = "Volume down") { IconView(Icons.Filled.Remove, T.p.ink, 28.dp) }
            }
        }
        // Back / Home / Menu / Mute
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            listOf(Triple(Icons.AutoMirrored.Filled.Undo, "Back", "back"), Triple(Icons.Filled.Home, "Home", "home"), Triple(Icons.Filled.Menu, "Menu", "menu")).forEach { (ic, l, k) ->
                Press({ m.key(k) }, Modifier.size(64.dp, 48.dp), RoundedCornerShape(24.dp), label = l) { IconView(ic, T.p.ink, 22.dp) }
            }
            Press({ m.cmd("mute") }, Modifier.size(64.dp, 48.dp), RoundedCornerShape(24.dp), label = "Mute") { IconView(Icons.AutoMirrored.Filled.VolumeOff, T.p.ink, 22.dp) }
        }
        // Quick actions
        Row(Modifier.padding(horizontal = 20.dp, vertical = 20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Chip("Shuffle", Icons.Filled.Shuffle, n.shuffle, Modifier.weight(1f)) { m.cmd("shuffle") }
            Chip("Repeat", if (n.repeat == 1) Icons.Filled.RepeatOne else Icons.Filled.Repeat, n.repeat > 0, Modifier.weight(1f)) { m.cmd("repeat") }
            Chip("Queue", Icons.AutoMirrored.Filled.QueueMusic, false, Modifier.weight(1f)) { onQueue() }
            Chip("Keyboard", Icons.Filled.Keyboard, false, Modifier.weight(1f)) { typing = true }
        }
    }
    if (typing) TypeDialog(onDismiss = { typing = false }) { q -> typing = false; m.send("text", mapOf("q" to q)) { m.toast = "Searching on the TV" } }
}

@Composable
private fun Chip(label: String, icon: Icon, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Press(onClick, modifier.height(66.dp), RoundedCornerShape(16.dp), T.p.panel, if (on) T.p.accent else null, label) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            IconView(icon, if (on) T.p.accent else T.p.accent2, 22.dp)
            Text(label, color = T.p.ink, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

@Composable
private fun DPad(m: RemoteModel) {
    Box(
        Modifier.size(236.dp).shadow(24.dp, CircleShape, ambientColor = T.p.accent2, spotColor = T.p.accent2).clip(CircleShape)
            .background(Brush.radialGradient(listOf(T.p.panelHi, T.p.panel))).border(1.dp, T.p.panelHi, CircleShape),
    ) {
        DArrow(m, Icons.Filled.KeyboardArrowUp, "Up", "up", Alignment.TopCenter)
        DArrow(m, Icons.Filled.KeyboardArrowDown, "Down", "down", Alignment.BottomCenter)
        DArrow(m, Icons.Filled.KeyboardArrowLeft, "Left", "left", Alignment.CenterStart)
        DArrow(m, Icons.Filled.KeyboardArrowRight, "Right", "right", Alignment.CenterEnd)
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Press({ m.key("ok") }, Modifier.size(96.dp), CircleShape, T.p.panelHi, T.p.accent, "OK") {
                Text("OK", color = T.p.ink, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun DArrow(m: RemoteModel, ic: Icon, l: String, k: String, a: Alignment) {
    Box(Modifier.fillMaxSize().padding(6.dp), contentAlignment = a) {
        Press({ m.key(k) }, Modifier.size(64.dp), CircleShape, Color.Transparent, label = l) { IconView(ic, T.p.accent2, 34.dp) }
    }
}

@Composable
private fun TypeDialog(onDismiss: () -> Unit, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.p.panel,
        title = { Text("Search on the TV", color = T.p.ink, fontWeight = FontWeight.Bold) },
        text = { Field(text, { text = it }, "Song, artist or album", Modifier.focusRequester(fr), onDone = { if (text.isNotBlank()) onSend(text) }) },
        confirmButton = { TextButton({ if (text.isNotBlank()) onSend(text) }) { Text("Search", color = T.p.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = T.p.muted) } },
    )
    LaunchedEffect(Unit) { delay(150); runCatching { fr.requestFocus() } }
}

@Composable
fun Field(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, icon: Icon? = null, number: Boolean = false, onDone: () -> Unit = {}) {
    Row(modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(T.p.panelHi).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { IconView(it, T.p.muted, 18.dp); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(hint, color = T.p.muted, fontSize = 15.sp)
            BasicTextField(
                value, onChange, singleLine = true, cursorBrush = SolidColor(T.p.accent),
                textStyle = TextStyle(color = T.p.ink, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

// ------------------------------------------------------------------------------------ rows

@Composable
fun TrackRow(m: RemoteModel, title: String, sub: String, art: String?, round: Boolean = false, onClick: () -> Unit, action: (@Composable () -> Unit)? = null) {
    Press(onClick, Modifier.fillMaxWidth().padding(horizontal = 8.dp), RoundedCornerShape(14.dp), Color.Transparent) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(m.art(art), null, Modifier.size(48.dp).clip(if (round) CircleShape else RoundedCornerShape(10.dp)).background(T.p.panelHi), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(title, color = T.p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (sub.isNotBlank()) Text(sub, color = T.p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            action?.invoke()
        }
    }
}

@Composable
fun SmallAction(icon: Icon, label: String, onClick: () -> Unit) =
    Press(onClick, Modifier.size(40.dp), CircleShape, T.p.panel, label = label) { IconView(icon, T.p.accent2, 20.dp) }

// ------------------------------------------------------------------------------------ Library

private data class Level(val kind: String, val id: String, val name: String)

@Composable
fun LibraryScreen(m: RemoteModel) {
    var tab by remember { mutableStateOf("favourites") }
    var query by remember { mutableStateOf("") }
    val stack = remember { mutableStateListOf<Level>() }
    var tracks by remember { mutableStateOf<List<Track>?>(null) }
    var albums by remember { mutableStateOf<List<AlbumItem>>(emptyList()) }
    var artists by remember { mutableStateOf<List<ArtistItem>>(emptyList()) }
    var lists by remember { mutableStateOf<List<PlaylistItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    val top = stack.lastOrNull()
    BackHandler(stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }

    LaunchedEffect(tab, top, query, m.tv?.key, m.now.paired) {
        if (!m.now.paired) return@LaunchedEffect
        if (query.isNotBlank()) delay(400)
        loading = true; tracks = null; albums = emptyList(); artists = emptyList(); lists = emptyList()
        when {
            query.isNotBlank() -> m.load("search", mapOf("q" to query)).let { tracks = m.tracks(it); albums = m.albums(it); artists = m.artists(it) }
            top?.kind == "album" -> tracks = m.tracks(m.load("lib/album", mapOf("id" to top.id)))
            top?.kind == "playlist" -> tracks = m.tracks(m.load("lib/playlist", mapOf("id" to top.id)))
            top?.kind == "artist" -> albums = m.albums(m.load("lib/artist", mapOf("id" to top.id)))
            tab == "favourites" -> tracks = m.tracks(m.load("lib/favourites"))
            tab == "artists" -> artists = m.artists(m.load("lib/artists"))
            tab == "playlists" -> lists = m.playlists(m.load("lib/playlists"))
            tab == "albums" -> albums = m.albums(m.load("lib/albums", mapOf("type" to "newest")))
        }
        loading = false
    }

    fun playCtx(start: Int, shuffle: Boolean) {
        val t = tracks ?: return
        val p = when {
            query.isBlank() && top?.kind == "album" -> mapOf("type" to "album", "id" to top.id)
            query.isBlank() && top?.kind == "playlist" -> mapOf("type" to "playlist", "id" to top.id)
            query.isBlank() && top == null && tab == "favourites" -> mapOf("type" to "favourites")
            else -> mapOf("type" to "songs", "ids" to t.joinToString(",") { it.id })
        }
        m.send("play", p + mapOf("start" to start, "shuffle" to if (shuffle) 1 else 0)) { r -> if (r.optBoolean("ok")) m.toast = "Playing on ${m.tv?.name}" }
    }

    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        item {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(12.dp))
                Title(top?.name ?: "Library")
                Spacer(Modifier.height(12.dp))
                if (top == null) Field(query, { query = it }, "Search songs, artists, albums", icon = Icons.Filled.Search)
            }
        }
        if (!m.now.paired) { item { NeedPair(m) }; return@LazyColumn }
        if (top == null && query.isBlank()) item {
            LazyRow(Modifier.padding(top = 12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(listOf("favourites" to "Favourites", "artists" to "Artists", "playlists" to "Playlists", "albums" to "Albums")) { (k, l) ->
                    Press({ tab = k }, shape = RoundedCornerShape(18.dp), color = if (tab == k) T.p.accent else T.p.panel) {
                        Text(l, color = if (tab == k) T.p.onAccent else T.p.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
        }
        if (top != null) item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) { PillBtn("Back", icon = Icons.Filled.KeyboardArrowLeft) { stack.removeAt(stack.lastIndex) } }
        }
        if (loading) item { Note("Loading…", Modifier.padding(20.dp)) }
        tracks?.let { t ->
            if (t.isNotEmpty()) item {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillBtn("Play on TV", Modifier.weight(1f), primary = true, icon = Icons.Filled.PlayArrow) { playCtx(0, false) }
                    PillBtn("Shuffle", Modifier.weight(1f), icon = Icons.Filled.Shuffle) { playCtx(0, true) }
                }
            }
            if (query.isNotBlank() && t.isNotEmpty()) item { Section("Songs") }
            itemsIndexed(t, key = { i, s -> "t$i${s.id}" }) { i, s ->
                TrackRow(m, s.title, s.artist, s.art, onClick = { playCtx(i, false) }) {
                    SmallAction(Icons.AutoMirrored.Filled.PlaylistAdd, "Play next") {
                        m.send("queue/add", mapOf("ids" to s.id, "next" to 1)) { r -> if (r.optBoolean("ok")) m.toast = "Playing next: ${s.title}" }
                    }
                }
            }
            if (!loading && t.isEmpty() && albums.isEmpty() && artists.isEmpty()) item { Note("Nothing here yet.", Modifier.padding(20.dp)) }
        }
        if (query.isNotBlank() && artists.isNotEmpty()) item { Section("Artists") }
        items(artists, key = { "a" + it.id }) { a ->
            TrackRow(m, a.name, if (a.albums > 0) "${a.albums} albums" else "Artist", a.art, round = true, onClick = { query = ""; stack.add(Level("artist", a.id, a.name)) })
        }
        if (query.isNotBlank() && albums.isNotEmpty()) item { Section("Albums") }
        items(albums, key = { "al" + it.id }) { a ->
            TrackRow(m, a.name, listOfNotNull(a.artist.ifBlank { null }, a.year.takeIf { it > 0 }?.toString()).joinToString(" · "), a.art,
                onClick = { query = ""; stack.add(Level("album", a.id, a.name)) })
        }
        items(lists, key = { "p" + it.id }) { p ->
            TrackRow(m, p.name, "${p.count} songs", p.art, onClick = { stack.add(Level("playlist", p.id, p.name)) })
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun Section(text: String) =
    Text(text, color = T.p.ink, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 4.dp))

@Composable
private fun NeedPair(m: RemoteModel) {
    Column(Modifier.padding(20.dp)) {
        Note(if (m.tv == null) "Pick a TV first in the TVs tab." else "Pair this phone with ${m.tv?.name} in the TVs tab to browse your music.")
    }
}

// ------------------------------------------------------------------------------------ Queue

@Composable
fun QueueScreen(m: RemoteModel, onClose: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("Up next", Modifier.weight(1f))
                Press(onClose, Modifier.size(44.dp), CircleShape, label = "Close") { IconView(Icons.Filled.Close, T.p.ink, 22.dp) }
            }
        }
        if (m.now.upNext.isEmpty()) item { Note("Nothing queued.", Modifier.padding(20.dp)) }
        items(m.now.upNext, key = { "q" + it.index }) { q -> QueueRow(m, q) }
    }
}

@Composable
private fun QueueRow(m: RemoteModel, q: QueueEntry) {
    TrackRow(m, q.title, q.artist + if (q.by.isNotBlank()) " · added by ${q.by}" else "", q.art, onClick = { m.cmd("jump", q.index) }) {
        if (m.now.paired) SmallAction(Icons.Filled.Close, "Remove") { m.send("queue/remove", mapOf("i" to q.index)) }
    }
}

// ------------------------------------------------------------------------------------ Party

@Composable
fun PartyScreen(m: RemoteModel) {
    val n = m.now
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Track>>(emptyList()) }
    var added by remember { mutableStateOf(setOf<String>()) }
    var name by remember { mutableStateOf(m.name) }
    LaunchedEffect(query) {
        if (query.isBlank()) { results = emptyList(); return@LaunchedEffect }
        delay(400); results = m.tracks(m.load("search", mapOf("q" to query)))
    }
    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        item {
            Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Title("Party mode", Modifier.weight(1f))
                if (n.party) Text("● LIVE", color = Color(0xFF39F2A0), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (m.tv == null) { item { NeedPair(m) }; return@LazyColumn }
        if (!n.party) {
            item {
                Column(Modifier.padding(20.dp)) {
                    Note("Start a party and friends on your Wi-Fi can add songs from their phones: Android with this app, or any phone (iPhone too) in the browser by scanning the QR code.")
                    Spacer(Modifier.height(16.dp))
                    if (n.paired) PillBtn("Start the party", Modifier.fillMaxWidth(), primary = true, icon = Icons.Filled.Celebration) { m.send("party", mapOf("on" to 1)) }
                    else Note("Only a paired phone can start the party.")
                }
            }
        } else {
            item {
                val link = m.tv!!.base
                val qr = remember(link) { qrBitmap(link).asImageBitmap() }
                Row(
                    Modifier.padding(20.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(T.p.panel).border(1.dp, T.p.accent, RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    androidx.compose.foundation.Image(qr, "QR code friends scan to join", Modifier.size(112.dp).clip(RoundedCornerShape(12.dp)))
                    Column(Modifier.padding(start = 16.dp)) {
                        Text("FRIENDS SCAN TO JOIN", color = T.p.muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text(link.removePrefix("http://"), color = T.p.accent2, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                        Note("Opens in any phone's browser, iPhone included.", Modifier.padding(top = 6.dp))
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Field(name, { name = it }, "Your name (shown on songs you add)", onDone = { m.saveName(name) })
                    if (n.guests.isNotEmpty()) {
                        Text("${n.guests.size} connected", color = T.p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
                        val colors = listOf(T.p.accent, T.p.accent2, Color(0xFFFFD166), Color(0xFF39F2A0), Color(0xFFB94CFF))
                        Row { n.guests.take(6).forEachIndexed { i, g -> Avatar(g, colors[i % colors.size]) } }
                    }
                    Spacer(Modifier.height(14.dp))
                    Field(query, { query = it }, "Search for a song to add", icon = Icons.Filled.Search)
                }
            }
            items(results, key = { "r" + it.id }) { s ->
                TrackRow(m, s.title, s.artist, s.art, onClick = {}) {
                    SmallAction(if (s.id in added) Icons.Filled.Check else Icons.Filled.Add, "Add to queue") {
                        if (name != m.name) m.saveName(name)
                        m.send("queue/add", mapOf("ids" to s.id, "name" to m.name.ifBlank { null })) { r -> if (r.optBoolean("ok")) added = added + s.id }
                    }
                }
            }
            item { Section("Up next") }
            if (n.upNext.isEmpty()) item { Note("Nothing queued yet.", Modifier.padding(horizontal = 20.dp)) }
            items(n.upNext, key = { "pq" + it.index }) { q -> QueueRow(m, q) }
            if (n.paired) item {
                PillBtn("End the party", Modifier.padding(20.dp).fillMaxWidth()) { m.send("party", mapOf("on" to 0)) }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

fun qrBitmap(text: String, size: Int = 360): android.graphics.Bitmap {
    val mtx = com.google.zxing.qrcode.QRCodeWriter().encode(text, com.google.zxing.BarcodeFormat.QR_CODE, size, size)
    val px = IntArray(size * size) { i -> if (mtx[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return android.graphics.Bitmap.createBitmap(px, size, size, android.graphics.Bitmap.Config.ARGB_8888)
}

// ------------------------------------------------------------------------------------ TVs

@Composable
fun TvsScreen(m: RemoteModel) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<List<TvDevice>>(emptyList()) }
    var adding by remember { mutableStateOf(false) }
    var volKeys by remember { mutableStateOf(m.store.volumeKeys) }
    fun scan() {
        if (scanning) return
        scanning = true
        scope.launch { found = Discovery.scan(ctx); scanning = false }
    }
    LaunchedEffect(Unit) { scan() }
    val saved = m.tvs
    val newOnes = found.filter { f -> saved.none { it.key == f.key } }

    LazyColumn(Modifier.fillMaxSize().imePadding()) {
        item {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp)) {
                Title("Your TVs")
                Note(if (scanning) "Looking for Matazonic on your Wi-Fi…" else "Matazonic TVs on this Wi-Fi show up here.")
            }
        }
        items(saved, key = { "s" + it.key }) { tv ->
            val current = tv.key == m.tv?.key
            TvCard(tv.name, when {
                current && m.connected && tv.token != null -> "Connected · paired"
                current && m.connected -> "Connected · not paired"
                current -> "Can't reach it right now"
                tv.token != null -> "Paired before · tap to switch"
                else -> "Tap to switch"
            }, current, onClick = { if (!current) m.select(tv) }, onForget = { m.forget(tv) })
            if (current && tv.token == null && m.connected) PairCard(m)
        }
        items(newOnes, key = { "n" + it.key }) { tv ->
            TvCard(tv.name, "New · tap to connect", false, onClick = { m.select(tv) }, onForget = null)
        }
        item {
            Row(Modifier.padding(20.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillBtn(if (scanning) "Searching…" else "Search again", Modifier.weight(1f), icon = Icons.Filled.Wifi) { scan() }
                PillBtn("Add by address", Modifier.weight(1f)) { adding = true }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.p.panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Phone volume buttons", color = T.p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Note("Turn the TV up and down while this app is open")
                }
                Switch(volKeys, { volKeys = it; m.store.volumeKeys = it }, colors = SwitchDefaults.colors(checkedTrackColor = T.p.accent, checkedThumbColor = T.p.onAccent))
            }
        }
        item {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var notify by remember { mutableStateOf(m.store.notifyControls) }
            val ask = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { ok ->
                notify = ok; m.store.notifyControls = ok
            }
            Row(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.p.panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Controls in notifications", color = T.p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Note("Play, pause and skip from the notification shade and lock screen while the TV is playing. There's also a home-screen widget: long-press your home screen › Widgets › Matazonic Remote.")
                }
                Switch(notify, { on ->
                    if (on && android.os.Build.VERSION.SDK_INT >= 33 && androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                        ask.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else { notify = on; m.store.notifyControls = on }
                }, colors = SwitchDefaults.colors(checkedTrackColor = T.p.accent, checkedThumbColor = T.p.onAccent))
            }
        }
        item {
            Note("No TV showing? Check the phone is on the same Wi-Fi and the TV has Settings → Phone remote switched on. You can also scan the TV's Web remote QR code.", Modifier.padding(20.dp))
        }
    }
    if (adding) AddDialog(onDismiss = { adding = false }) { host ->
        adding = false
        val h = host.trim().removePrefix("http://").removeSuffix("/")
        val port = h.substringAfter(":", "8484").toIntOrNull() ?: 8484
        m.openLink(h.substringBefore(":"), port)
    }
}

@Composable
private fun TvCard(name: String, sub: String, current: Boolean, onClick: () -> Unit, onForget: (() -> Unit)?) {
    Press(onClick, Modifier.padding(horizontal = 20.dp, vertical = 5.dp).fillMaxWidth(), RoundedCornerShape(16.dp), if (current) T.p.panelHi else T.p.panel, if (current) T.p.accent else null) {
        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(T.p.bg), contentAlignment = Alignment.Center) { IconView(Icons.Filled.Tv, if (current) T.p.accent else T.p.muted, 24.dp) }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(name, color = T.p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(sub, color = T.p.muted, fontSize = 12.sp)
            }
            if (onForget != null) Press(onForget, Modifier.size(40.dp), CircleShape, Color.Transparent, label = "Forget $name") { IconView(Icons.Filled.Close, T.p.muted, 18.dp) }
        }
    }
}

@Composable
private fun PairCard(m: RemoteModel) {
    var code by remember { mutableStateOf("") }
    val fr = remember { FocusRequester() }
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(T.p.panel).border(1.dp, T.p.accent, RoundedCornerShape(16.dp)).padding(16.dp)) {
        if (m.pairId == null) {
            Text("Pair this phone", color = T.p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Note("Pairing lets this phone use the D-pad, volume and your library. The TV will show a code.", Modifier.padding(vertical = 8.dp))
            PillBtn("Show code on TV", Modifier.fillMaxWidth(), primary = true) { m.startPair() }
        } else {
            Text("Type the code showing on the TV", color = T.p.ink, fontSize = 15.sp)
            Box(Modifier.padding(top = 12.dp)) {
                BasicTextField(
                    code, { v -> code = v.filter(Char::isDigit).take(4); if (code.length == 4) { m.finishPair(code); code = "" } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.focusRequester(fr).size(1.dp), textStyle = TextStyle(color = Color.Transparent),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    (0 until 4).forEach { i ->
                        val ch = code.getOrNull(i)?.toString() ?: ""
                        Press({ runCatching { fr.requestFocus() } }, Modifier.weight(1f).height(58.dp), RoundedCornerShape(12.dp), T.p.panelHi, if (i == code.length) T.p.accent else T.p.accent2) {
                            Text(ch.ifBlank { "_" }, color = if (ch.isBlank()) T.p.muted else T.p.accent2, fontSize = 26.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
            m.pairError?.let { Text(it, color = T.p.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp)) }
            LaunchedEffect(m.pairId) { delay(200); runCatching { fr.requestFocus() } }
        }
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = T.p.panel,
        title = { Text("Add a TV by address", color = T.p.ink, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Note("The address is under Settings → Phone remote on the TV, for example 192.168.1.20:8484", Modifier.padding(bottom = 12.dp))
                Field(text, { text = it }, "192.168.1.20:8484", onDone = { if (text.isNotBlank()) onAdd(text) })
            }
        },
        confirmButton = { TextButton({ if (text.isNotBlank()) onAdd(text) }) { Text("Connect", color = T.p.accent, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel", color = T.p.muted) } },
    )
}
