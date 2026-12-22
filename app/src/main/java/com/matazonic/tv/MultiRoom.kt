package com.matazonic.tv

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.net.URLEncoder

/** Another Matazonic TV on the Wi-Fi. [token] is set once this TV has been linked to it. */
data class RoomTv(val base: String, val name: String, val token: String = "")

/**
 * Multi-room: link other Matazonic TVs (once, with a code shown on that TV), then move what's playing there,
 * or play on both at once with this TV keeping the other in step.
 */
object Rooms {
    private var appCtx: Context? = null
    private val http get() = Subsonic.http
    private val json = "application/json".toMediaType()
    val found = mutableStateListOf<RoomTv>()
    /** TVs playing along with this one. */
    val together = mutableStateListOf<RoomTv>()
    private var syncJob: Job? = null
    private val scope = MainScope()

    fun init(ctx: Context) { appCtx = ctx.applicationContext }
    private fun sp() = appCtx!!.getSharedPreferences("matazonic_rooms", Context.MODE_PRIVATE)

    fun linked(): List<RoomTv> = sp().getStringSet("tvs", emptySet())!!.mapNotNull { e ->
        e.split("|", limit = 3).takeIf { it.size == 3 }?.let { RoomTv(it[0], it[1], it[2]) }
    }.sortedBy { it.name }

    private fun saveLinked(list: List<RoomTv>) = sp().edit().putStringSet("tvs", list.map { "${it.base}|${it.name}|${it.token}" }.toSet()).apply()
    fun forget(tv: RoomTv) { saveLinked(linked().filter { it.base != tv.base }); together.removeAll { it.base == tv.base } }

    private fun get(tv: RoomTv, path: String): JSONObject {
        val req = Request.Builder().url(tv.base + path).apply { if (tv.token.isNotBlank()) header("X-Matazonic-Token", tv.token) }.build()
        return http.newCall(req).execute().use { JSONObject(it.body?.string().orEmpty().ifBlank { "{}" }) }
    }

    // ---------------------------------------------------------------- finding other TVs

    private var nsd: NsdManager? = null
    private var listener: NsdManager.DiscoveryListener? = null

    fun startLooking(ctx: Context) {
        stopLooking()
        found.clear()
        val me = PhoneRemote.localIp()
        val m = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    m.resolveService(i, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(i: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(r: NsdServiceInfo) {
                            val ip = r.host?.hostAddress ?: return
                            if (ip == me || ip.contains(":")) return
                            val tv = RoomTv("http://$ip:${r.port}", r.serviceName.removePrefix("Matazonic ").ifBlank { ip })
                            scope.launch { if (found.none { it.base == tv.base }) found.add(tv) }
                        }
                    })
                }
            }
        }
        runCatching { m.discoverServices("_matazonic._tcp.", NsdManager.PROTOCOL_DNS_SD, l) }
        nsd = m; listener = l
    }

    fun stopLooking() { runCatching { listener?.let { nsd?.stopServiceDiscovery(it) } }; listener = null }

    // ---------------------------------------------------------------- linking

    /** Asks the other TV to show a code. Returns the pairing id. */
    suspend fun startLink(tv: RoomTv): String = withContext(Dispatchers.IO) {
        get(tv, "/api/v1/pair/start?device=" + URLEncoder.encode(RemoteApi.tvName(), "UTF-8")).getString("id")
    }

    suspend fun finishLink(tv: RoomTv, id: String, code: String): String? = withContext(Dispatchers.IO) {
        val j = get(tv, "/api/v1/pair/finish?id=$id&code=$code")
        if (!j.optBoolean("ok")) return@withContext j.optString("error", "Wrong code")
        saveLinked(linked().filter { it.base != tv.base } + tv.copy(token = j.getString("token")))
        null
    }

    // ---------------------------------------------------------------- playing elsewhere

    private fun snapshot(): JSONObject? {
        val c = PlayerConn.controller ?: return null
        val songs = PlayerConn.queueSongs()
        if (songs.isEmpty()) return null
        val cur = PlayerConn.current?.id
        val index = songs.indexOfFirst { it.id == cur }.coerceAtLeast(0)
        return JSONObject().put("songs", JSONArray().apply { songs.forEach { put(it.toJson()) } })
            .put("index", index).put("pos", c.currentPosition).put("play", c.isPlaying)
    }

    private suspend fun send(tv: RoomTv, body: JSONObject): String? = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(tv.base + "/api/v1/room/play").header("X-Matazonic-Token", tv.token)
                .post(body.toString().toRequestBody(json)).build()
            http.newCall(req).execute().use { r -> JSONObject(r.body?.string().orEmpty().ifBlank { "{}" }) }
        }.fold({ if (it.optBoolean("ok")) null else it.optString("error", "That TV said no") }, { "Couldn't reach ${tv.name}" })
    }

    /** Hands the music over: it carries on there and stops here. */
    fun moveTo(tv: RoomTv) {
        val body = snapshot() ?: run { PlayerConn.toast = "Nothing playing to move"; return }
        scope.launch {
            val err = send(tv, body)
            if (err == null) { PlayerConn.controller?.pause(); PlayerConn.toast = "Now playing on ${tv.name}" } else PlayerConn.toast = err
        }
    }

    /** Plays the same thing on both TVs, with this one keeping the other in step. */
    fun playTogether(tv: RoomTv) {
        val body = snapshot() ?: run { PlayerConn.toast = "Play something first"; return }
        scope.launch {
            val err = send(tv, body)
            if (err != null) { PlayerConn.toast = err; return@launch }
            if (together.none { it.base == tv.base }) together.add(tv)
            PlayerConn.toast = "Playing together with ${tv.name}"
            startSync()
        }
    }

    fun stopTogether() { together.clear(); syncJob?.cancel(); syncJob = null }

    private fun startSync() {
        if (syncJob?.isActive == true) return
        syncJob = scope.launch {
            while (isActive && together.isNotEmpty()) {
                delay(3000)
                val c = PlayerConn.controller ?: continue
                val mine = PlayerConn.current?.id ?: continue
                val playing = c.isPlaying
                together.toList().forEach { tv ->
                    val t0 = System.currentTimeMillis()
                    val st = withContext(Dispatchers.IO) { runCatching { get(tv, "/api/v1/state") }.getOrNull() } ?: return@forEach
                    val rtt = System.currentTimeMillis() - t0
                    val myPos = c.currentPosition
                    withContext(Dispatchers.IO) {
                        runCatching {
                            if (st.optString("id") != mine) {
                                // A different song (skipped here, or the queue changed): send the whole queue again.
                                snapshot()?.let { send(tv, it) }
                                return@runCatching
                            }
                            if (st.optBoolean("playing") != playing) get(tv, "/api/v1/cmd?c=toggle")
                            val drift = (myPos + rtt / 2) - st.optLong("pos")
                            if (playing && kotlin.math.abs(drift) > 900) get(tv, "/api/v1/cmd?c=seek&i=${myPos + rtt}")
                        }
                    }
                }
            }
        }
    }

    /** On the receiving TV: play the queue another TV sent. Called on a background thread. */
    fun receive(body: String, main: android.os.Handler): String {
        val api = PlayerConn.api ?: return JSONObject().put("ok", false).put("error", "That TV isn't signed in").toString()
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return JSONObject().put("ok", false).put("error", "Bad request").toString()
        val arr = o.optJSONArray("songs") ?: JSONArray()
        val songs = (0 until arr.length()).map { Song.fromJson(arr.getJSONObject(it)) }
        if (songs.isEmpty()) return JSONObject().put("ok", false).put("error", "Nothing to play").toString()
        val index = o.optInt("index").coerceIn(0, songs.lastIndex)
        val pos = o.optLong("pos")
        val play = o.optBoolean("play", true)
        main.post {
            PlayerConn.play(api, songs, index)
            main.postDelayed({
                PlayerConn.controller?.let { c -> c.seekTo(index, pos + 600); if (!play) c.pause() }
            }, 600)
        }
        return JSONObject().put("ok", true).toString()
    }
}

// ---------------------------------------------------------------- Settings › Connections

@Composable
fun MultiRoomSettings() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var linked by remember { mutableStateOf(Rooms.linked()) }
    var linking by remember { mutableStateOf<Pair<RoomTv, String>?>(null) }
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { Rooms.startLooking(ctx); onDispose { Rooms.stopLooking() } }
    val unlinked = Rooms.found.filter { f -> linked.none { it.base == f.base } }

    SettingsSection(
        "Other TVs (multi-room)",
        "Link other TVs running Matazonic on this Wi-Fi, then move what's playing to one of them, or play on both at once in sync. Each TV needs the phone remote switched on.",
    ) {
        if (Rooms.together.isNotEmpty()) {
            Text("Playing together with " + Rooms.together.joinToString { it.name }, color = Cyan, fontSize = 17.sp, modifier = Modifier.padding(end = 8.dp))
            Pill("Stop playing together") { Rooms.stopTogether() }
        }
        if (linked.isEmpty() && unlinked.isEmpty()) Text("Looking for other TVs…", color = Muted, fontSize = 16.sp)
        msg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
    }
    Column(Modifier.padding(start = 24.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        linked.forEach { tv ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tv.name, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(220.dp))
                Pill("Move music there") { Rooms.moveTo(tv) }
                Pill(if (Rooms.together.any { it.base == tv.base }) "Playing together" else "Play there too", selected = Rooms.together.any { it.base == tv.base }) { Rooms.playTogether(tv) }
                Pill("Forget") { Rooms.forget(tv); linked = Rooms.linked() }
            }
        }
        unlinked.forEach { tv ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(tv.name, color = Ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(220.dp))
                if (linking?.first?.base == tv.base) {
                    SettingsField("Code shown on ${tv.name}", code) { v -> code = v.filter { it.isDigit() }.take(4) }
                    Pill("Link") {
                        val (t, id) = linking ?: return@Pill
                        scope.launch {
                            val err = runCatching { Rooms.finishLink(t, id, code) }.getOrElse { "Couldn't reach ${t.name}" }
                            if (err == null) { msg = "Linked to ${t.name}"; linking = null; code = ""; linked = Rooms.linked() } else msg = err
                        }
                    }
                    Pill("Cancel") { linking = null; code = "" }
                } else Pill("Link this TV") {
                    scope.launch {
                        runCatching { Rooms.startLink(tv) }
                            .onSuccess { linking = tv to it; msg = "A code is showing on ${tv.name}. Type it here." }
                            .onFailure { msg = "Couldn't reach ${tv.name}. Is its phone remote switched on?" }
                    }
                }
            }
        }
    }
}
