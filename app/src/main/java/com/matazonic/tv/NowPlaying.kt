package com.matazonic.tv

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.gestures.animateScrollBy

private const val SCREENSAVER_AFTER_MS = 3 * 60_000L

@Composable
fun NowPlayingScreen(onAlbum: (String) -> Unit = {}, onArtist: (String) -> Unit = {}) {
    val c = PlayerConn.controller
    val api = PlayerConn.api
    val playFocus = remember { FocusRequester() }
    var barFocused by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var lastInput by remember { mutableStateOf(System.currentTimeMillis()) }
    var saver by remember { mutableStateOf(false) }
    var showLyrics by remember { mutableStateOf(false) }
    var lyrics by remember { mutableStateOf<List<LyricLine>?>(null) }
    var queueMenu by remember { mutableStateOf<QueueItem?>(null) }
    var trackMenu by remember { mutableStateOf(false) }
    var castMenu by remember { mutableStateOf(false) }
    var karaoke by remember { mutableStateOf(false) }
    var savingQueue by remember { mutableStateOf(false) }

    // Keep the TV awake on this screen; our own screensaver takes over instead.
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    LaunchedEffect(c) {
        while (true) {
            c?.let { PlayerConn.position = it.currentPosition; PlayerConn.duration = it.duration.coerceAtLeast(0L) }
            now = System.currentTimeMillis()
            if (!saver && !karaoke && PlayerConn.playingNow && now - lastInput > SCREENSAVER_AFTER_MS) saver = true
            delay(500)
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { playFocus.requestFocus() } }
    val song = PlayerConn.current
    LaunchedEffect(song?.id, showLyrics, karaoke) {
        if (!(showLyrics || karaoke) || song == null || api == null) return@LaunchedEffect
        lyrics = null
        lyrics = runCatching { api.lyrics(song) }.getOrDefault(emptyList())
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            lastInput = System.currentTimeMillis()
            if (saver) { if (e.nativeKeyEvent.action == NativeKeyEvent.ACTION_UP) saver = false; true } else false
        }
    ) {
        if (!PlayerConn.hasMedia) { Centered(PlayerConn.error ?: "Nothing playing yet"); return@Box }
        // The album art, tiny and stretched (so it goes soft), as the whole background.
        val small = PlayerConn.artUri?.replace(Regex("size=\\d+"), "size=64")
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AsyncImage(
            remember(PlayerConn.artUri) { blurredArt(ctx, PlayerConn.artUri) }, null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Bg.copy(alpha = 0.25f), 0.4f to Bg.copy(alpha = 0.45f), 1f to Bg.copy(alpha = 0.95f))))

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                Row(Modifier.padding(start = 48.dp, top = 28.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val pos = if (PlayerConn.count > 0) "Playing ${PlayerConn.index + 1} of ${PlayerConn.count}" else "Now playing"
                    Chip(pos)
                    Cast.active?.let { Chip("On ${it.name}", Cyan) }
                }
                Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 48.dp, end = 30.dp, bottom = 24.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        AsyncImage(
                            PlayerConn.artUri, PlayerConn.album,
                            Modifier.size(150.dp).clip(RoundedCornerShape(14.dp)).background(PanelHi), contentScale = ContentScale.Crop,
                        )
                        Spacer(Modifier.width(22.dp))
                        Column(Modifier.weight(1f).padding(bottom = 2.dp)) {
                            Text(
                                (if (song?.starred == true) "♥ " else "") + PlayerConn.title,
                                color = Ink, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 36.sp,
                            )
                            Text(PlayerConn.artist, color = Magenta, fontSize = 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            Text(PlayerConn.album + (song?.year?.takeIf { it > 0 }?.let { " ($it)" } ?: ""), color = Ink.copy(alpha = 0.8f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val tech = buildList {
                                song?.suffix?.takeIf { it.isNotBlank() }?.let { add(it.uppercase()) }
                                song?.bitRate?.takeIf { it > 0 }?.let { add("$it kbps") }
                                song?.samplingRate?.takeIf { it > 0 }?.let { add("%.1f kHz".format(it / 1000.0)) }
                                if (PlayerConn.streamQuality > 0) add("streaming ${PlayerConn.streamQuality} kbps")
                            }.joinToString(" · ")
                            if (tech.isNotEmpty()) Text(tech, color = Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    PlayerConn.error?.let { Text(it, color = Pink, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp)) }
                    Spacer(Modifier.height(14.dp))
                    val frac = if (PlayerConn.shownDuration > 0) (PlayerConn.shownPosition.toFloat() / PlayerConn.shownDuration).coerceIn(0f, 1f) else 0f
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(formatTime(PlayerConn.shownPosition), color = Ink, fontSize = 13.sp, modifier = Modifier.width(50.dp))
                        Box(
                            Modifier.weight(1f).height(if (barFocused) 12.dp else 6.dp).clip(RoundedCornerShape(50)).background(Ink.copy(alpha = 0.25f))
                                .onFocusChanged { barFocused = it.isFocused }
                                .onPreviewKeyEvent { e ->
                                    if (e.nativeKeyEvent.action != NativeKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                                    when (e.nativeKeyEvent.keyCode) {
                                        NativeKeyEvent.KEYCODE_DPAD_LEFT -> { PlayerConn.seekBy(-10_000); true }
                                        NativeKeyEvent.KEYCODE_DPAD_RIGHT -> { PlayerConn.seekBy(10_000); true }
                                        else -> false
                                    }
                                }
                                .focusable(),
                        ) { Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(if (barFocused) Pink else Ink)) }
                        Text(formatTime(PlayerConn.shownDuration), color = Ink, fontSize = 13.sp, modifier = Modifier.width(50.dp), textAlign = TextAlign.End)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        RoundButton(Glyph.Prev, 52.dp, primary = true) { PlayerConn.previous() }
                        RoundButton(Glyph.Rewind, 52.dp, primary = true) { PlayerConn.seekBy(-10_000) }
                        RoundButton(if (PlayerConn.playingNow) Glyph.Pause else Glyph.Play, 72.dp, playFocus, primary = true) { PlayerConn.togglePlay() }
                        RoundButton(Glyph.Forward, 52.dp, primary = true) { PlayerConn.seekBy(10_000) }
                        RoundButton(Glyph.Next, 52.dp, primary = true) { PlayerConn.next() }
                        Spacer(Modifier.weight(1f))
                        Pill("Shuffle", selected = PlayerConn.shuffle) { c?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
                        val repeatLabel = when (PlayerConn.repeat) { Player.REPEAT_MODE_ALL -> "Repeat all"; Player.REPEAT_MODE_ONE -> "Repeat one"; else -> "Repeat" }
                        Pill(repeatLabel, selected = PlayerConn.repeat != Player.REPEAT_MODE_OFF) {
                            c?.let { it.repeatMode = when (it.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL; Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE; else -> Player.REPEAT_MODE_OFF } }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Pill(if (song?.starred == true) "♥ Loved" else "♡ Love", selected = song?.starred == true) { PlayerConn.toggleStar() }
                        Pill("Radio") { if (api != null && song != null) PlayerConn.songRadio(api, song) }
                        Pill("•••") { trackMenu = true }
                        Pill(if (Cast.active != null) "On speaker" else "Speaker", selected = Cast.active != null) { castMenu = true }
                        val sleepLabel = when {
                            PlayerConn.sleepEndOfTrack -> "Sleep: end"
                            PlayerConn.sleepAt != null -> "Sleep: ${(((PlayerConn.sleepAt ?: now) - now) / 60_000 + 1)}m"
                            else -> "Sleep"
                        }
                        Pill(sleepLabel, selected = PlayerConn.sleepEndOfTrack || PlayerConn.sleepAt != null) {
                            val left = PlayerConn.sleepAt?.let { (it - now) / 60_000 + 1 }
                            when {
                                PlayerConn.sleepEndOfTrack -> PlayerConn.setSleep(null)
                                left == null -> PlayerConn.setSleep(15)
                                left <= 15 -> PlayerConn.setSleep(30)
                                left <= 30 -> PlayerConn.setSleep(60)
                                else -> { PlayerConn.setSleep(null); PlayerConn.sleepEndOfTrack = true }
                            }
                        }
                    }
                }
            }

            // Sidebar: Up next or Lyrics
            Column(Modifier.width(300.dp).fillMaxHeight().background(Bg.copy(alpha = 0.6f)).padding(top = 24.dp, start = 16.dp, end = 16.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    Pill("Up next", selected = !showLyrics) { showLyrics = false }
                    Pill("Lyrics", selected = showLyrics) { showLyrics = true }
                }
                if (!showLyrics) {
                    if (api != null && PlayerConn.count > 1) Focusable({ savingQueue = true }, Modifier.fillMaxWidth().padding(horizontal = 4.dp), RoundedCornerShape(10.dp),
                        focusScale = 1.03f, background = { if (it) PanelHi else Panel.copy(alpha = 0.5f) }) { f ->
                        Text("＋  Save queue as playlist", Modifier.padding(horizontal = 12.dp, vertical = 9.dp), color = if (f) Ink else Cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (PlayerConn.upNext.isEmpty()) Text("End of the queue", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(start = 6.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(vertical = 6.dp, horizontal = 4.dp)) {
                        items(PlayerConn.upNext, key = { it.index }) { q ->
                            Focusable({ queueMenu = q }, Modifier.fillMaxWidth(), RoundedCornerShape(10.dp), focusScale = 1.03f,
                                background = { if (it) PanelHi else Color.Transparent }) {
                                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    AsyncImage(q.art, null, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)).background(PanelHi), contentScale = ContentScale.Crop)
                                    Column(Modifier.padding(start = 12.dp)) {
                                        Text(q.title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(q.artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    if (!lyrics.isNullOrEmpty()) Focusable({ karaoke = true }, Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), RoundedCornerShape(10.dp),
                        focusScale = 1.03f, background = { if (it) PanelHi else Panel.copy(alpha = 0.5f) }) { f ->
                        Text("🎤  Full-screen karaoke", Modifier.padding(horizontal = 12.dp, vertical = 9.dp), color = if (f) Ink else Cyan, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    LyricsPane(lyrics)
                }
            }
        }

        if (saver) {
            val ctx = androidx.compose.ui.platform.LocalContext.current
            when (remember { Prefs(ctx).screensaver }) {
                "Visualiser" -> VisualiserSaver()
                "Clock" -> ClockSaver()
                else -> Screensaver()
            }
        }
        if (karaoke) {
            androidx.activity.compose.BackHandler { karaoke = false }
            Karaoke(lyrics)
        }
    }

    queueMenu?.let { QueueActionsDialog(it) { queueMenu = null } }
    if (trackMenu && api != null && song != null) TrackActionsDialog(api, song, { trackMenu = false }, onAlbum, onArtist)
    if (castMenu) CastDialog { castMenu = false }
    if (savingQueue && api != null) PlaylistPickerDialog(api, remember { PlayerConn.queueSongs() }) { savingQueue = false }
}

@Composable
private fun Chip(text: String, color: Color = Ink) {
    Text(
        text, Modifier.background(Bg.copy(alpha = 0.5f), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
        color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
    )
}

/** Lyrics; synced ones follow the song and highlight the current line. */
@Composable
private fun LyricsPane(lines: List<LyricLine>?) {
    if (lines == null) { Text("Loading lyrics…", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(6.dp)); return }
    if (lines.isEmpty()) { Text("No lyrics for this song on your server.", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(6.dp)); return }
    val synced = lines.any { it.startMs != null }
    val pos = PlayerConn.shownPosition
    val currentIdx = if (synced) lines.indexOfLast { (it.startMs ?: Long.MAX_VALUE) <= pos } else -1
    val listState = rememberLazyListState()
    LaunchedEffect(currentIdx) { if (currentIdx > 2) listState.animateScrollToItem(currentIdx - 2) }
    LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(start = 6.dp, end = 6.dp, bottom = 120.dp)) {
        itemsIndexed(lines) { i, l ->
            val isNow = i == currentIdx
            Text(
                l.text.ifBlank { "♪" },
                color = if (!synced || isNow) Ink else Muted.copy(alpha = if (i < currentIdx) 0.5f else 0.85f),
                fontSize = if (isNow) 20.sp else 17.sp,
                fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
            )
        }
    }
}

/** After a few idle minutes: just the artwork and a slowly drifting title (also kind to TV screens). */
@Composable
private fun Screensaver() {
    val t = rememberInfiniteTransition(label = "saver")
    val dx by t.animateFloat(-120f, 120f, infiniteRepeatable(tween(47_000, easing = LinearEasing), RepeatMode.Reverse), label = "dx")
    val dy by t.animateFloat(-60f, 60f, infiniteRepeatable(tween(31_000, easing = LinearEasing), RepeatMode.Reverse), label = "dy")
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val small = PlayerConn.artUri?.replace(Regex("size=\\d+"), "size=64")
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AsyncImage(
            remember(PlayerConn.artUri) { blurredArt(ctx, PlayerConn.artUri) }, null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, alpha = 0.45f, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
        )
        Column(Modifier.align(Alignment.Center).offset(dx.dp, dy.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            AsyncImage(PlayerConn.artUri, null, Modifier.size(300.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
            Spacer(Modifier.height(18.dp))
            Text(PlayerConn.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(PlayerConn.artist, color = Color.White.copy(alpha = 0.75f), fontSize = 18.sp, maxLines = 1)
        }
    }
}

/** Screensaver with bars and a wave in the theme's colours that move while music plays. */
@Composable
private fun VisualiserSaver() {
    var t by remember { mutableStateOf(0f) }
    var energy by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) {
        var last = System.nanoTime()
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                val dt = (now - last) / 1e9f; last = now
                val target = if (PlayerConn.playingNow) 1f else 0.08f
                energy += (target - energy) * (dt * 2f).coerceAtMost(1f)
                t += dt
            }
        }
    }
    val a = Pink; val b = Cyan; val c = Magenta
    val beat = 60f / 118f
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AsyncImage(
            remember(PlayerConn.artUri) { blurredArt(ctx, PlayerConn.artUri) }, null, Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop, alpha = 0.25f,
        )
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val n = 48
            val gap = size.width / n
            val base = size.height * 0.78f
            val pulse = (1f - ((t % beat) / beat)).let { it * it }
            for (i in 0 until n) {
                val x = i / (n - 1f)
                // Bass on the left, treble on the right, each band wobbling at its own speed.
                val wob = (kotlin.math.sin(t * (1.3f + x * 5.1f) + i * 1.7f) + kotlin.math.sin(t * (2.9f + x * 3.3f) + i * 0.9f) + 2f) / 4f
                val shape = 1f - x * 0.55f
                val h = size.height * 0.5f * energy * (0.15f + 0.65f * wob * shape + 0.2f * pulse * (1f - x))
                val col = androidx.compose.ui.graphics.lerp(a, b, x)
                drawRoundRect(
                    Brush.verticalGradient(listOf(col, c.copy(alpha = 0.5f)), startY = base - h, endY = base),
                    topLeft = androidx.compose.ui.geometry.Offset(i * gap + gap * 0.18f, base - h),
                    size = androidx.compose.ui.geometry.Size(gap * 0.64f, h),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(gap * 0.3f),
                )
                // Reflection
                drawRect(col.copy(alpha = 0.12f), androidx.compose.ui.geometry.Offset(i * gap + gap * 0.18f, base + 6f),
                    androidx.compose.ui.geometry.Size(gap * 0.64f, h * 0.35f))
            }
            // A soft wave line drifting across the top half
            val path = androidx.compose.ui.graphics.Path()
            for (k in 0..120) {
                val x = size.width * k / 120f
                val y = size.height * 0.3f + kotlin.math.sin(k / 9f + t * 1.6f) * 40f * energy + kotlin.math.sin(k / 4f - t * 2.3f) * 14f * energy
                if (k == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, b.copy(alpha = 0.6f), style = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f))
        }
        Column(Modifier.align(Alignment.TopStart).padding(48.dp)) {
            Text(PlayerConn.title, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(PlayerConn.artist, color = Color.White.copy(alpha = 0.75f), fontSize = 19.sp, maxLines = 1)
        }
    }
}

/** Big sing-along lyrics: the current line large in the middle, the next lines underneath. */
@Composable
private fun Karaoke(lines: List<LyricLine>?) {
    val focus = remember { FocusRequester() }
    val state = rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focus)
            .onPreviewKeyEvent { e ->
                // Keep the remote on this screen: up/down scroll, Back closes, everything else is ignored.
                val k = e.nativeKeyEvent.keyCode
                if (k == NativeKeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                if (e.nativeKeyEvent.action == NativeKeyEvent.ACTION_DOWN) when (k) {
                    NativeKeyEvent.KEYCODE_DPAD_DOWN -> scope.launch { state.animateScrollBy(220f) }
                    NativeKeyEvent.KEYCODE_DPAD_UP -> scope.launch { state.animateScrollBy(-220f) }
                    NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER -> PlayerConn.togglePlay()
                }
                true
            }
            .focusable()
    ) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AsyncImage(remember(PlayerConn.artUri) { blurredArt(ctx, PlayerConn.artUri) }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.4f)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Bg.copy(alpha = 0.3f), Bg.copy(alpha = 0.85f)))))
        Column(Modifier.align(Alignment.TopStart).padding(36.dp)) {
            Text(PlayerConn.title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(PlayerConn.artist, color = Magenta, fontSize = 16.sp, maxLines = 1)
        }
        Text("Back to close", Modifier.align(Alignment.TopEnd).padding(36.dp), color = Muted, fontSize = 13.sp)
        val l = lines.orEmpty()
        val synced = l.any { it.startMs != null }
        if (l.isEmpty()) { Text("No lyrics for this song", Modifier.align(Alignment.Center), color = Muted, fontSize = 26.sp); return@Box }
        if (!synced) {
            // Unsynced lyrics: scroll through them with up and down.
            LazyColumn(state = state, modifier = Modifier.fillMaxSize().padding(top = 110.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 200.dp)) {
                items(l) { line -> Text(line.text.ifBlank { "♪" }, color = Ink, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center) }
            }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            return@Box
        }
        val pos = PlayerConn.shownPosition
        val cur = l.indexOfLast { (it.startMs ?: Long.MAX_VALUE) <= pos }
        val next = l.getOrNull(cur + 1)?.startMs
        val start = l.getOrNull(cur)?.startMs
        // How far through the current line we are, to fill it in like a karaoke screen.
        val prog = if (start != null && next != null && next > start) ((pos - start).toFloat() / (next - start)).coerceIn(0f, 1f) else 1f
        Column(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            l.getOrNull(cur - 1)?.let { Text(it.text, color = Muted.copy(alpha = 0.6f), fontSize = 24.sp, textAlign = TextAlign.Center, maxLines = 2) }
            Spacer(Modifier.height(18.dp))
            val now = l.getOrNull(cur)?.text?.ifBlank { "♪" } ?: "♪"
            Text(
                now, fontSize = 46.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = 54.sp,
                style = androidx.compose.ui.text.TextStyle(
                    brush = Brush.horizontalGradient(0f to Pink, prog to Cyan, (prog + 0.001f).coerceAtMost(1f) to Ink, 1f to Ink)
                ),
            )
            Spacer(Modifier.height(18.dp))
            (1..2).forEach { k -> l.getOrNull(cur + k)?.let { Text(it.text, color = Ink.copy(alpha = 0.75f - k * 0.2f), fontSize = 26.sp, textAlign = TextAlign.Center, maxLines = 2) } }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** A big clock with what's playing underneath; drifts slowly so it's kind to TV screens. */
@Composable
private fun ClockSaver() {
    var now by remember { mutableStateOf(java.util.Date()) }
    LaunchedEffect(Unit) { while (true) { now = java.util.Date(); delay(1000) } }
    val t = rememberInfiniteTransition(label = "clock")
    val dx by t.animateFloat(-90f, 90f, infiniteRepeatable(tween(61_000, easing = LinearEasing), RepeatMode.Reverse), label = "dx")
    val dy by t.animateFloat(-50f, 50f, infiniteRepeatable(tween(43_000, easing = LinearEasing), RepeatMode.Reverse), label = "dy")
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.align(Alignment.Center).offset(dx.dp, dy.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(now),
                style = androidx.compose.ui.text.TextStyle(brush = ThemeState.current.wordmark, fontSize = 150.sp, fontWeight = FontWeight.Black),
            )
            Text(java.text.SimpleDateFormat("EEEE d MMMM", java.util.Locale.UK).format(now), color = Color.White.copy(alpha = 0.8f), fontSize = 24.sp)
            Spacer(Modifier.height(30.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(PlayerConn.artUri, null, Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                Column(Modifier.padding(start = 14.dp)) {
                    Text(PlayerConn.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(PlayerConn.artist, color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp, maxLines = 1)
                }
            }
        }
    }
}
