package com.matazonic.watch

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val Pink = Color(0xFFFF2975)
private val Cyan = Color(0xFF7EE8FF)
private val Panel = Color(0xFF2B1555)
private val Muted = Color(0xFFB7A8D6)

/** The TV this watch controls; token is set once paired. */
data class Tv(val name: String, val base: String, val token: String = "")

class Saved(ctx: Context) {
    private val sp = ctx.getSharedPreferences("watch", Context.MODE_PRIVATE)
    var tv: Tv?
        get() = sp.getString("base", null)?.let { Tv(sp.getString("name", "TV") ?: "TV", it, sp.getString("token", "") ?: "") }
        set(v) { sp.edit().putString("base", v?.base).putString("name", v?.name).putString("token", v?.token).apply() }
}

/** Talks to the TV over the watch's own Wi-Fi (bound below), so it works without the phone. */
class Net {
    var network: Network? = null
    private val http: OkHttpClient get() = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
        .apply { network?.let { socketFactory(it.socketFactory) } }.build()

    suspend fun get(tv: Tv, path: String, params: Map<String, Any?> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        val b = "${tv.base}/api/v1/$path".toHttpUrlOrNull()!!.newBuilder()
        params.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v.toString()) }
        val req = Request.Builder().url(b.build()).apply { if (tv.token.isNotBlank()) header("X-Matazonic-Token", tv.token) }.build()
        http.newCall(req).execute().use { JSONObject(it.body?.string().orEmpty().ifBlank { "{}" }) }
    }
}

class MainActivity : ComponentActivity() {
    private val net = Net()
    private var wifiCallback: ConnectivityManager.NetworkCallback? = null
    private var wifiReady by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { WatchApp(Saved(this), net, wifiReady) } }
    }

    // Wear OS normally sends traffic through the phone over Bluetooth, which can't reach the TV.
    // Ask for the watch's Wi-Fi while the app is open, and use it for everything.
    override fun onStart() {
        super.onStart()
        val cm = getSystemService(ConnectivityManager::class.java)
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { net.network = network; wifiReady = true }
            override fun onLost(network: Network) { if (net.network == network) { net.network = null; wifiReady = false } }
        }
        runCatching { cm.requestNetwork(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), cb) }
        wifiCallback = cb
    }

    override fun onStop() {
        val cm = getSystemService(ConnectivityManager::class.java)
        wifiCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        wifiCallback = null; net.network = null; wifiReady = false
        super.onStop()
    }
}

@Composable
fun WatchApp(saved: Saved, net: Net, wifiReady: Boolean) {
    var tv by remember { mutableStateOf(saved.tv) }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF0B0420), Color(0xFF2A0B4A))))) {
        val t = tv
        when {
            !wifiReady -> Message("Turning on Wi-Fi…", "Your watch connects straight to the TV over your home Wi-Fi.")
            t == null || t.token.isBlank() -> PairScreen(net, t) { saved.tv = it; tv = it }
            else -> RemoteScreen(net, t) { saved.tv = null; tv = null }
        }
    }
}

@Composable
fun Message(title: String, body: String) {
    Column(Modifier.fillMaxSize().padding(22.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(body, color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Find a TV on the Wi-Fi, then type the code it shows. */
@Composable
fun PairScreen(net: Net, chosen: Tv?, onPaired: (Tv) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val found = remember { mutableStateListOf<Tv>() }
    var picked by remember { mutableStateOf(chosen) }
    var pairId by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val m = ctx.getSystemService(NsdManager::class.java)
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
                            if (ip.contains(":")) return
                            val tv = Tv(r.serviceName.removePrefix("Matazonic ").ifBlank { ip }, "http://$ip:${r.port}")
                            scope.launch { if (found.none { it.base == tv.base }) found.add(tv) }
                        }
                    })
                }
            }
        }
        runCatching { m.discoverServices("_matazonic._tcp.", NsdManager.PROTOCOL_DNS_SD, l) }
        try { while (isActive) delay(1000) } finally { runCatching { m.stopServiceDiscovery(l) } }
    }

    val p = picked
    if (p != null && pairId != null) {
        // Number pad for the 4-digit code shown on the TV.
        Column(Modifier.fillMaxSize().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(msg ?: "Code on ${p.name}", color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 30.dp))
            Text(code.padEnd(4, '·'), color = Cyan, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
            Spacer(Modifier.height(2.dp))
            listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("⌫", "0", "✓")).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { k ->
                        Button(
                            onClick = {
                                when (k) {
                                    "⌫" -> code = code.dropLast(1)
                                    "✓" -> if (code.length == 4) scope.launch {
                                        val j = runCatching { net.get(p, "pair/finish", mapOf("id" to pairId, "code" to code)) }.getOrNull()
                                        if (j?.optBoolean("ok") == true) onPaired(p.copy(token = j.getString("token"))) else { msg = "Wrong code, try again"; code = "" }
                                    }
                                    else -> if (code.length < 4) code += k
                                }
                            },
                            modifier = Modifier.size(width = 44.dp, height = 30.dp),
                            colors = ButtonDefaults.buttonColors(backgroundColor = if (k == "✓") Pink else Panel),
                        ) { Text(k, fontSize = 14.sp, color = Color.White) }
                    }
                }
                Spacer(Modifier.height(3.dp))
            }
        }
        return
    }
    ScalingLazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        item { Text("Pick your TV", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
        item { Text(msg ?: if (found.isEmpty()) "Looking on your Wi-Fi…" else "Its phone remote must be on", color = Muted, fontSize = 11.sp, textAlign = TextAlign.Center) }
        items(found) { tv ->
            Chip(
                onClick = {
                    picked = tv
                    scope.launch {
                        val j = runCatching { net.get(tv, "pair/start", mapOf("device" to "Watch")) }.getOrNull()
                        if (j?.has("id") == true) { pairId = j.getString("id"); msg = null } else msg = "Couldn't reach ${tv.name}"
                    }
                },
                label = { Text(tv.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = ChipDefaults.chipColors(backgroundColor = Panel),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Now playing, with play/pause, skip and volume (the crown turns the volume too). */
@Composable
fun RemoteScreen(net: Net, tv: Tv, onForget: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var loved by remember { mutableStateOf(false) }
    var reachable by remember { mutableStateOf(true) }
    var paired by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    fun cmd(c: String) = scope.launch { runCatching { net.get(tv, "cmd", mapOf("c" to c)) } }

    LaunchedEffect(tv) {
        while (isActive) {
            runCatching { net.get(tv, "state") }
                .onSuccess { j ->
                    reachable = true; paired = j.optBoolean("paired", true)
                    title = j.optString("title"); artist = j.optString("artist")
                    playing = j.optBoolean("playing"); loved = j.optBoolean("loved")
                }
                .onFailure { reachable = false }
            delay(2000)
        }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    // The TV forgot this watch (Forget paired phones on the TV): go back to pairing.
    LaunchedEffect(paired) { if (!paired) onForget() }
    if (menu) {
        ScalingLazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Text(tv.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            item { Chip(onClick = { cmd("love"); menu = false }, label = { Text(if (loved) "Unfavourite" else "Favourite") }, colors = ChipDefaults.chipColors(backgroundColor = Panel), modifier = Modifier.fillMaxWidth()) }
            item { Chip(onClick = { cmd("shuffle"); menu = false }, label = { Text("Shuffle on/off") }, colors = ChipDefaults.chipColors(backgroundColor = Panel), modifier = Modifier.fillMaxWidth()) }
            item { Chip(onClick = { cmd("mute"); menu = false }, label = { Text("Mute") }, colors = ChipDefaults.chipColors(backgroundColor = Panel), modifier = Modifier.fillMaxWidth()) }
            item { Chip(onClick = onForget, label = { Text("Use another TV") }, colors = ChipDefaults.chipColors(backgroundColor = Panel), modifier = Modifier.fillMaxWidth()) }
            item { Chip(onClick = { menu = false }, label = { Text("Back") }, colors = ChipDefaults.chipColors(backgroundColor = Pink), modifier = Modifier.fillMaxWidth()) }
        }
        return
    }
    var turned by remember { mutableStateOf(0f) }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)
            .onRotaryScrollEvent { e ->
                turned += e.verticalScrollPixels
                while (turned > 60f) { cmd("volup"); turned -= 60f }
                while (turned < -60f) { cmd("voldown"); turned += 60f }
                true
            }
            .focusRequester(focus).focusable(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Chip(
            onClick = { menu = true },
            label = { Text(if (reachable) tv.name else "Can't reach ${tv.name}", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            colors = ChipDefaults.chipColors(backgroundColor = Color.Transparent, contentColor = if (reachable) Cyan else Pink),
            modifier = Modifier.height(30.dp),
        )
        Text(title.ifBlank { "Nothing playing" }, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Text(artist, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(onClick = { cmd("prev") }, Modifier.size(42.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Panel)) { Glyph("prev", 16.dp) }
            Button(onClick = { playing = !playing; cmd("toggle") }, Modifier.size(56.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Pink)) { Glyph(if (playing) "pause" else "play", 22.dp) }
            Button(onClick = { cmd("next") }, Modifier.size(42.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Panel)) { Glyph("next", 16.dp) }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { cmd("voldown") }, Modifier.size(width = 52.dp, height = 30.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Panel)) { Text("Vol −", fontSize = 11.sp) }
            Button(onClick = { cmd("volup") }, Modifier.size(width = 52.dp, height = 30.dp), colors = ButtonDefaults.buttonColors(backgroundColor = Panel)) { Text("Vol +", fontSize = 11.sp) }
        }
    }
}

/** Play, pause and skip icons drawn directly, as watch fonts often lack the media symbols. */
@Composable
fun Glyph(kind: String, size: androidx.compose.ui.unit.Dp) {
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val w = this.size.width; val h = this.size.height
        fun tri(x0: Float, x1: Float) = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * x0, h * 0.15f); lineTo(w * x1, h * 0.5f); lineTo(w * x0, h * 0.85f); close()
        }
        fun bar(x: Float, wd: Float) = drawRect(Color.White, androidx.compose.ui.geometry.Offset(w * x, h * 0.15f), androidx.compose.ui.geometry.Size(w * wd, h * 0.7f))
        when (kind) {
            "play" -> drawPath(tri(0.25f, 0.85f), Color.White)
            "pause" -> { bar(0.22f, 0.2f); bar(0.58f, 0.2f) }
            "next" -> { drawPath(tri(0.12f, 0.68f), Color.White); bar(0.72f, 0.14f) }
            "prev" -> { bar(0.14f, 0.14f); drawPath(androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.88f, h * 0.15f); lineTo(w * 0.32f, h * 0.5f); lineTo(w * 0.88f, h * 0.85f); close() }, Color.White) }
        }
    }
}
