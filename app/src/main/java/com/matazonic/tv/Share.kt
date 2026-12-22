package com.matazonic.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.sp
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Copy the whole Matazonic setup (profiles, logins, themes, settings) from one TV to another on the same Wi-Fi. */
object ShareSetup {
    /** Code the other TV must type, while sharing is switched on. */
    var code by mutableStateOf<String?>(null)
    var until by mutableStateOf(0L)
    @Volatile private var wrong = 0

    val active: Boolean get() = code != null && System.currentTimeMillis() < until

    fun start(ctx: Context) {
        PhoneRemote.start(ctx)
        code = (100000..999999).random().toString()
        until = System.currentTimeMillis() + 10 * 60_000L
        wrong = 0
    }

    fun stop() { code = null }

    fun export(ctx: Context): String {
        val ids = Profiles.ids(ctx)
        val profiles = JSONObject()
        ids.forEach { profiles.put(it, Prefs(ctx, it).export()) }
        return JSONObject()
            .put("ids", JSONArray(ids)).put("active", Profiles.active(ctx)).put("artCache", Profiles.artCacheMb(ctx))
            .put("profiles", profiles).toString()
    }

    /** Called by the phone-remote web server. Returns null when the code is wrong or sharing is off. */
    fun answer(ctx: Context, given: String): String? {
        val c = code
        if (c == null || !active) return null
        if (given != c) { if (++wrong >= 5) stop(); return null }
        stop()
        return export(ctx)
    }

    fun import(ctx: Context, json: String) {
        val o = JSONObject(json)
        val ids = o.getJSONArray("ids").let { a -> (0 until a.length()).map { a.getString(it) } }
        val profiles = o.getJSONObject("profiles")
        ids.forEach { id -> profiles.optJSONObject(id)?.let { Prefs(ctx, id).import(it) } }
        val sp = ctx.applicationContext.getSharedPreferences("matazonic_profiles", Context.MODE_PRIVATE)
        sp.edit().putString("ids", ids.joinToString(",")).putString("active", o.optString("active", ids.first()))
            .putInt("artCache", o.optInt("artCache", 250)).commit()
    }

    // ------------------------------------------------------------ finding the other TV

    data class Found(val ip: String, val name: String)

    private val quick = OkHttpClient.Builder()
        .connectTimeout(600, TimeUnit.MILLISECONDS).readTimeout(1500, TimeUnit.MILLISECONDS).build()

    /** Looks for Matazonic TVs that are sharing, on this Wi-Fi network. */
    suspend fun scan(): List<Found> = withContext(Dispatchers.IO) {
        val me = PhoneRemote.localIp() ?: return@withContext emptyList()
        val prefix = me.substringBeforeLast('.')
        val gate = Semaphore(40)
        coroutineScope {
            (1..254).map { "$prefix.$it" }.filter { it != me }.map { ip ->
                async {
                    gate.withPermit {
                        runCatching {
                            quick.newCall(Request.Builder().url("http://$ip:${PhoneRemote.PORT}/api/share/hello").build()).execute().use { r ->
                                val j = JSONObject(r.body?.string() ?: "{}")
                                if (j.optBoolean("sharing")) Found(ip, j.optString("name", ip)) else null
                            }
                        }.getOrNull()
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    /** Fetches the setup from another TV. Throws with a readable message on failure. */
    suspend fun fetch(ip: String, code: String): String = withContext(Dispatchers.IO) {
        quick.newBuilder().readTimeout(8, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url("http://$ip:${PhoneRemote.PORT}/api/share/get?code=$code").build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful || !body.contains("\"profiles\"")) throw Exception("Wrong code, or sharing has stopped on the other TV")
                body
            }
    }
}

/** On the new TV: find the TV that's sharing, type its code, copy everything over. */
@androidx.compose.runtime.Composable
fun CopySetupDialog(onDismiss: () -> Unit, onCopied: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var found by androidx.compose.runtime.remember { mutableStateOf<List<ShareSetup.Found>?>(null) }
    var pick by androidx.compose.runtime.remember { mutableStateOf<ShareSetup.Found?>(null) }
    var status by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    var round by androidx.compose.runtime.remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(round) { found = null; found = ShareSetup.scan() }

    val p = pick
    if (p != null && status == null) {
        PinDialog("Enter the code", "Shown on ${p.name}", { pick = null }, length = 6) { code ->
            status = "Copying…"
            scope.launch {
                runCatching { ShareSetup.import(ctx, ShareSetup.fetch(p.ip, code)) }
                    .onSuccess { status = "Copied! Restarting…"; kotlinx.coroutines.delay(800); onCopied() }
                    .onFailure { status = it.message ?: "Couldn't copy"; kotlinx.coroutines.delay(2500); status = null; pick = null }
            }
            null
        }
        return
    }
    MenuDialog("Copy from another TV", status ?: "On the other TV: Settings → Copy to another TV → Share this setup", onDismiss) {
        val list = found
        when {
            status != null -> {}
            list == null -> androidx.compose.material3.Text("Looking for TVs on this Wi-Fi…", color = Muted, fontSize = 16.sp)
            list.isEmpty() -> {
                androidx.compose.material3.Text("No TV is sharing right now. Turn on sharing on the other TV, then search again.", color = Muted, fontSize = 16.sp)
                MenuItem("Search again") { round++ }
            }
            else -> list.forEach { f -> MenuItem(f.name) { pick = f } }
        }
        MenuItem("Cancel", onClick = onDismiss)
    }
}

/** Looks for a Navidrome server on this Wi-Fi, so home listening doesn't go out over the internet. */
object NavidromeFinder {
    private val quick = OkHttpClient.Builder()
        .connectTimeout(500, TimeUnit.MILLISECONDS).readTimeout(2, TimeUnit.SECONDS).build()

    suspend fun scan(ports: List<Int> = listOf(4533, 80, 8080)): List<String> = withContext(Dispatchers.IO) {
        val me = PhoneRemote.localIp() ?: return@withContext emptyList()
        val prefix = me.substringBeforeLast('.')
        val gate = Semaphore(48)
        coroutineScope {
            (1..254).map { "$prefix.$it" }.filter { it != me }.flatMap { ip -> ports.map { ip to it } }.map { (ip, port) ->
                async {
                    gate.withPermit {
                        val host = if (port == 80) "http://$ip" else "http://$ip:$port"
                        listOf("", "/music", "/navidrome").firstNotNullOfOrNull { path ->
                            runCatching {
                                quick.newCall(Request.Builder().url("$host$path/rest/ping?f=json&c=Matazonic&v=1.16.1").build()).execute().use { r ->
                                    if ((r.body?.string() ?: "").contains("subsonic-response")) "$host$path" else null
                                }
                            }.getOrNull()
                        }
                    }
                }
            }.awaitAll().filterNotNull().distinct()
        }
    }
}
