package com.matazonic.tv

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class AbsLibrary(val id: String, val name: String, val podcasts: Boolean)
data class AbsItem(val id: String, val title: String, val author: String, val podcast: Boolean, val progress: Double = 0.0, val episodeId: String? = null, val episodeTitle: String? = null)
data class AbsEpisode(val id: String, val title: String, val duration: Double)

/** Audiobookshelf: audiobooks and podcasts, with listening position kept in sync with the server. */
object Abs {
    fun connected(prefs: Prefs) = prefs.absServer.isNotBlank() && prefs.absToken.isNotBlank()

    private val json = "application/json".toMediaType()
    private fun base(prefs: Prefs) = normalizeServer(prefs.absServer)

    private fun call(prefs: Prefs, path: String, body: JSONObject? = null): JSONObject {
        val req = Request.Builder().url(base(prefs) + path)
            .apply { if (body != null) post(body.toString().toRequestBody(json)) }.build()
        Subsonic.http.newCall(req).execute().use { r ->
            if (r.code == 401) throw SubsonicException("Audiobookshelf signed you out. Sign in again in Settings › Profiles & servers.")
            if (!r.isSuccessful) throw SubsonicException("Audiobookshelf said ${r.code}")
            val text = r.body?.string().orEmpty()
            return if (text.isBlank() || !text.trimStart().startsWith("{")) JSONObject() else JSONObject(text)
        }
    }

    /** Signs in and keeps only the session token, never the password. */
    suspend fun login(prefs: Prefs, server: String, user: String, password: String) = withContext(Dispatchers.IO) {
        val url = normalizeServer(server)
        val req = Request.Builder().url("$url/login").header("x-return-tokens", "true")
            .post(JSONObject().put("username", user).put("password", password).toString().toRequestBody(json)).build()
        val (token, refresh) = Subsonic.http.newCall(req).execute().use { r ->
            if (r.code == 401) throw SubsonicException("Wrong user name or password")
            if (!r.isSuccessful) throw SubsonicException("Audiobookshelf said ${r.code}")
            val u = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull()?.optJSONObject("user") ?: throw SubsonicException("That doesn't look like an Audiobookshelf server")
            BookAuth.passes(u) ?: throw SubsonicException("The server didn't send a sign-in pass")
        }
        prefs.absServer = url; prefs.absUser = user; prefs.saveBookPass(token, refresh)
    }

    fun signOut(prefs: Prefs) { BookAuth.signOut(prefs); version++ }

    var version by mutableStateOf(0)

    fun cover(prefs: Prefs, id: String): String = "${base(prefs)}/api/items/$id/cover?width=400"

    suspend fun libraries(prefs: Prefs): List<AbsLibrary> = withContext(Dispatchers.IO) {
        val a = call(prefs, "/api/libraries").optJSONArray("libraries") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it) }.map { AbsLibrary(it.getString("id"), it.optString("name"), it.optString("mediaType") == "podcast") }
    }

    private fun item(o: JSONObject, progress: Double = 0.0): AbsItem {
        val md = o.optJSONObject("media")?.optJSONObject("metadata") ?: JSONObject()
        val pod = o.optString("mediaType") == "podcast"
        val ep = o.optJSONObject("recentEpisode")
        return AbsItem(
            o.getString("id"), md.optString("title", "Untitled"), md.optString(if (pod) "author" else "authorName"), pod, progress,
            ep?.optString("id"), ep?.optString("title"),
        )
    }

    suspend fun items(prefs: Prefs, lib: AbsLibrary): List<AbsItem> = withContext(Dispatchers.IO) {
        val a = call(prefs, "/api/libraries/${lib.id}/items?limit=500&sort=media.metadata.title&minified=1").optJSONArray("results") ?: JSONArray()
        (0 until a.length()).map { item(a.getJSONObject(it)) }
    }

    /** Books and episodes you've started but not finished. */
    suspend fun inProgress(prefs: Prefs): List<AbsItem> = withContext(Dispatchers.IO) {
        val a = call(prefs, "/api/me/items-in-progress").optJSONArray("libraryItems") ?: JSONArray()
        val prog = call(prefs, "/api/me").optJSONArray("mediaProgress") ?: JSONArray()
        val byItem = (0 until prog.length()).map { prog.getJSONObject(it) }.associate { (it.optString("libraryItemId") + "|" + it.optString("episodeId")) to it.optDouble("progress", 0.0) }
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val it0 = item(o)
            it0.copy(progress = byItem[o.getString("id") + "|" + (it0.episodeId ?: "")] ?: byItem[o.getString("id") + "|"] ?: 0.0)
        }
    }

    suspend fun episodes(prefs: Prefs, id: String): List<AbsEpisode> = withContext(Dispatchers.IO) {
        val a = call(prefs, "/api/items/$id?expanded=1").optJSONObject("media")?.optJSONArray("episodes") ?: JSONArray()
        (0 until a.length()).map { a.getJSONObject(it) }
            .sortedByDescending { it.optLong("publishedAt") }
            .map { AbsEpisode(it.getString("id"), it.optString("title"), it.optJSONObject("audioFile")?.optDouble("duration") ?: it.optDouble("duration", 0.0)) }
    }

    // ---------------------------------------------------------------- playing and syncing

    private var session: String? = null
    private var starts: List<Double> = emptyList()
    private var syncJob: Job? = null
    private val scope = MainScope()

    /** Starts a play session on the server (which remembers where you got to) and plays it here. */
    fun play(prefs: Prefs, item: AbsItem, episodeId: String? = null, at: Double? = null, then: () -> Unit = {}) {
        PlayerConn.toast = "Opening ${item.title}…"
        scope.launch {
            runCatching {
                close(prefs)
                val path = "/api/items/${item.id}/play" + (episodeId?.let { "/$it" } ?: "")
                withContext(Dispatchers.IO) {
                    call(prefs, path, JSONObject()
                        .put("deviceInfo", JSONObject().put("clientName", "Matazonic").put("deviceName", RemoteApi.tvName()))
                        .put("forceDirectPlay", true).put("mediaPlayer", "exoplayer")
                        .put("supportedMimeTypes", JSONArray(listOf("audio/mpeg", "audio/mp4", "audio/aac", "audio/flac", "audio/ogg", "audio/opus", "audio/x-m4b", "audio/webm"))))
                }
            }.onSuccess { s ->
                val tracks = s.optJSONArray("audioTracks") ?: JSONArray()
                if (tracks.length() == 0) { PlayerConn.toast = "Nothing to play in ${item.title}"; return@onSuccess }
                session = s.optString("id")
                val title = s.optString("displayTitle", item.title)
                val author = s.optString("displayAuthor", item.author)
                val list = (0 until tracks.length()).map { tracks.getJSONObject(it) }
                starts = list.map { it.optDouble("startOffset", 0.0) }
                val art = Uri.parse(cover(prefs, item.id))
                val media = list.mapIndexed { i, t ->
                    val u = Uri.parse(base(prefs) + t.getString("contentUrl"))
                    MediaItem.Builder().setMediaId("abs:${item.id}:$i").setUri(u)
                        .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(u).build())
                        .setMediaMetadata(
                            MediaMetadata.Builder().setTitle(if (list.size > 1) t.optString("title", title) else title)
                                .setArtist(author).setAlbumTitle(title).setArtworkUri(art).build()
                        ).build()
                }
                // Resume where you left off, possibly part-way into a later file.
                val from = at ?: s.optDouble("currentTime", 0.0)
                val idx = starts.indexOfLast { it <= from }.coerceAtLeast(0)
                val offsetMs = ((from - starts[idx]) * 1000).toLong().coerceAtLeast(0)
                PlayerConn.playItems(media, idx, offsetMs)
                startSync(prefs)
                then()
            }.onFailure { PlayerConn.toast = "Couldn't open it: ${it.message}" }
        }
    }

    private fun currentTime(): Double? {
        val c = PlayerConn.controller ?: return null
        val id = c.currentMediaItem?.mediaId ?: return null
        if (!id.startsWith("abs:")) return null
        return (starts.getOrNull(c.currentMediaItemIndex) ?: 0.0) + c.currentPosition / 1000.0
    }

    private fun startSync(prefs: Prefs) {
        syncJob?.cancel()
        syncJob = scope.launch {
            var last = System.currentTimeMillis()
            while (isActive) {
                delay(15_000)
                val t = currentTime()
                if (t == null) { close(prefs); break }
                val now = System.currentTimeMillis()
                val listened = if (PlayerConn.playingNow) (now - last) / 1000.0 else 0.0
                last = now
                val sid = session ?: break
                withContext(Dispatchers.IO) { runCatching { call(prefs, "/api/session/$sid/sync", JSONObject().put("currentTime", t).put("timeListened", listened)) } }
            }
        }
    }

    /** Saves the final position and ends the session (when something else starts playing). */
    suspend fun close(prefs: Prefs) {
        val sid = session ?: return
        session = null
        syncJob?.cancel()
        val t = currentTime()
        withContext(Dispatchers.IO) {
            runCatching { call(prefs, "/api/session/$sid/close", t?.let { JSONObject().put("currentTime", it) } ?: JSONObject()) }
        }
    }
}

// ---------------------------------------------------------------- Settings

@Composable
fun AudiobookshelfSettings(prefs: Prefs) {
    var server by remember { mutableStateOf(prefs.absServer) }
    var user by remember { mutableStateOf(prefs.absUser) }
    var pass by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val connected = Abs.connected(prefs) && Abs.version >= 0
    val scope = rememberCoroutineScope()
    SettingsSection(
        "Audiobookshelf",
        if (connected) "Signed in as ${prefs.absUser} on ${prefs.absServer}. Audiobooks and podcasts show on the home screen and under Audiobooks in the menu, and your place is saved on the server."
        else "Add your Audiobookshelf server to listen to audiobooks and podcasts in Matazonic. Only a sign-in token is kept on this TV, never your password.",
    ) {
        if (connected) {
            Pill("Sign out of Audiobookshelf") { Abs.signOut(prefs); msg = "Signed out" }
        } else {
            SettingsField("Server address (e.g. 192.168.1.20:13378)", server) { server = it }
            SettingsField("User name", user) { user = it }
            androidx.compose.material3.OutlinedTextField(
                value = pass, onValueChange = { pass = it }, singleLine = true, label = { Text("Password") },
                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Pink, unfocusedBorderColor = PanelHi, focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
                    focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
                ),
                modifier = Modifier.width(420.dp),
            )
            Pill(if (busy) "Signing in…" else "Sign in") {
                if (busy) return@Pill
                if (server.isBlank() || user.isBlank()) { msg = "Fill in the server address and user name"; return@Pill }
                busy = true; msg = null
                scope.launch {
                    runCatching { Abs.login(prefs, server, user.trim(), pass) }
                        .onSuccess { pass = ""; msg = "Signed in"; Abs.version++ }
                        .onFailure { msg = "Couldn't sign in: ${it.message}" }
                    busy = false
                }
            }
        }
        msg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
    }
}

// ---------------------------------------------------------------- Home row and Audiobooks page

@Composable
fun BooksHomeRow(prefs: Prefs, mark: (String) -> FocusRequester?, onFocus: (String) -> Unit) {
    var list by remember { mutableStateOf<List<AbsItem>?>(null) }
    LaunchedEffect(Abs.version) { list = runCatching { Abs.inProgress(prefs) }.getOrNull() }
    val items = list ?: return
    if (items.isEmpty()) return
    Column {
        Text("Carry on listening", color = Ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 40.dp, top = 16.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 40.dp, vertical = 12.dp)) {
            items(items, key = { "book" + it.id + (it.episodeId ?: "") }) { b ->
                BookCard(prefs, b, mark("book" + b.id), { onFocus("book" + b.id) }) { Abs.play(prefs, b, b.episodeId) { PlayerConn.openPlayer?.invoke() } }
            }
        }
    }
}

@Composable
private fun BookCard(prefs: Prefs, b: AbsItem, focus: FocusRequester?, onFocus: () -> Unit, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier.width(150.dp).onFocusChanged { if (it.hasFocus) onFocus() },
        focusRequester = focus, focusScale = 1.1f, background = { androidx.compose.ui.graphics.Color.Transparent },
    ) { f ->
        Column {
            AsyncImage(Abs.cover(prefs, b.id), b.title, Modifier.size(150.dp).clip(RoundedCornerShape(10.dp)).background(PanelHi), contentScale = ContentScale.Crop)
            if (b.progress > 0) androidx.compose.foundation.layout.Box(Modifier.padding(top = 6.dp).width(150.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(Ink.copy(alpha = 0.2f))) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(b.progress.toFloat().coerceIn(0f, 1f)).height(4.dp).background(Pink))
            }
            Column(Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
                Text(b.episodeTitle ?: b.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (b.episodeTitle != null) b.title else b.author, color = if (f) Cyan else Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The Audiobooks page: libraries along the top, books or podcasts below. */
@Composable
fun AudiobooksPane(prefs: Prefs, first: FocusRequester, onNowPlaying: () -> Unit) {
    if (!Abs.connected(prefs)) { Centered("Add your Audiobookshelf server in Settings › Profiles & servers"); return }
    var libs by remember { mutableStateOf<List<AbsLibrary>>(emptyList()) }
    var lib by remember { mutableStateOf<AbsLibrary?>(null) }
    var items by remember { mutableStateOf<List<AbsItem>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var podcast by remember { mutableStateOf<AbsItem?>(null) }
    LaunchedEffect(Abs.version) {
        runCatching { Abs.libraries(prefs) }.onSuccess { libs = it; if (lib == null) lib = it.firstOrNull() }.onFailure { error = it.message }
    }
    LaunchedEffect(lib) {
        val l = lib ?: return@LaunchedEffect
        items = null
        runCatching { Abs.items(prefs, l) }.onSuccess { items = it }.onFailure { error = it.message }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 40.dp, top = 30.dp, end = 40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Audiobooks", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(end = 12.dp))
            libs.forEachIndexed { i, l -> Pill(l.name, focusRequester = if (i == 0) first else null, selected = l.id == lib?.id) { lib = l } }
        }
        val list = items
        when {
            error != null && list == null -> Centered(error ?: "")
            list == null -> Centered("Loading…")
            list.isEmpty() -> Centered("Nothing in this library yet")
            else -> LazyVerticalGrid(
                GridCells.Adaptive(160.dp), contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 18.dp, bottom = 60.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(list, key = { it.id }) { b ->
                    BookCard(prefs, b, null, {}) { if (b.podcast) podcast = b else Abs.play(prefs, b, then = onNowPlaying) }
                }
            }
        }
    }
    podcast?.let { p -> EpisodePicker(prefs, p, { podcast = null }) { ep -> podcast = null; Abs.play(prefs, p, ep.id, then = onNowPlaying) } }
}

@Composable
private fun EpisodePicker(prefs: Prefs, p: AbsItem, onDismiss: () -> Unit, onPick: (AbsEpisode) -> Unit) {
    var eps by remember { mutableStateOf<List<AbsEpisode>?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(p.id) { eps = runCatching { Abs.episodes(prefs, p.id) }.getOrDefault(emptyList()) }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.width(640.dp).background(Bg, RoundedCornerShape(20.dp)).border(2.dp, PanelHi, RoundedCornerShape(20.dp)).padding(28.dp)) {
            Text(p.title, color = Ink, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            val list = eps
            if (list == null) Text("Loading episodes…", color = Muted, fontSize = 17.sp)
            else if (list.isEmpty()) Text("No episodes downloaded on the server yet", color = Muted, fontSize = 17.sp)
            else LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(6.dp)) {
                items(list, key = { it.id }) { e ->
                    Focusable({ onPick(e) }, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), if (e == list.first()) first else null, focusScale = 1.02f) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Text(e.title, color = Ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (e.duration > 0) Text(formatTime((e.duration * 1000).toLong()), color = Muted, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(eps) { delay(150); runCatching { first.requestFocus() } }
}
