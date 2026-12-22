package com.matazonic.remote

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class Track(val id: String, val title: String, val artist: String, val album: String, val art: String?, val starred: Boolean)
data class AlbumItem(val id: String, val name: String, val artist: String, val art: String?, val year: Int)
data class ArtistItem(val id: String, val name: String, val art: String?, val albums: Int)
data class PlaylistItem(val id: String, val name: String, val count: Int, val art: String?)
data class QueueEntry(val index: Int, val title: String, val artist: String, val art: String?, val by: String)

data class Now(
    val tv: String = "", val paired: Boolean = false, val party: Boolean = false,
    val id: String = "", val title: String = "", val artist: String = "", val art: String? = null,
    val playing: Boolean = false, val pos: Long = 0, val dur: Long = 0,
    val shuffle: Boolean = false, val repeat: Int = 0, val loved: Boolean = false,
    val volume: Int = 0, val volumeMax: Int = 15, val muted: Boolean = false,
    val upNext: List<QueueEntry> = emptyList(), val guests: List<String> = emptyList(),
)

fun JSONArray.objs(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

/** Everything the screens show, and the commands they send. */
class RemoteModel(context: Context) {
    private val ctx = context.applicationContext
    val store = Store(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var tvs by mutableStateOf(store.tvs())
    var tv by mutableStateOf(store.tvs().firstOrNull { it.key == store.current } ?: store.tvs().firstOrNull())
    var now by mutableStateOf(Now())
    var connected by mutableStateOf(false)
    var toast by mutableStateOf<String?>(null)
    var name by mutableStateOf(store.name)
    /** Ask the app to switch tab (e.g. after opening a link from the TV). */
    var goTo by mutableStateOf<Tab?>(null)

    val client: TvClient? get() = tv?.let { TvClient(it) }
    private var poller: Job? = null

    fun art(path: String?) = client?.art(path)

    fun startPolling() {
        if (poller?.isActive == true) return
        poller = scope.launch {
            while (isActive) {
                val c = client
                if (c != null) {
                    val sentWith = c.tv.token
                    runCatching { c.get("state", mapOf("name" to name.ifBlank { null })) }
                        .onSuccess { if (c.tv.key == tv?.key) { applyState(it, sentWith); connected = true } }
                        .onFailure { connected = false }
                }
                delay(if (connected) 1000 else 3000)
            }
        }
    }

    fun stopPolling() { poller?.cancel(); poller = null }

    private fun applyState(j: JSONObject, sentWith: String?) {
        T.p = Palette.from(j.optJSONObject("theme"))
        now = Now(
            j.optString("tv"), j.optBoolean("paired"), j.optBoolean("party"),
            j.optString("id"), j.optString("title"), j.optString("artist"), j.optString("art").ifBlank { null },
            j.optBoolean("playing"), j.optLong("pos"), j.optLong("dur"),
            j.optBoolean("shuffle"), j.optInt("repeat"), j.optBoolean("loved"),
            j.optInt("volume"), j.optInt("volumeMax", 15).coerceAtLeast(1), j.optBoolean("muted"),
            (j.optJSONArray("upNext") ?: JSONArray()).objs().map {
                QueueEntry(it.optInt("i"), it.optString("title"), it.optString("artist"), it.optString("art").ifBlank { null }, it.optString("by"))
            },
            (j.optJSONArray("guests") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getString(it) } },
        )
        // The TV forgot this phone (e.g. "Forget paired phones"): drop the old token.
        val t = tv
        if (t?.token != null && sentWith == t.token && !now.paired) { val u = t.copy(token = null); store.upsert(u); tv = u; tvs = store.tvs() }
    }

    fun select(t: TvDevice) {
        store.upsert(t); store.current = t.key
        tvs = store.tvs(); tv = t; now = Now(); connected = false
        stopPolling(); startPolling()
    }

    fun forget(t: TvDevice) {
        store.remove(t); tvs = store.tvs()
        if (tv?.key == t.key) { tv = tvs.firstOrNull(); now = Now(); tv?.let { store.current = it.key } }
    }

    fun saveName(n: String) { name = n.take(24); store.name = name }

    /** Fire-and-forget command; refreshes state soon after. */
    fun send(path: String, params: Map<String, Any?> = emptyMap(), done: ((JSONObject) -> Unit)? = null) {
        val c = client ?: run { toast = "Pick a TV first"; return }
        scope.launch {
            runCatching { c.get(path, params) }
                .onSuccess { r ->
                    if (r.optString("error") == "not_paired") toast = "Pair with this TV first (TVs tab)"
                    else if (!r.optBoolean("ok", true) && r.has("error")) toast = r.optString("error")
                    done?.invoke(r)
                }
                .onFailure { toast = "Can't reach ${tv?.name ?: "the TV"}" }
        }
    }

    fun cmd(c: String, i: Int? = null) = send("cmd", mapOf("c" to c, "i" to i))
    fun key(k: String) = send("key", mapOf("k" to k))

    suspend fun load(path: String, params: Map<String, Any?> = emptyMap()): JSONObject? =
        runCatching { client?.get(path, params) }.getOrNull()

    fun tracks(j: JSONObject?): List<Track> = (j?.optJSONArray("songs") ?: JSONArray()).objs().map {
        Track(it.optString("id"), it.optString("title"), it.optString("artist"), it.optString("album"), it.optString("art").ifBlank { null }, it.optBoolean("starred"))
    }
    fun albums(j: JSONObject?): List<AlbumItem> = (j?.optJSONArray("albums") ?: JSONArray()).objs().map {
        AlbumItem(it.optString("id"), it.optString("name"), it.optString("artist"), it.optString("art").ifBlank { null }, it.optInt("year"))
    }
    fun artists(j: JSONObject?): List<ArtistItem> = (j?.optJSONArray("artists") ?: JSONArray()).objs().map {
        ArtistItem(it.optString("id"), it.optString("name"), it.optString("art").ifBlank { null }, it.optInt("albums"))
    }
    fun playlists(j: JSONObject?): List<PlaylistItem> = (j?.optJSONArray("playlists") ?: JSONArray()).objs().map {
        PlaylistItem(it.optString("id"), it.optString("name"), it.optInt("count"), it.optString("art").ifBlank { null })
    }

    // ---------------------------------------------------------------- pairing

    var pairId by mutableStateOf<String?>(null)
    var pairError by mutableStateOf<String?>(null)

    fun startPair() {
        pairError = null
        send("pair/start", mapOf("device" to deviceName())) { r -> pairId = r.optString("id").ifBlank { null } }
    }

    fun finishPair(code: String) {
        val id = pairId ?: return
        send("pair/finish", mapOf("id" to id, "code" to code)) { r ->
            if (r.optBoolean("ok")) {
                val t = tv!!.copy(token = r.optString("token"), name = r.optString("name", tv!!.name))
                store.upsert(t); tvs = store.tvs(); tv = t; pairId = null; pairError = null
                toast = "Paired with ${t.name}"
            } else pairError = r.optString("error", "Try again")
        }
    }

    /** The phone's own name (Settings › About), else maker and model. */
    private fun deviceName(): String = runCatching {
        android.provider.Settings.Global.getString(ctx.contentResolver, "device_name")
    }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: listOf(android.os.Build.MANUFACTURER.replaceFirstChar { it.uppercase() }, android.os.Build.MODEL).joinToString(" ")

    /** Opened from the TV's web page: matazonic://connect?host=…&port=… */
    fun openLink(host: String, port: Int) {
        val known = tvs.firstOrNull { it.host == host && it.port == port }
        if (known != null) { select(known); return }
        scope.launch {
            val n = TvClient.hello(host, port) ?: run { toast = "Couldn't find Matazonic at $host"; return@launch }
            select(TvDevice(n, host, port))
        }
    }
}
