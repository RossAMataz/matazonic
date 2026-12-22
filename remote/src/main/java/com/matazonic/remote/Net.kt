package com.matazonic.remote

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/** A Matazonic TV this phone knows about. token = null until paired. */
data class TvDevice(val name: String, val host: String, val port: Int = 8484, val token: String? = null) {
    val base get() = "http://$host:$port"
    val key get() = "$host:$port"
}

/** Saved TVs, the one in use, and settings. */
class Store(context: Context) {
    private val sp = context.getSharedPreferences("remote", Context.MODE_PRIVATE)

    fun tvs(): List<TvDevice> = runCatching {
        val a = JSONArray(sp.getString("tvs", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            TvDevice(o.getString("name"), o.getString("host"), o.optInt("port", 8484), o.optString("token").ifBlank { null })
        }
    }.getOrDefault(emptyList())

    fun save(list: List<TvDevice>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("name", it.name).put("host", it.host).put("port", it.port).put("token", it.token ?: "")) }
        sp.edit().putString("tvs", a.toString()).apply()
    }

    fun upsert(tv: TvDevice) = save(tvs().filter { it.key != tv.key } + tv)
    fun remove(tv: TvDevice) { save(tvs().filter { it.key != tv.key }); if (current == tv.key) current = null }

    var current: String?
        get() = sp.getString("current", null)
        set(v) = sp.edit().putString("current", v).apply()

    var volumeKeys: Boolean
        get() = sp.getBoolean("volumeKeys", true)
        set(v) = sp.edit().putBoolean("volumeKeys", v).apply()

    var name: String
        get() = sp.getString("name", "") ?: ""
        set(v) = sp.edit().putString("name", v).apply()

    /** TV controls in the notification shade while the app is in the background. */
    var notifyControls: Boolean
        get() = sp.getBoolean("notifyControls", true)
        set(v) = sp.edit().putBoolean("notifyControls", v).apply()
}

class TvError(msg: String) : Exception(msg)

/** Talks to one TV's Matazonic. */
class TvClient(val tv: TvDevice) {
    suspend fun get(path: String, params: Map<String, Any?> = emptyMap()): JSONObject = withContext(Dispatchers.IO) {
        val b = "${tv.base}/api/v1/$path".toHttpUrlOrNull()!!.newBuilder()
        params.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v.toString()) }
        val req = Request.Builder().url(b.build()).apply { tv.token?.let { header("X-Matazonic-Token", it) } }.build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw TvError("TV answered ${r.code}")
            JSONObject(r.body?.string() ?: "{}")
        }
    }

    fun art(path: String?): String? = if (path.isNullOrBlank()) null else tv.base + path

    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()
        private val quick = OkHttpClient.Builder()
            .connectTimeout(700, TimeUnit.MILLISECONDS).readTimeout(1500, TimeUnit.MILLISECONDS).build()

        /** Checks an address is a Matazonic TV; returns its name. */
        suspend fun hello(host: String, port: Int = 8484, fast: Boolean = false): String? = withContext(Dispatchers.IO) {
            runCatching {
                (if (fast) quick else http).newCall(Request.Builder().url("http://$host:$port/api/v1/hello").build()).execute().use { r ->
                    val j = JSONObject(r.body?.string() ?: "{}")
                    if (j.optString("app") == "matazonic") j.optString("name", host) else null
                }
            }.getOrNull()
        }
    }
}

/** Finds Matazonic TVs on the Wi-Fi: network service discovery first, then a quick sweep of the network. */
object Discovery {
    fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    suspend fun scan(context: Context): List<TvDevice> = coroutineScope {
        val nsd = async { nsdFind(context) }
        val sweep = async { sweep() }
        (nsd.await() + sweep.await()).distinctBy { it.key }
    }

    private suspend fun nsdFind(context: Context): List<TvDevice> = withContext(Dispatchers.IO) {
        val found = java.util.concurrent.ConcurrentHashMap<String, TvDevice>()
        val m = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                runCatching {
                    m.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
                        override fun onServiceResolved(s: NsdServiceInfo) {
                            val host = s.host?.hostAddress ?: return
                            if (s.host !is Inet4Address) return
                            found[host] = TvDevice(s.serviceName.removePrefix("Matazonic ").ifBlank { host }, host, s.port)
                        }
                    })
                }
            }
        }
        runCatching { m.discoverServices("_matazonic._tcp.", NsdManager.PROTOCOL_DNS_SD, listener) }
        kotlinx.coroutines.delay(3500)
        runCatching { m.stopServiceDiscovery(listener) }
        found.values.toList()
    }

    private suspend fun sweep(): List<TvDevice> = withContext(Dispatchers.IO) {
        val me = localIp() ?: return@withContext emptyList()
        val prefix = me.substringBeforeLast('.')
        val gate = Semaphore(48)
        coroutineScope {
            (1..254).map { "$prefix.$it" }.filter { it != me }.map { ip ->
                async { gate.withPermit { TvClient.hello(ip, fast = true)?.let { TvDevice(it, ip) } } }
            }.awaitAll().filterNotNull()
        }
    }
}
