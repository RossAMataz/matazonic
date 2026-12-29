package com.matazonic.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class Tab { Home, Search, Library, Playlists, Books }

/** Survives trips to album pages, so coming back lands where you left off. */
class HomeState {
    var tab by mutableStateOf(Tab.Home)
    var recent by mutableStateOf<List<Album>>(emptyList())
    /** Album rows by row id (see HomeRows): title and albums. */
    var rows by mutableStateOf<Map<String, Pair<String, List<Album>>>>(emptyMap())
    var topAlbums by mutableStateOf<List<Album>>(emptyList())
    var topSongs by mutableStateOf<List<Song>>(emptyList())
    var playlists by mutableStateOf<List<Playlist>>(emptyList())
    var libraries by mutableStateOf<List<Library>>(emptyList())
    var mixes by mutableStateOf<List<Genre>>(emptyList())
    var radio by mutableStateOf<List<RadioStation>>(emptyList())
    var because by mutableStateOf<Pair<String, List<Album>>?>(null)
    var collections by mutableStateOf<Map<String, List<Album>>>(emptyMap())
    var openCollection by mutableStateOf<String?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var loadedFor by mutableStateOf<Set<String>?>(null)
    var lastFocused by mutableStateOf<String?>(null)
    val list = LazyListState()
    val rowStates = mutableStateMapOf<String, LazyListState>()
    val grid = LazyGridState()
    val collectionGrid = LazyGridState()
    val search = SearchState()
    val browse = BrowseState()
}

private const val RAIL_COLLAPSED = 84
private const val RAIL_OPEN = 230

private val mixColours = listOf(
    "#ff8a3d" to "#7b2d26", "#8de0ff" to "#1b263b", "#b94cff" to "#ff6ad5", "#2ec4f1" to "#3a1c71",
    "#2d6a4f" to "#95d5b2", "#f72585" to "#3a0ca3", "#ffd166" to "#ef476f", "#06d6a0" to "#118ab2",
).map { (a, b) -> Brush.linearGradient(listOf(Color(android.graphics.Color.parseColor(a)), Color(android.graphics.Color.parseColor(b)))) }

@Composable
fun HomeScreen(
    api: Subsonic, prefs: Prefs, state: HomeState,
    onAlbum: (String) -> Unit, onPlaylist: (String) -> Unit, onArtist: (String) -> Unit,
    onNowPlaying: () -> Unit, onSettings: () -> Unit, onWrapped: () -> Unit = {},
) {
    var selected by remember { mutableStateOf(prefs.selectedLibraries) }
    var picker by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    val music = remember(api) { Music(api) { prefs.selectedLibraries } }
    val restore = remember { FocusRequester() }
    val firstContent = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext

    LaunchedEffect(selected, reload) {
        if (state.loadedFor == selected && state.rows.isNotEmpty()) return@LaunchedEffect
        state.loading = true; state.error = null
        // Some TV boxes' Wi-Fi blips as the app opens: try a few times before showing an error.
        var attempt = 0
        while (true) {
            try { api.ping(); break } catch (e: Exception) {
                if (++attempt >= 5) break
                delay(2500)
            }
        }
        api.preferHome()
        try {
            if (state.libraries.isEmpty()) state.libraries = api.libraries()
            coroutineScope {
                val pl = async { runCatching { api.playlists() }.getOrDefault(emptyList()) }
                val top = async { if (api.allowed.isNotEmpty()) emptyList() else runCatching { api.topSongs(5) }.getOrDefault(emptyList()) }
                val genres = async { runCatching { api.genres() }.getOrDefault(emptyList()) }
                val radio = async { runCatching { api.radioStations() }.getOrDefault(emptyList()) }
                val recent = async { runCatching { music.albums("recent", 20) }.getOrDefault(emptyList()) }
                val frequent = async { runCatching { music.albums("frequent", 60) }.getOrDefault(emptyList()) }
                val newest = async { runCatching { music.albums("newest", 30) }.getOrDefault(emptyList()) }
                val starred = async { runCatching { music.albums("starred", 60) }.getOrDefault(emptyList()) }
                val random = async { runCatching { music.albums("random", 40) }.getOrDefault(emptyList()) }
                // For "On this day": albums added on today's date in earlier years.
                val history = async { runCatching { api.albumList("newest", 500, null) }.getOrDefault(emptyList()) }
                val month = Calendar.getInstance().get(Calendar.MONTH)
                val xmas = if (month == Calendar.DECEMBER) async {
                    runCatching { api.albumList("byGenre", 40, null, 0, listOf("genre" to "Christmas")) }.getOrDefault(emptyList()).shuffled()
                } else null

                val freq = frequent.await()
                val star = starred.await()
                state.recent = recent.await()
                val iso0 = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                val cutoff0 = iso0.format(Date(System.currentTimeMillis() - 60L * 24 * 3600 * 1000))
                val today0 = SimpleDateFormat("MM-dd", Locale.US).format(Date())
                val year0 = Calendar.getInstance().get(Calendar.YEAR).toString()
                val hist = history.await()
                state.rows = listOfNotNull(
                    xmas?.await()?.let { "christmas" to ("Christmas" to it) },
                    "newest" to ("Recently added" to newest.await()),
                    "favourites" to ("Favourite albums" to star),
                    "mostPlayed" to ("Most played" to freq),
                    "discover" to ("Discover" to random.await()),
                    "rediscover" to ("Rediscover" to (star + freq).distinctBy { it.id }.filter { it.played.isNotBlank() && it.played < cutoff0 }.sortedBy { it.played }),
                    "onThisDay" to ("On this day" to hist.filter { it.created.length >= 10 && it.created.substring(5, 10) == today0 && !it.created.startsWith(year0) }),
                ).filter { it.second.second.isNotEmpty() }.toMap()
                state.topAlbums = freq.filter { it.playCount > 0 }.take(5)
                state.topSongs = top.await()
                state.playlists = pl.await()
                state.mixes = genres.await().sortedByDescending { it.albumCount }.take(8)
                state.radio = radio.await()

                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
                val cutoff = iso.format(Date(System.currentTimeMillis() - 60L * 24 * 3600 * 1000))
                val today = SimpleDateFormat("MM-dd", Locale.US).format(Date())
                val thisYear = Calendar.getInstance().get(Calendar.YEAR).toString()
                state.collections = mapOf(
                    "Favourite albums" to star,
                    "Most played" to freq,
                    "Rediscover" to (star + freq).distinctBy { it.id }.filter { it.played.isNotBlank() && it.played < cutoff }.sortedBy { it.played },
                    "On this day" to hist.filter { it.created.length >= 10 && it.created.substring(5, 10) == today && !it.created.startsWith(thisYear) },
                )
            }
            if (state.rows.isEmpty() && state.recent.isEmpty()) throw SubsonicException("Couldn't load your music. Check the server is on.")
            scope.launch { TvChannel.update(appCtx, api, (state.recent + state.rows["favourites"]?.second.orEmpty()).distinctBy { it.id }) }
            state.loadedFor = selected
            // Warm the artwork cache in the background, a few at a time, so scrolling later is instant.
            val ctxApp = appCtx
            scope.launch {
                delay(4000)
                val urls = (state.recent + state.rows.values.flatMap { it.second } + state.topAlbums + state.collections.values.flatten())
                    .distinctBy { it.id }.mapNotNull { api.coverUrl(it.coverArt, 300) } +
                    state.collections.values.mapNotNull { api.coverUrl(it.firstOrNull()?.coverArt, 150) }
                val loader = coil.Coil.imageLoader(ctxApp)
                val gate = kotlinx.coroutines.sync.Semaphore(6)
                urls.forEach { u ->
                    launch {
                        gate.acquire()
                        try {
                            loader.execute(
                                coil.request.ImageRequest.Builder(ctxApp).data(u)
                                    .memoryCachePolicy(coil.request.CachePolicy.DISABLED).build()
                            )
                        } finally { gate.release() }
                    }
                }
            }
            // "Because you played…": more like the last album you played.
            state.recent.firstOrNull()?.let { seed ->
                scope.launch {
                    val byArtist = if (seed.artistId.isNotBlank()) runCatching { api.artist(seed.artistId).second }.getOrDefault(emptyList()) else emptyList()
                    val byGenre = if (seed.genre.isNotBlank()) runCatching {
                        api.albumList("byGenre", 60, null, 0, listOf("genre" to seed.genre))
                    }.getOrDefault(emptyList()).shuffled().take(14) else emptyList()
                    val list = (byArtist + byGenre).filter { it.id != seed.id }.distinctBy { it.id }
                    if (list.isNotEmpty()) state.because = seed.name to list.take(18)
                }
            }
        } catch (e: Exception) {
            state.error = e.message ?: "Couldn't reach Navidrome"
        } finally {
            state.loading = false
        }
    }
    LaunchedEffect(state.rows, state.tab, state.openCollection) {
        delay(150)
        if (state.tab != Tab.Home) return@LaunchedEffect
        if (runCatching { restore.requestFocus() }.isFailure) runCatching { firstContent.requestFocus() }
    }
    BackHandler(enabled = state.openCollection != null) { state.openCollection = null }

    val libLabel = when {
        selected.isEmpty() -> "All libraries"
        selected.size == 1 -> state.libraries.firstOrNull { it.id in selected }?.name ?: "1 library"
        else -> "${selected.size} libraries"
    }
    fun mark(id: String) = if (state.lastFocused == id) restore else null

    Box(Modifier.fillMaxSize()) {
        // Content sits to the right of the collapsed menu; the open menu slides over it.
        Column(Modifier.fillMaxSize().padding(start = RAIL_COLLAPSED.dp)) {
          Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.tab == Tab.Library -> BrowsePane(api, state.browse, onAlbum, onArtist)
                state.tab == Tab.Books -> AudiobooksPane(prefs, firstContent, onNowPlaying)
                state.tab == Tab.Search -> SearchPane(api, state.search, onAlbum, onArtist, onPlaylist, state.playlists, onNowPlaying)
                state.loading && state.rows.isEmpty() -> Centered("Loading your music…")
                state.error != null && state.rows.isEmpty() -> Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                    Text(state.error ?: "", color = Pink, fontSize = 20.sp)
                    Spacer(Modifier.height(16.dp))
                    Pill("Try again", focusRequester = firstContent) { state.loadedFor = null; reload++ }
                }
                state.tab == Tab.Playlists -> PlaylistGrid(api, state, ::mark, onPlaylist, onNowPlaying)
                state.openCollection != null -> CollectionGrid(api, state, ::mark, firstContent, onAlbum)
                else -> HomeFeed(api, prefs, state, music, ::mark, firstContent, onAlbum, onNowPlaying)
            }
          }
          MiniPlayer(onNowPlaying)
        }
        SideMenu(
            state, prefs.user, libLabel,
            onNowPlaying = onNowPlaying, onSettings = onSettings, onLibraries = { picker = true },
            onWrapped = if (api.allowed.isEmpty()) onWrapped else null,
            books = Abs.connected(prefs) && Abs.version >= 0,
        )
    }

    if (picker) LibraryPicker(state.libraries, selected, onDismiss = { picker = false }) { new ->
        prefs.selectedLibraries = new
        selected = new
        picker = false
    }
}

// ---------------------------------------------------------------- Side menu

@Composable
private fun SideMenu(
    state: HomeState, user: String, libLabel: String,
    onNowPlaying: () -> Unit, onSettings: () -> Unit, onLibraries: () -> Unit, onWrapped: (() -> Unit)? = null, books: Boolean = false,
) {
    var open by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (open) RAIL_OPEN.dp else RAIL_COLLAPSED.dp, label = "rail")
    Column(
        Modifier.width(width).fillMaxHeight()
            .background(if (open) Bg.copy(alpha = 0.97f) else Bg.copy(alpha = 0.6f))
            .onFocusChanged { open = it.hasFocus }
            .padding(horizontal = 14.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.height(40.dp).padding(start = 6.dp), contentAlignment = Alignment.CenterStart) {
            if (open) Wordmark(20) else Text("M", style = androidx.compose.ui.text.TextStyle(brush = ThemeState.current.wordmark, fontSize = 26.sp, fontWeight = FontWeight.Black))
        }
        Spacer(Modifier.height(10.dp))
        MenuEntry(Icons.Filled.Home, "Home", state.tab == Tab.Home && state.openCollection == null, open) { state.tab = Tab.Home; state.openCollection = null }
        MenuEntry(Icons.Filled.Search, "Search", state.tab == Tab.Search, open) { state.tab = Tab.Search }
        MenuEntry(Icons.Filled.List, "Library", state.tab == Tab.Library, open) { state.tab = Tab.Library }
        MenuEntry(Icons.Filled.Star, "Playlists", state.tab == Tab.Playlists, open) { state.tab = Tab.Playlists }
        if (books) MenuEntry(Icons.Filled.Person, "Audiobooks", state.tab == Tab.Books, open) { state.tab = Tab.Books }
        if (PlayerConn.hasMedia) MenuEntry(Icons.Filled.PlayArrow, "Now playing", false, open, onClick = onNowPlaying)
        if (onWrapped != null) MenuEntry(Icons.Filled.Favorite, "Your ${Calendar.getInstance().get(Calendar.YEAR)}", false, open, onClick = onWrapped)
        MenuEntry(Icons.Filled.Settings, "Settings", false, open, onClick = onSettings)
        if (Updater.available) MenuEntry(Icons.Filled.Refresh, "Update v${Updater.latest?.version}", false, open, highlight = true, onClick = onSettings)
        Spacer(Modifier.weight(1f))
        // Profile and library choice
        Focusable(onLibraries, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), focusScale = 1.03f,
            background = { if (it) PanelHi else Color.Transparent }) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(PanelHi), contentAlignment = Alignment.Center) {
                    Text(user.take(1).uppercase(), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                if (open) Column(Modifier.padding(start = 10.dp)) {
                    Text(user, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(libLabel, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MenuEntry(icon: ImageVector, label: String, active: Boolean, open: Boolean, highlight: Boolean = false, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.fillMaxWidth(), RoundedCornerShape(12.dp), focusScale = 1.03f,
        background = { f -> when { f -> Pink; active -> PanelHi; highlight -> Panel; else -> Color.Transparent } },
    ) { f ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, label, Modifier.size(24.dp), tint = when { f -> OnAccent; active || highlight -> Cyan; else -> Muted })
            if (open) Text(
                label, Modifier.padding(start = 14.dp), color = if (f) OnAccent else Ink,
                fontSize = 17.sp, fontWeight = if (active || f) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------- Home feed

@Composable
private fun HomeFeed(
    api: Subsonic, prefs: Prefs, state: HomeState, music: Music, mark: (String) -> FocusRequester?, firstContent: FocusRequester,
    onAlbum: (String) -> Unit, onNowPlaying: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when { hour < 12 -> "Good morning"; hour < 18 -> "Good afternoon"; else -> "Good evening" }
    val name = prefs.user.replaceFirstChar { it.uppercase() }
    val layout = remember(HomeRows.version, prefs.profileId) { HomeRows.load(prefs) }

    LazyColumn(state = state.list, contentPadding = PaddingValues(top = 30.dp, bottom = 60.dp)) {
        item(key = "greeting") {
            Text("$greeting, $name", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.dp, bottom = 12.dp))
        }
        layout.filter { it.shown }.forEach { row ->
            when (row.id) {
                "top" -> {
                item(key = "top") {
                    Row(Modifier.padding(horizontal = 40.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ContinueCard(api, Modifier.width(400.dp), if (PlayerConn.hasMedia || Handoff.found != null) firstContent else null, onNowPlaying)
                        // Quick tiles
                        val tiles = listOf("Favourite albums", "Most played", "Rediscover", "On this day")
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            tiles.chunked(2).forEach { pair ->
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    pair.forEach { t ->
                                        val albums = state.collections[t].orEmpty()
                                        val first = !PlayerConn.hasMedia && Handoff.found == null && t == tiles[0]
                                        Focusable(
                                            { state.openCollection = t; state.lastFocused = "q$t" },
                                            Modifier.weight(1f).height(60.dp),
                                            RoundedCornerShape(10.dp), mark("q$t") ?: if (first) firstContent else null, focusScale = 1.04f,
                                            background = { if (it) PanelHi else Panel.copy(alpha = 0.7f) },
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                AsyncImage(api.coverUrl(albums.firstOrNull()?.coverArt, 150), null, Modifier.size(60.dp).background(PanelHi), contentScale = ContentScale.Crop)
                                                Column(Modifier.padding(horizontal = 12.dp)) {
                                                    Text(t, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    Text(if (albums.isEmpty()) "Nothing yet" else "${albums.size} albums", color = Muted, fontSize = 12.sp)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                }
                "mixes" -> {
                if (state.mixes.isNotEmpty()) item(key = "mixes") {
                    RowTitle("Your mixes")
                    LazyRow(
                        state = state.rowStates.getOrPut("mixes") { LazyListState() },
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
                    ) {
                        itemsIndexed(state.mixes, key = { _, g -> "m" + g.name }) { i, g ->
                            Column(Modifier.width(150.dp)) {
                                Focusable(
                                    {
                                        state.lastFocused = "m" + g.name
                                        PlayerConn.toast = "Starting ${g.name} mix…"
                                        scope.launch {
                                            runCatching { api.randomSongs(60, null, g.name) }
                                                .onSuccess { if (it.isNotEmpty()) { PlayerConn.play(api, it); onNowPlaying() } else PlayerConn.toast = "No songs in ${g.name}" }
                                                .onFailure { PlayerConn.toast = "Couldn't start mix: ${it.message}" }
                                        }
                                    },
                                    Modifier.size(150.dp), RoundedCornerShape(12.dp), mark("m" + g.name), focusScale = 1.08f,
                                    background = { Color.Transparent },
                                ) {
                                    androidx.compose.foundation.Image(
                                        androidx.compose.ui.res.painterResource(MixArt.forGenre(g.name)), "${g.name} mix",
                                        Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                                    )
                                    Text("MIX", Modifier.align(Alignment.TopEnd).padding(10.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    Text(g.name, Modifier.align(Alignment.BottomStart).padding(10.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Text("${g.albumCount} albums", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
                            }
                        }
                    }
                }
                }
                "decades" -> {
                item(key = "decades") {
                    RowTitle("Decades")
                    val decades = listOf(1960, 1970, 1980, 1990, 2000, 2010, 2020)
                    LazyRow(
                        state = state.rowStates.getOrPut("decades") { LazyListState() },
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
                    ) {
                        itemsIndexed(decades, key = { _, d -> "d$d" }) { i, d ->
                            val title = "The ${d.toString().takeLast(2)}s"
                            Focusable(
                                {
                                    state.lastFocused = "d$d"
                                    val cached = state.collections[title]
                                    if (cached != null) { state.openCollection = title; return@Focusable }
                                    PlayerConn.toast = "Finding albums from the ${d.toString().takeLast(2)}s…"
                                    scope.launch {
                                        runCatching { music.albumsBetween(d, d + 9, 80) }
                                            .onSuccess { state.collections = state.collections + (title to it); state.openCollection = title }
                                            .onFailure { PlayerConn.toast = "Couldn't load: ${it.message}" }
                                    }
                                },
                                Modifier.width(150.dp).height(84.dp), RoundedCornerShape(12.dp), mark("d$d"), focusScale = 1.08f,
                                background = { Color.Transparent },
                            ) {
                                Box(Modifier.fillMaxSize().background(mixColours[(i + 3) % mixColours.size]))
                                Text(title, Modifier.align(Alignment.Center), color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black)
                            }
                        }
                    }
                }
                }
                "radio" -> {
                if (state.radio.isNotEmpty()) item(key = "radio") {
                    RowTitle("Radio")
                    LazyRow(
                        state = state.rowStates.getOrPut("radio") { LazyListState() },
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
                    ) {
                        itemsIndexed(state.radio, key = { _, r -> "radio" + r.id }) { i, r ->
                            Focusable(
                                { state.lastFocused = "radio" + r.id; PlayerConn.playRadio(api, r, onNowPlaying) },
                                Modifier.width(190.dp).height(84.dp), RoundedCornerShape(12.dp), mark("radio" + r.id), focusScale = 1.08f,
                                background = { Color.Transparent },
                            ) {
                                Box(Modifier.fillMaxSize().background(mixColours[(i + 5) % mixColours.size]))
                                Text("● LIVE", Modifier.align(Alignment.TopEnd).padding(8.dp), color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(r.name, Modifier.align(Alignment.BottomStart).padding(10.dp), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                }
                "because" -> {
                state.because?.let { (seed, albums) ->
                    item(key = "because") {
                        RowTitle("Because you played $seed")
                        AlbumRow(api, state, "because", albums, mark, onAlbum)
                    }
                }
                }
                "recent" -> {
                if (state.recent.isNotEmpty()) item(key = "recent") {
                    RowTitle("Recently played")
                    LazyRow(
                        state = state.rowStates.getOrPut("recent") { LazyListState() },
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
                    ) {
                        items(state.recent, key = { "r" + it.id }) { a ->
                            ArtTile(api, a.coverArt, a.name, 120.dp, mark("r" + a.id), onFocus = { state.lastFocused = "r" + a.id }, onLongClick = { AlbumHold.open(a) }) { onAlbum(a.id) }
                        }
                    }
                }
                }
                "tops" -> {
                if (state.topSongs.isNotEmpty() || state.topAlbums.isNotEmpty()) item(key = "tops") {
                    Row(Modifier.padding(horizontal = 40.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Top tracks", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                            if (state.topSongs.isEmpty()) Text("Play some music and your top tracks appear here", color = Muted, fontSize = 14.sp)
                            state.topSongs.forEachIndexed { i, s ->
                                TopRow(i + 1, api.coverUrl(s.coverArt, 120), s.title, s.artist, mark("t" + s.id), onFocus = { state.lastFocused = "t" + s.id }) {
                                    PlayerConn.play(api, state.topSongs, i); onNowPlaying()
                                }
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Top albums", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
                            state.topAlbums.forEachIndexed { i, a ->
                                TopRow(i + 1, api.coverUrl(a.coverArt, 120), a.name, "${a.artist} · ${a.playCount} plays", mark("ta" + a.id), onFocus = { state.lastFocused = "ta" + a.id }, onLongClick = { AlbumHold.open(a) }) {
                                    onAlbum(a.id)
                                }
                            }
                        }
                    }
                }
                }
                "books" -> if (Abs.connected(prefs)) item(key = "books") { BooksHomeRow(prefs, mark) { state.lastFocused = it } }
                else -> state.rows[row.id]?.let { (title, albums) ->
                    item(key = row.id) {
                        RowTitle(title)
                        AlbumRow(api, state, row.id, albums, mark, onAlbum)
                    }
                }
            }
        }
    }
}

/** Big "carry on" card for whatever is in the queue. */
@Composable
private fun ContinueCard(api: Subsonic, modifier: Modifier, focus: FocusRequester?, onNowPlaying: () -> Unit) {
    // Something newer from the phone comes first. What was on here is still under Now playing.
    Handoff.found?.let { q ->
        val s = q.songs[q.index]
        Focusable({ Handoff.take(api); onNowPlaying() }, modifier.height(130.dp), RoundedCornerShape(16.dp), focus, focusScale = 1.03f, background = { if (it) PanelHi else Panel.copy(alpha = 0.8f) }) { f ->
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(api.coverUrl(s.coverArt, 300), null, Modifier.size(106.dp).clip(RoundedCornerShape(12.dp)).background(PanelHi), contentScale = ContentScale.Crop)
                Column(Modifier.padding(start = 16.dp)) {
                    Text("CARRY ON FROM ${Handoff.place(q)}", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp, maxLines = 1)
                    Text(s.title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    Text(s.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("Press OK to play from ${q.position / 60000}:${"%02d".format(q.position / 1000 % 60)}", color = if (f) Ink else Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        return
    }
    if (!PlayerConn.hasMedia) {
        Column(modifier.height(130.dp).background(Panel.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(18.dp), verticalArrangement = Arrangement.Center) {
            Text("CONTINUE LISTENING", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Text("Nothing playing yet. Pick a mix or an album to start.", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
        }
        return
    }
    val frac = if (PlayerConn.shownDuration > 0) (PlayerConn.shownPosition.toFloat() / PlayerConn.shownDuration).coerceIn(0f, 1f) else 0f
    Focusable(
        { if (!PlayerConn.playingNow) PlayerConn.togglePlay(); onNowPlaying() },
        modifier.height(130.dp), RoundedCornerShape(16.dp), focus, focusScale = 1.03f,
        background = { if (it) PanelHi else Panel.copy(alpha = 0.8f) },
    ) { f ->
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(PlayerConn.artUri, null, Modifier.size(106.dp).clip(RoundedCornerShape(12.dp)).background(PanelHi), contentScale = ContentScale.Crop)
            Column(Modifier.padding(start = 16.dp)) {
                Text("CONTINUE LISTENING", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Text(PlayerConn.title, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Text(PlayerConn.artist, color = Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box(Modifier.padding(top = 10.dp).width(200.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Ink.copy(alpha = 0.2f))) {
                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (f) Pink else Ink))
                }
                Text(if (PlayerConn.playingNow) "Playing · open player" else "Paused · press OK to resume", color = if (f) Ink else Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun AlbumRow(api: Subsonic, state: HomeState, key: String, albums: List<Album>, mark: (String) -> FocusRequester?, onAlbum: (String) -> Unit) {
    LazyRow(
        state = state.rowStates.getOrPut(key) { LazyListState() },
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp),
    ) {
        items(albums, key = { key + it.id }) { a ->
            AlbumCard(api, a, mark(key + a.id), onFocus = { state.lastFocused = key + a.id }) { onAlbum(a.id) }
        }
    }
}

@Composable
private fun CollectionGrid(api: Subsonic, state: HomeState, mark: (String) -> FocusRequester?, firstContent: FocusRequester, onAlbum: (String) -> Unit) {
    val title = state.openCollection ?: return
    val albums = state.collections[title].orEmpty()
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 40.dp, top = 30.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(16.dp))
            Text("${albums.size} albums", color = Muted, fontSize = 16.sp)
        }
        if (albums.isEmpty()) {
            Centered(
                when (title) {
                    "On this day" -> "No albums were added on this date in earlier years"
                    "Rediscover" -> "Nothing to rediscover yet: everything you love has been played recently"
                    in listOf("The 60s", "The 70s", "The 80s", "The 90s", "The 00s", "The 10s", "The 20s") -> "No albums from this decade (albums need a year tag)"
                    else -> "Nothing here yet"
                }
            )
            return
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(160.dp), state = state.collectionGrid,
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 16.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(albums, key = { "c" + it.id }) { a ->
                AlbumCard(api, a, mark("c" + a.id) ?: if (a.id == albums.first().id) firstContent else null, size = 160.dp, onFocus = { state.lastFocused = "c" + a.id }) { onAlbum(a.id) }
            }
        }
    }
}

@Composable
private fun RowTitle(text: String) {
    Text(text, color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 40.dp, top = 16.dp))
}

/** Artwork only, no text. */
@Composable
fun ArtTile(api: Subsonic, coverArt: String?, label: String, size: Dp, focus: FocusRequester?, onFocus: () -> Unit = {}, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.size(size).onFocusChanged { if (it.hasFocus) onFocus() },
        RoundedCornerShape(10.dp), focus, focusScale = 1.1f, background = { PanelHi }, onLongClick = onLongClick,
    ) {
        AsyncImage(api.coverUrl(coverArt, 300), label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun AlbumCard(api: Subsonic, a: Album, focus: FocusRequester?, size: Dp = 150.dp, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.width(size).onFocusChanged { if (it.hasFocus) onFocus() },
        focusRequester = focus, focusScale = 1.1f, background = { Color.Transparent },
        onLongClick = { AlbumHold.open(a) },
    ) { f ->
        Column {
            AsyncImage(
                model = api.coverUrl(a.coverArt, 300), contentDescription = a.name,
                modifier = Modifier.size(size).clip(RoundedCornerShape(10.dp)).background(PanelHi), contentScale = ContentScale.Crop,
            )
            Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                Text(a.name, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(a.artist, color = if (f) Cyan else Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun TopRow(rank: Int, art: String?, title: String, subtitle: String, focus: FocusRequester?, onFocus: () -> Unit, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) onFocus() },
        RoundedCornerShape(10.dp), focus, focusScale = 1.03f,
        background = { if (it) PanelHi else Panel.copy(alpha = 0.55f) }, onLongClick = onLongClick,
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$rank", color = Cyan, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(36.dp).padding(start = 6.dp))
            AsyncImage(art, null, Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(PanelHi), contentScale = ContentScale.Crop)
            Column(Modifier.padding(horizontal = 14.dp)) {
                Text(title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun PlaylistGrid(api: Subsonic, state: HomeState, mark: (String) -> FocusRequester?, onPlaylist: (String) -> Unit, onNowPlaying: () -> Unit) {
    val scope = rememberCoroutineScope()
    val smart = api.allowed.isEmpty()
    if (state.playlists.isEmpty() && !smart) { Centered("No playlists on your server yet"); return }
    Column(Modifier.fillMaxSize()) {
        Text("Playlists", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.dp, top = 30.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(4), state = state.grid,
            contentPadding = PaddingValues(start = 40.dp, end = 48.dp, top = 18.dp, bottom = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            if (smart) item(key = "smart", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                Column {
                    Text("Smart lists", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        itemsIndexed(SmartLists.all, key = { _, d -> "s" + d.name }) { i, d ->
                            Focusable(
                                {
                                    state.lastFocused = "s" + d.name
                                    PlayerConn.toast = "Building ${d.name}…"
                                    scope.launch {
                                        runCatching { d.load(api) }
                                            .onSuccess { if (it.isEmpty()) PlayerConn.toast = "Nothing in ${d.name} yet" else { PlayerConn.play(api, it); onNowPlaying() } }
                                            .onFailure { PlayerConn.toast = "Couldn't build ${d.name}: ${it.message}" }
                                    }
                                },
                                Modifier.width(190.dp).height(96.dp), RoundedCornerShape(12.dp), mark("s" + d.name), focusScale = 1.07f,
                                background = { Color.Transparent },
                            ) {
                                Box(Modifier.fillMaxSize().background(mixColours[(i + 2) % mixColours.size]))
                                Text("SMART", Modifier.align(Alignment.TopEnd).padding(8.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Column(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
                                    Text(d.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(d.blurb, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    if (state.playlists.isNotEmpty()) Text("Your playlists", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                }
            }
            items(state.playlists, key = { it.id }) { p ->
                Focusable(
                    { onPlaylist(p.id) }, Modifier.onFocusChanged { if (it.hasFocus) state.lastFocused = p.id },
                    focusRequester = mark(p.id), focusScale = 1.06f, background = { Color.Transparent },
                ) { f ->
                    Column {
                        AsyncImage(
                            api.coverUrl(p.coverArt, 500), p.name,
                            Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(10.dp)).background(PanelHi), contentScale = ContentScale.Crop,
                        )
                        Text(p.name, Modifier.padding(top = 8.dp, start = 4.dp), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${p.songCount} tracks", Modifier.padding(start = 4.dp, bottom = 6.dp), color = if (f) Cyan else Muted, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

/** Slim bar along the bottom with what's playing, on every home tab. */
@Composable
private fun MiniPlayer(onNowPlaying: () -> Unit) {
    if (!PlayerConn.hasMedia) return
    val frac = if (PlayerConn.shownDuration > 0) (PlayerConn.shownPosition.toFloat() / PlayerConn.shownDuration).coerceIn(0f, 1f) else 0f
    Column(Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.95f))) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Ink.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Pink))
        }
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Focusable(onNowPlaying, Modifier.weight(1f), RoundedCornerShape(10.dp), focusScale = 1.01f,
                background = { if (it) PanelHi else Color.Transparent }) {
                Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    AsyncImage(PlayerConn.artUri, null, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(PanelHi), contentScale = ContentScale.Crop)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(PlayerConn.title, color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(PlayerConn.artist, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            RoundButton(Glyph.Prev, size = 44.dp) { PlayerConn.previous() }
            Spacer(Modifier.width(8.dp))
            RoundButton(if (PlayerConn.playingNow) Glyph.Pause else Glyph.Play, size = 50.dp, primary = true) { PlayerConn.togglePlay() }
            Spacer(Modifier.width(8.dp))
            RoundButton(Glyph.Next, size = 44.dp) { PlayerConn.next() }
        }
    }
}
