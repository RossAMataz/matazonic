package com.matazonic.tv

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * The API the Matazonic Remote phone app talks to (under /api/v1/).
 *
 * - A phone pairs once: the TV shows a 4-digit code, the phone sends it back and gets a token.
 *   Paired phones can do everything (D-pad, volume, library, play).
 * - Without a token a phone can only read what's playing, and, while party mode is on, search and add songs.
 */
object RemoteApi {
    const val VERSION = 1
    private val main = Handler(Looper.getMainLooper())
    private val rng = SecureRandom()
    private var ctx: Context? = null
    private var audio: AudioManager? = null

    fun init(context: Context) {
        ctx = context.applicationContext
        audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    // ------------------------------------------------------------------ pairing

    data class PairRequest(val id: String, val device: String, val code: String, val until: Long)

    /** Shown on the TV while a phone is pairing. */
    var pairing by mutableStateOf<PairRequest?>(null)
    @Volatile private var pairTries = 0

    private fun sp() = ctx!!.getSharedPreferences("matazonic_remote", Context.MODE_PRIVATE)

    private fun tokens(): Map<String, String> =
        sp().getStringSet("tokens", emptySet())!!.mapNotNull { e -> e.split("|", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()

    /** Name of the paired phone for this token, or null. */
    fun paired(token: String?): String? = if (token.isNullOrBlank()) null else tokens()[token]

    fun pairedDevices(): List<String> = tokens().values.toList()

    fun forgetAll() = sp().edit().remove("tokens").apply()

    private fun newToken(): String = ByteArray(24).also { rng.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    private fun startPair(device: String): JSONObject {
        val id = newToken().take(12)
        val code = "%04d".format(rng.nextInt(10000))
        pairTries = 0
        pairing = PairRequest(id, device.take(40).ifBlank { "Phone" }, code, System.currentTimeMillis() + 120_000)
        return JSONObject().put("ok", true).put("id", id)
    }

    private fun finishPair(id: String, code: String): JSONObject {
        val p = pairing
        if (p == null || p.id != id || System.currentTimeMillis() > p.until) return JSONObject().put("ok", false).put("error", "Pairing ended. Try again.")
        if (code != p.code) {
            if (++pairTries >= 5) pairing = null
            return JSONObject().put("ok", false).put("error", "Wrong code")
        }
        val t = newToken()
        val set = sp().getStringSet("tokens", emptySet())!!.toMutableSet().apply { add("$t|${p.device}") }
        sp().edit().putStringSet("tokens", set).apply()
        pairing = null
        PlayerConn.toast = "📱 ${p.device} paired as a remote"
        return JSONObject().put("ok", true).put("token", t).put("name", tvName())
    }

    fun tvName(): String = runCatching {
        android.provider.Settings.Global.getString(ctx!!.contentResolver, "device_name")
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: android.os.Build.MODEL

    // ------------------------------------------------------------------ hooks into the TV app

    /** D-pad / Back / Menu presses from a phone, delivered to the activity. */
    @Volatile var keySink: ((Int) -> Unit)? = null
    /** Text typed on a phone: open Search with it. */
    var pendingSearch by mutableStateOf<String?>(null)

    // ------------------------------------------------------------------ party guests

    private val guests = ConcurrentHashMap<String, Long>()
    private val addedBy = ConcurrentHashMap<String, String>()
    fun noteGuest(name: String?) { if (!name.isNullOrBlank()) guests[name.take(24)] = System.currentTimeMillis() }
    fun recordAdd(songId: String, who: String) { addedBy[songId] = who.take(24) }
    fun whoAdded(songId: String?): String? = songId?.let { addedBy[it] }
    private fun activeGuests() = guests.filterValues { System.currentTimeMillis() - it < 30_000 }.keys.sorted()

    // ------------------------------------------------------------------ the API

    private val songs = ConcurrentHashMap<String, Song>()

    /** Answers a request under /api/v1/. */
    fun handle(path: String, p: Map<String, String>, token: String?, artLink: (String?) -> String): String {
        val api = PlayerConn.api
        val who = paired(token)
        val route = path.substringAfter("/api/v1/").substringBefore("?")
        fun ok() = JSONObject().put("ok", true).toString()
        fun denied() = JSONObject().put("ok", false).put("error", "not_paired").toString()
        fun song(s: Song): JSONObject {
            songs[s.id] = s
            return JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album)
                .put("art", artLink(api?.coverUrl(s.coverArt, 200))).put("dur", s.duration).put("starred", s.starred)
        }
        fun album(a: Album) = JSONObject().put("id", a.id).put("name", a.name).put("artist", a.artist)
            .put("art", artLink(api?.coverUrl(a.coverArt, 300))).put("year", a.year)
        fun songsJson(l: List<Song>) = JSONArray().apply { l.forEach { put(song(it)) } }
        fun albumsJson(l: List<Album>) = JSONArray().apply { l.forEach { put(album(it)) } }
        fun <T> load(block: suspend (Subsonic) -> T): T? = api?.let { a -> runCatching { runBlocking { block(a) } }.getOrNull() }

        when (route) {
            "hello" -> return JSONObject().put("app", "matazonic").put("v", VERSION).put("name", tvName())
                .put("paired", who != null).put("party", PhoneRemote.party).toString()
            "pair/start" -> return startPair(p["device"].orEmpty()).toString()
            "pair/finish" -> return finishPair(p["id"].orEmpty(), p["code"].orEmpty()).toString()
            "state" -> { noteGuest(p["name"]); return onMain { state(who != null, artLink) }.toString() }
        }

        // Party guests (no pairing): search and add while party mode is on.
        if (who == null) {
            if (!PhoneRemote.party) return denied()
            return when (route) {
                "search" -> JSONObject().put("songs", songsJson(load { it.search(p["q"].orEmpty()).songs.take(30) }.orEmpty())).toString()
                "queue/add" -> addSongs(p, p["name"]?.takeIf { it.isNotBlank() } ?: "Guest", artLink)
                else -> denied()
            }
        }

        return when (route) {
            "key" -> {
                val code = when (p["k"]) {
                    "up" -> android.view.KeyEvent.KEYCODE_DPAD_UP; "down" -> android.view.KeyEvent.KEYCODE_DPAD_DOWN
                    "left" -> android.view.KeyEvent.KEYCODE_DPAD_LEFT; "right" -> android.view.KeyEvent.KEYCODE_DPAD_RIGHT
                    "ok" -> android.view.KeyEvent.KEYCODE_DPAD_CENTER; "back" -> android.view.KeyEvent.KEYCODE_BACK
                    "menu" -> android.view.KeyEvent.KEYCODE_MENU; "home" -> -1
                    else -> null
                }
                if (code != null) main.post { keySink?.invoke(code) }
                ok()
            }
            "text" -> { val q = p["q"].orEmpty(); main.post { pendingSearch = q }; ok() }
            "cmd" -> { command(p["c"].orEmpty(), p["i"]?.toIntOrNull()); ok() }
            "party" -> { val on = p["on"] == "1"; main.post { PhoneRemote.party = on; ctx?.let { Prefs(it).partyMode = on } }; ok() }
            "lib/favourites" -> JSONObject().put("songs", songsJson(load { it.starredSongs() }.orEmpty())).toString()
            "lib/artists" -> JSONObject().put("artists", JSONArray().apply {
                load { it.artists() }.orEmpty().forEach { a -> put(JSONObject().put("id", a.id).put("name", a.name).put("albums", a.albumCount).put("art", artLink(api?.coverUrl(a.coverArt, 200)))) }
            }).toString()
            "lib/artist" -> JSONObject().put("albums", albumsJson(load { it.artist(p["id"].orEmpty()).second }.orEmpty().sortedByDescending { it.year })).toString()
            "lib/albums" -> JSONObject().put("albums", albumsJson(load {
                it.albumList(p["type"] ?: "newest", 60, null, p["offset"]?.toIntOrNull() ?: 0)
            }.orEmpty())).toString()
            "lib/album" -> JSONObject().put("songs", songsJson(load { it.album(p["id"].orEmpty()).second }.orEmpty())).toString()
            "lib/playlists" -> JSONObject().put("playlists", JSONArray().apply {
                load { it.playlists() }.orEmpty().forEach { pl -> put(JSONObject().put("id", pl.id).put("name", pl.name).put("count", pl.songCount).put("art", artLink(api?.coverUrl(pl.coverArt, 300)))) }
            }).toString()
            "lib/playlist" -> JSONObject().put("songs", songsJson(load { it.playlist(p["id"].orEmpty()).second }.orEmpty())).toString()
            "search" -> {
                val r = load { it.search(p["q"].orEmpty()) }
                JSONObject().put("songs", songsJson(r?.songs.orEmpty().take(30))).put("albums", albumsJson(r?.albums.orEmpty().take(20)))
                    .put("artists", JSONArray().apply { r?.artists.orEmpty().take(12).forEach { a -> put(JSONObject().put("id", a.id).put("name", a.name).put("art", artLink(api?.coverUrl(a.coverArt, 200)))) } })
                    .toString()
            }
            "play" -> {
                // type = favourites | album | playlist | songs (ids=a,b,c), start index, shuffle
                val list = when (p["type"]) {
                    "favourites" -> load { it.starredSongs() }
                    "album" -> load { it.album(p["id"].orEmpty()).second }
                    "playlist" -> load { it.playlist(p["id"].orEmpty()).second }
                    else -> p["ids"].orEmpty().split(",").mapNotNull { songs[it] }
                }.orEmpty()
                if (list.isEmpty() || api == null) return JSONObject().put("ok", false).put("error", "Nothing to play").toString()
                val start = (p["start"]?.toIntOrNull() ?: 0).coerceIn(0, list.lastIndex)
                main.post { PlayerConn.play(api, list, start, shuffle = p["shuffle"] == "1") }
                ok()
            }
            // An audiobook or podcast episode sent from the phone app, starting t seconds in.
            "book/play" -> {
                val prefs = PlayerConn.currentPrefs
                val id = p["id"].orEmpty()
                fun no(why: String) = JSONObject().put("ok", false).put("error", why).toString()
                when {
                    prefs == null || !Abs.connected(prefs) -> no("Sign in to audiobooks on that TV first, in Settings › Profiles & servers")
                    PlayerConn.casting -> no("That TV is casting to a speaker. Stop that first")
                    id.isBlank() -> no("Nothing to play")
                    else -> {
                        val ep = p["ep"]?.takeIf { it.isNotBlank() }
                        main.post { Abs.play(prefs, AbsItem(id, p["title"].orEmpty().ifBlank { "your book" }, "", ep != null), ep, at = p["t"]?.toDoubleOrNull()) }
                        ok()
                    }
                }
            }
            "queue/add" -> addSongs(p, who, artLink)
            "queue/remove" -> { p["i"]?.toIntOrNull()?.let { i -> main.post { PlayerConn.removeAt(i) } }; ok() }
            "queue/next" -> { p["i"]?.toIntOrNull()?.let { i -> main.post { PlayerConn.moveToNext(i) } }; ok() }
            "star" -> {
                val id = p["id"].orEmpty(); val on = p["on"] == "1"
                load { it.star(id, on) }
                songs[id]?.let { songs[id] = it.copy(starred = on) }
                ok()
            }
            else -> JSONObject().put("ok", false).put("error", "unknown").toString()
        }
    }

    private fun addSongs(p: Map<String, String>, who: String, artLink: (String?) -> String): String {
        val api = PlayerConn.api ?: return JSONObject().put("ok", false).toString()
        val list = p["ids"].orEmpty().split(",").mapNotNull { songs[it] }
        if (list.isEmpty()) return JSONObject().put("ok", false).put("error", "Unknown song").toString()
        list.forEach { recordAdd(it.id, who) }
        main.post {
            if (p["next"] == "1") PlayerConn.playNext(api, list) else PlayerConn.addToQueue(api, list)
            PlayerConn.toast = if (list.size == 1) "🎉 $who added ${list[0].title}" else "🎉 $who added ${list.size} songs"
        }
        return JSONObject().put("ok", true).toString()
    }

    /** The player can only be read on the main thread: run there and wait (briefly) for the answer. */
    private fun <T> onMain(block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = java.util.concurrent.FutureTask(block)
        main.post(task)
        return task.get(3, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun hex(c: Color) = "#%08X".format(c.toArgb())

    private fun state(paired: Boolean, artLink: (String?) -> String): JSONObject {
        val pc = PlayerConn
        val t = ThemeState.current
        val up = JSONArray()
        pc.upNext.take(30).forEach { q ->
            val id = pc.controller?.let { c -> if (q.index < c.mediaItemCount) c.getMediaItemAt(q.index).mediaId else null }
            up.put(JSONObject().put("i", q.index).put("title", q.title).put("artist", q.artist).put("art", artLink(q.art)).put("by", whoAdded(id) ?: ""))
        }
        val vol = audio?.let { a -> a.getStreamVolume(AudioManager.STREAM_MUSIC) to a.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
        return JSONObject()
            .put("tv", tvName()).put("paired", paired).put("party", PhoneRemote.party)
            .put("id", pc.current?.id ?: "").put("title", pc.title).put("artist", pc.artist).put("album", pc.album)
            .put("art", artLink(pc.artUri)).put("playing", pc.playingNow)
            // Straight from the player, because the shown position only ticks while Now Playing is open.
            .put("pos", if (pc.casting) pc.shownPosition else pc.offsetMs + (pc.controller?.currentPosition ?: 0L)).put("media", pc.controller?.currentMediaItem?.mediaId ?: "").put("dur", pc.shownDuration)
            .put("shuffle", pc.shuffle).put("repeat", pc.repeat).put("loved", pc.current?.starred == true)
            .put("volume", vol?.first ?: 0).put("volumeMax", vol?.second ?: 15)
            .put("muted", audio?.let { if (android.os.Build.VERSION.SDK_INT >= 23) it.isStreamMute(AudioManager.STREAM_MUSIC) else false } ?: false)
            .put("upNext", up).put("guests", JSONArray(activeGuests()))
            .put("theme", JSONObject().put("name", t.name).put("dark", t.dark)
                .put("bg", hex(t.bg.copy(alpha = 1f))).put("panel", hex(t.panel.copy(alpha = 1f))).put("panelHi", hex(t.panelHi.copy(alpha = 1f)))
                .put("accent", hex(t.accent)).put("onAccent", hex(t.onAccent)).put("accent2", hex(t.accent2))
                .put("highlight", hex(t.highlight)).put("muted", hex(t.muted)).put("ink", hex(t.ink)))
    }

    private fun command(c: String, i: Int?) = main.post {
        val p = PlayerConn
        when (c) {
            "toggle" -> p.togglePlay()
            "next" -> p.next()
            "prev" -> p.previous()
            "fwd" -> p.seekBy(10_000)
            "back" -> p.seekBy(-10_000)
            "jump" -> i?.let { p.jumpTo(it) }
            "seek" -> i?.let { p.seekTo(it.toLong()) }
            "shuffle" -> p.controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
            "repeat" -> p.controller?.let { it.repeatMode = (it.repeatMode + 1) % 3 }
            "love" -> p.toggleStar()
            "volup" -> audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "voldown" -> audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> if (android.os.Build.VERSION.SDK_INT >= 23) audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }
}

/** On the TV: the code a phone must type to pair. */
@Composable
fun PairCodeOverlay() {
    val p = RemoteApi.pairing ?: return
    LaunchedEffect(p.id) { delay(p.until - System.currentTimeMillis()); if (RemoteApi.pairing?.id == p.id) RemoteApi.pairing = null }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.background(Panel, RoundedCornerShape(24.dp)).border(2.dp, Pink, RoundedCornerShape(24.dp)).padding(horizontal = 48.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("Pair Matazonic Remote", color = Ink, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
            Text("Type this code on ${p.device}", color = Muted, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 24.dp)) {
                p.code.forEach { ch ->
                    Box(Modifier.size(78.dp, 96.dp).background(PanelHi, RoundedCornerShape(16.dp)).border(2.dp, Cyan, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                        Text(ch.toString(), color = Cyan, fontSize = 52.sp, fontWeight = FontWeight.Black)
                    }
                }
            }
            Text("Didn't ask for this? Ignore it and it goes away.", color = Muted, fontSize = 14.sp, modifier = Modifier.padding(top = 20.dp))
        }
    }
}
