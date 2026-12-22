package com.matazonic.tv

import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import java.util.Calendar

data class Ranked(val name: String, val sub: String, val art: String?, val plays: Int)

class WrappedData(
    val year: Int, val allTime: Boolean, val minutes: Long, val songs: Int, val artists: Int,
    val topSongs: List<SongStat>, val topArtists: List<Ranked>, val topAlbums: List<Ranked>, val topGenre: String?, val top50: List<Song>,
)

suspend fun buildWrapped(api: Subsonic): WrappedData {
    val year = Calendar.getInstance().get(Calendar.YEAR)
    val all = api.songStats("playCount", "DESC", 2000).filter { it.playCount > 0 }
    val thisYear = all.filter { it.playDate.startsWith("$year") }
    val allTime = thisYear.size < 10
    val list = if (allTime) all else thisYear
    val minutes = list.sumOf { it.playCount.toLong() * it.song.duration } / 60
    val byArtist = list.groupBy { it.song.artist }.map { (a, l) -> Ranked(a, "${l.size} songs", l.first().song.artistId.ifBlank { null }?.let { "ar-$it" } ?: l.first().song.coverArt, l.sumOf { it.playCount }) }
        .sortedByDescending { it.plays }
    val byAlbum = list.groupBy { it.song.albumId }.map { (_, l) -> Ranked(l.first().song.album, l.map { it.song.artist }.distinct().let { if (it.size > 2) "Various artists" else it.joinToString(" & ") }, l.first().song.coverArt, l.sumOf { it.playCount }) }
        .sortedByDescending { it.plays }
    val genre = list.filter { it.song.genre.isNotBlank() }.groupBy { it.song.genre }.maxByOrNull { (_, l) -> l.sumOf { it.playCount } }?.key
    return WrappedData(year, allTime, minutes, list.size, byArtist.size, list.take(5), byArtist.take(5), byAlbum.take(5), genre, list.take(50).map { it.song })
}

/** "Your year in music": a few big cards to flick through with left and right. */
@Composable
fun WrappedScreen(api: Subsonic, onNowPlaying: () -> Unit, onDone: () -> Unit) {
    var data by remember { mutableStateOf<WrappedData?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var doneFocused by remember { mutableStateOf(false) }
    val next = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { buildWrapped(api) }.onSuccess { data = it }.onFailure { error = it.message ?: "Couldn't build your year" } }
    val d = data ?: run { Centered(error ?: "Counting up your year…"); return }
    if (d.topSongs.isEmpty()) { Centered("Play some music first, then come back for your year in music"); return }
    val pages = 6
    val bgs = listOf(
        listOf(Color(0xFF3A0CA3), Color(0xFFF72585)), listOf(Color(0xFF0B0420), Color(0xFF1ED760)),
        listOf(Color(0xFFFF2975), Color(0xFF7B2D26)), listOf(Color(0xFF118AB2), Color(0xFF06D6A0)),
        listOf(Color(0xFFFFD166), Color(0xFFEF476F)), listOf(Color(0xFFB94CFF), Color(0xFF0B0420)),
    )
    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { e ->
            if (e.nativeKeyEvent.action != NativeKeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
            when (e.nativeKeyEvent.keyCode) {
                NativeKeyEvent.KEYCODE_DPAD_RIGHT -> if (page < pages - 1) { page++; true } else false
                NativeKeyEvent.KEYCODE_DPAD_LEFT -> if (page == pages - 1 && doneFocused) false else { if (page > 0) page--; true }
                else -> false
            }
        }
    ) {
        AnimatedContent(page, transitionSpec = {
            val dir = if (targetState > initialState) 1 else -1
            (slideInHorizontally { it * dir / 3 } + fadeIn()) togetherWith (slideOutHorizontally { -it * dir / 3 } + fadeOut())
        }, label = "wrapped") { p ->
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(bgs[p]))) {
                Column(Modifier.fillMaxSize().padding(horizontal = 80.dp, vertical = 50.dp), verticalArrangement = Arrangement.Center) {
                    val label = if (d.allTime) "ALL TIME" else "YOUR ${d.year}"
                    Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                    Spacer(Modifier.height(10.dp))
                    when (p) {
                        0 -> {
                            Text("Your year\nin music", style = TextStyle(brush = Brush.verticalGradient(listOf(Color.White, Color(0xFF7EE8FF), Color(0xFFFF6AD5))), fontSize = 76.sp, fontWeight = FontWeight.Black, lineHeight = 80.sp))
                            Text("${d.songs} songs · ${d.artists} artists", color = Color.White, fontSize = 24.sp, modifier = Modifier.padding(top = 14.dp))
                        }
                        1 -> {
                            Text("You listened for", color = Color.White, fontSize = 30.sp)
                            Text("%,d minutes".format(d.minutes), color = Color.White, fontSize = 80.sp, fontWeight = FontWeight.Black)
                            Text("That's about ${d.minutes / 60} hours, or ${"%.1f".format(d.minutes / 1440.0)} days of music", color = Color.White.copy(alpha = 0.85f), fontSize = 22.sp)
                        }
                        2 -> {
                            Text("Your top songs", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(14.dp))
                            d.topSongs.forEachIndexed { i, s -> RankRow(i + 1, s.song.title, s.song.artist, api.coverUrl(s.song.coverArt, 150), s.playCount, i == 0) }
                        }
                        3 -> {
                            Text("Your top artists", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(14.dp))
                            d.topArtists.forEachIndexed { i, a -> RankRow(i + 1, a.name, a.sub, api.coverUrl(a.art, 150), a.plays, i == 0, round = true) }
                        }
                        4 -> {
                            Text("Your top albums", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                            Spacer(Modifier.height(14.dp))
                            d.topAlbums.forEachIndexed { i, a -> RankRow(i + 1, a.name, a.sub, api.coverUrl(a.art, 150), a.plays, i == 0) }
                        }
                        else -> {
                            d.topGenre?.let {
                                Text("Your sound was", color = Color.White, fontSize = 30.sp)
                                Text(it, color = Color.White, fontSize = 72.sp, fontWeight = FontWeight.Black)
                            }
                            Text("Thanks for listening 🎧", color = Color.White, fontSize = 26.sp, modifier = Modifier.padding(top = 10.dp))
                            Spacer(Modifier.height(22.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Pill("▶  Play your top 50", focusRequester = next) { PlayerConn.play(api, d.top50); onNowPlaying() }
                                Pill("Done", Modifier.onFocusChanged { doneFocused = it.isFocused }) { onDone() }
                            }
                        }
                    }
                }
                if (d.allTime && p == 0) Text("Not many plays this year yet, so this uses all-time plays.", Modifier.align(Alignment.BottomStart).padding(30.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                if (!d.allTime && p == 1) Text("Counts every play of songs you played this year.", Modifier.align(Alignment.BottomStart).padding(30.dp), color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            }
        }
        // Page dots and hint
        Row(Modifier.align(Alignment.BottomCenter).padding(26.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(pages) { i -> Box(Modifier.size(if (i == page) 12.dp else 8.dp).clip(CircleShape).background(Color.White.copy(alpha = if (i == page) 1f else 0.45f))) }
            if (page < pages - 1) Text("   ◀ ▶ to flick through", color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
        }
        // Something focusable so the remote's keys reach this screen.
        Box(Modifier.size(1.dp).focusRequesterSafe(if (page < pages - 1) next else null))
    }
    LaunchedEffect(page) { delay(350); runCatching { next.requestFocus() } }
}

private fun Modifier.focusRequesterSafe(r: FocusRequester?): Modifier =
    if (r == null) this else this.focusRequester(r).focusable()

@Composable
private fun RankRow(rank: Int, title: String, sub: String, art: String?, plays: Int, big: Boolean, round: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", color = Color.White, fontSize = if (big) 34.sp else 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.width(52.dp))
        AsyncImage(art, null, Modifier.size(if (big) 72.dp else 52.dp).clip(if (round) CircleShape else RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.2f)), contentScale = ContentScale.Crop)
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Text(title, color = Color.White, fontSize = if (big) 28.sp else 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, color = Color.White.copy(alpha = 0.8f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text("$plays plays", color = Color.White.copy(alpha = 0.9f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}
