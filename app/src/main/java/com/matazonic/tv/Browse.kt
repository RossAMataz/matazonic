package com.matazonic.tv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

enum class BrowseMode(val label: String) { Artists("Artists"), Albums("Albums A–Z"), Genres("Genres"), Years("Years") }

/** Keeps the Library tab's place while you visit albums and come back. */
class BrowseState {
    var mode by mutableStateOf(BrowseMode.Albums)
    var artists by mutableStateOf<List<Artist>?>(null)
    var genres by mutableStateOf<List<Genre>?>(null)
    var genre by mutableStateOf<String?>(null)
    var decade by mutableStateOf<Int?>(null)
    var albums by mutableStateOf<List<Album>>(emptyList())
    var albumsKey by mutableStateOf("")
    var loading by mutableStateOf(false)
    var endReached by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    val grid = LazyGridState()
}

private val decades = listOf(2020, 2010, 2000, 1990, 1980, 1970, 1960, 1950)

@Composable
fun BrowsePane(api: Subsonic, state: BrowseState, onAlbum: (String) -> Unit, onArtist: (String) -> Unit) {
    val scope = rememberCoroutineScope()

    // Which album list we're showing, and how to fetch the next page of it.
    val key = when (state.mode) {
        BrowseMode.Albums -> "az"
        BrowseMode.Genres -> state.genre?.let { "g:$it" } ?: ""
        BrowseMode.Years -> state.decade?.let { "y:$it" } ?: ""
        BrowseMode.Artists -> ""
    }
    suspend fun loadMore() {
        if (state.loading || state.endReached || key.isEmpty()) return
        state.loading = true
        try {
            val page = when {
                key == "az" -> api.albumList("alphabeticalByName", 60, null, state.albums.size)
                key.startsWith("g:") -> api.albumList("byGenre", 60, null, state.albums.size, listOf("genre" to key.drop(2)))
                else -> {
                    val d = key.drop(2).toInt()
                    api.albumList("byYear", 60, null, state.albums.size, listOf("fromYear" to "$d", "toYear" to "${d + 9}"))
                }
            }
            state.albums = (state.albums + page).distinctBy { it.id }
            if (page.size < 60) state.endReached = true
        } catch (e: Exception) {
            state.error = e.message
        } finally {
            state.loading = false
        }
    }

    LaunchedEffect(key) {
        if (state.albumsKey != key) {
            state.albumsKey = key; state.albums = emptyList(); state.endReached = false; state.error = null
            state.grid.scrollToItem(0)
            loadMore()
        }
    }
    LaunchedEffect(state.mode) {
        try {
            if (state.mode == BrowseMode.Artists && state.artists == null) state.artists = api.artists()
            if (state.mode == BrowseMode.Genres && state.genres == null) state.genres = api.genres()
        } catch (e: Exception) { state.error = e.message }
    }
    // Load the next page when you get near the bottom.
    LaunchedEffect(state.grid, key) {
        snapshotFlow { state.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (last >= state.albums.size - 12) loadMore()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 56.dp, top = 18.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BrowseMode.entries.forEach { m -> Pill(m.label, selected = state.mode == m) { state.mode = m } }
        }
        if (state.mode == BrowseMode.Genres) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 56.dp, vertical = 8.dp)) {
                items(state.genres ?: emptyList(), key = { it.name }) { g ->
                    Pill("${g.name} (${g.albumCount})", selected = state.genre == g.name) { state.genre = g.name }
                }
            }
        }
        if (state.mode == BrowseMode.Years) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(horizontal = 56.dp, vertical = 8.dp)) {
                items(decades, key = { it }) { d -> Pill("${d}s", selected = state.decade == d) { state.decade = d } }
            }
        }
        state.error?.let { Text(it, color = Pink, fontSize = 15.sp, modifier = Modifier.padding(start = 56.dp, top = 6.dp)) }

        when {
            state.mode == BrowseMode.Artists -> {
                val list = state.artists
                if (list == null) Centered("Loading artists…")
                else LazyVerticalGrid(
                    columns = GridCells.Adaptive(150.dp),
                    contentPadding = PaddingValues(horizontal = 50.dp, vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    items(list, key = { it.id }) { a -> ArtistBubble(api, a) { onArtist(a.id) } }
                }
            }
            key.isEmpty() -> Centered(if (state.mode == BrowseMode.Genres) "Pick a genre" else "Pick a decade")
            state.albums.isEmpty() && state.loading -> Centered("Loading albums…")
            state.albums.isEmpty() -> Centered("No albums here")
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(160.dp), state = state.grid,
                contentPadding = PaddingValues(start = 50.dp, end = 50.dp, top = 16.dp, bottom = 60.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                items(state.albums, key = { it.id }) { a ->
                    AlbumCard(api, a, null, size = 160.dp) { onAlbum(a.id) }
                }
            }
        }
    }
}

/** Two rows under an album: more by the same artist, and more from the same year. */
@Composable
fun AlbumExtras(api: Subsonic, album: Album, onAlbum: (String) -> Unit) {
    var byArtist by androidx.compose.runtime.remember(album.id) { mutableStateOf<List<Album>>(emptyList()) }
    var byYear by androidx.compose.runtime.remember(album.id) { mutableStateOf<List<Album>>(emptyList()) }
    LaunchedEffect(album.id) {
        if (album.artistId.isNotBlank()) byArtist = runCatching { api.artist(album.artistId).second }.getOrDefault(emptyList())
            .filter { it.id != album.id }.sortedByDescending { it.year }
        if (album.year > 0) byYear = runCatching {
            api.albumList("byYear", 30, null, 0, listOf("fromYear" to "${album.year}", "toYear" to "${album.year}"))
        }.getOrDefault(emptyList()).filter { it.id != album.id && it.artist != album.artist }.shuffled().take(15)
    }
    Column(Modifier.fillMaxWidth()) {
        if (byArtist.isNotEmpty()) {
            Text("More by ${album.artist}", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 18.dp, start = 4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                items(byArtist, key = { it.id }) { a -> AlbumCard(api, a, null, size = 130.dp) { onAlbum(a.id) } }
            }
        }
        if (byYear.isNotEmpty()) {
            Text("Also from ${album.year}", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 4.dp)) {
                items(byYear, key = { it.id }) { a -> AlbumCard(api, a, null, size = 130.dp) { onAlbum(a.id) } }
            }
        }
    }
}

@Suppress("unused")
private val shape = RoundedCornerShape(10.dp)
