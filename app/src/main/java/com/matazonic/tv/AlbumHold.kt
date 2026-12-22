package com.matazonic.tv

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.launch

/** Press-and-hold (or the Menu button) on any album opens these quick actions. */
object AlbumHold {
    var target by mutableStateOf<Album?>(null)
    fun open(a: Album) { target = a }
}

@Composable
fun AlbumHoldHost(api: Subsonic?, onAlbum: (String) -> Unit, onArtist: (String) -> Unit, onNowPlaying: () -> Unit) {
    val a = AlbumHold.target ?: return
    if (api == null) { AlbumHold.target = null; return }
    val dismiss = { AlbumHold.target = null }
    val scope = rememberCoroutineScope()
    var picking by remember(a.id) { mutableStateOf<List<Song>?>(null) }
    val first = remember { FocusRequester() }
    picking?.let { PlaylistPickerDialog(api, it, dismiss); return }

    fun withSongs(action: (List<Song>) -> Unit) {
        scope.launch {
            runCatching { api.album(a.id).second }
                .onSuccess { if (it.isEmpty()) PlayerConn.toast = "No songs on this album" else action(it) }
                .onFailure { PlayerConn.toast = "Couldn't load the album" }
        }
    }

    MenuDialog(a.name, a.artist, dismiss) {
        MenuItem("▶  Play album", first) { dismiss(); withSongs { PlayerConn.play(api, it); onNowPlaying() } }
        MenuItem("Shuffle album") { dismiss(); withSongs { PlayerConn.play(api, it, shuffle = true); onNowPlaying() } }
        MenuItem("Play next") { dismiss(); withSongs { PlayerConn.playNext(api, it) } }
        MenuItem("Add to now playing") { dismiss(); withSongs { PlayerConn.addToQueue(api, it) } }
        MenuItem("Add to playlist…") { scope.launch { runCatching { api.album(a.id).second }.onSuccess { picking = it } } }
        MenuItem("Open album") { dismiss(); onAlbum(a.id) }
        if (a.artistId.isNotEmpty()) MenuItem("Go to artist") { dismiss(); onArtist(a.artistId) }
    }
    LaunchedEffect(a.id) { runCatching { first.requestFocus() } }
}
