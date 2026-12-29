package com.matazonic.tv

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** The queue the server is holding, and which app left it there. */
data class SharedQueue(val songs: List<Song>, val index: Int, val position: Long, val by: String, val changed: String)

/** Carrying on with music you started on your phone, and the other way round. The server holds one queue for you, and whatever plays keeps it fresh. */
object Handoff {
    const val ME = "Matazonic"
    /** Something left off on another device, shown in the Continue listening card. */
    var found by mutableStateOf<SharedQueue?>(null)
    private val scope = MainScope()
    private var sending: Job? = null
    private var looked = 0L

    private fun ok() = PlayerConn.currentPrefs?.handoff == true && PlayerConn.api?.allowed?.isEmpty() == true && !PlayerConn.casting

    /** Something is playing here, or just stopped. Quick skips are sent as one. */
    fun tell(wait: Long = 2500) {
        if (!ok()) return
        found = null
        sending?.cancel()
        sending = scope.launch {
            delay(wait)
            val (songs, i, pos) = PlayerConn.queueNow() ?: return@launch
            runCatching { PlayerConn.api?.saveQueue(songs.map { it.id }, songs[i].id, pos) }
        }
    }

    /** Has anything been played somewhere else since? */
    fun look(force: Boolean = false) {
        if (!ok() || PlayerConn.playingNow || (!force && System.currentTimeMillis() - looked < 15_000)) return
        looked = System.currentTimeMillis()
        val api = PlayerConn.api ?: return
        scope.launch {
            val q = runCatching { api.sharedQueue() }.getOrNull()
            found = q?.takeIf { PlayerConn.api === api && !PlayerConn.playingNow && worthIt(it, PlayerConn.current?.id, PlayerConn.shownPosition, System.currentTimeMillis()) }
        }
    }

    fun worthIt(q: SharedQueue, here: String?, at: Long, now: Long): Boolean {
        if (q.by == ME) return false
        // The server's dates look like 2026-12-29T20:34:15.055001663Z.
        val f = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
        val then = runCatching { f.parse(q.changed.take(19))?.time }.getOrNull() ?: return false
        return now - then < 14L * 86_400_000 && !(q.songs[q.index].id == here && abs(q.position - at) < 10_000)
    }

    fun take(api: Subsonic) { val q = found ?: return; found = null; PlayerConn.play(api, q.songs, q.index, at = q.position) }
    fun place(q: SharedQueue) = if (q.by == "MatazonicMobile") "YOUR PHONE" else "ANOTHER DEVICE"
}
