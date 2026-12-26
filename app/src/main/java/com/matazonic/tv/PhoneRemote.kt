package com.matazonic.tv

import android.content.Context
import android.graphics.Bitmap
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** A tiny web page on the TV that any phone on the same Wi-Fi can open to control playback. */
object PhoneRemote {
    const val PORT = 8484
    var address by mutableStateOf<String?>(null)
    private var server: ServerSocket? = null
    private val main = Handler(Looper.getMainLooper())
    private var audio: AudioManager? = null
    private var appCtx: Context? = null
    /** Party mode: guests can search the library and add songs from their phones. */
    @Volatile var party = false
    private val found = java.util.concurrent.ConcurrentHashMap<String, Song>()

    // Cover art is fetched by the TV and passed on, so the phone page never sees the server login token.
    private val arts = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 400
    }
    private val artHttp by lazy {
        okhttp3.OkHttpClient.Builder().addInterceptor(BookAuth).connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    }

    private fun artLink(real: String?): String {
        if (real.isNullOrBlank()) return ""
        val key = java.security.MessageDigest.getInstance("SHA-1").digest(real.toByteArray())
            .joinToString("") { "%02x".format(it) }.take(20)
        synchronized(arts) { arts[key] = real }
        return "/art/$key"
    }

    fun start(context: Context) {
        if (server != null) return
        appCtx = context.applicationContext
        audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        RemoteApi.init(context)
        val ss = runCatching { ServerSocket(PORT) }.getOrNull() ?: return
        server = ss
        address = localIp()?.let { "http://$it:$PORT" }
        advertise(context)
        thread(isDaemon = true, name = "phone-remote") {
            while (!ss.isClosed) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(s) }; runCatching { s.close() } }
            }
        }
    }

    // Lets Matazonic Remote find this TV on the Wi-Fi (Android's network service discovery).
    private var nsd: android.net.nsd.NsdManager? = null
    private var nsdListener: android.net.nsd.NsdManager.RegistrationListener? = null

    private fun advertise(context: Context) {
        runCatching {
            val m = context.applicationContext.getSystemService(Context.NSD_SERVICE) as android.net.nsd.NsdManager
            val info = android.net.nsd.NsdServiceInfo().apply {
                serviceName = "Matazonic ${RemoteApi.tvName()}".take(60)
                serviceType = "_matazonic._tcp."
                port = PORT
            }
            val l = object : android.net.nsd.NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: android.net.nsd.NsdServiceInfo) {}
                override fun onRegistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
                override fun onServiceUnregistered(i: android.net.nsd.NsdServiceInfo) {}
                override fun onUnregistrationFailed(i: android.net.nsd.NsdServiceInfo, e: Int) {}
            }
            m.registerService(info, android.net.nsd.NsdManager.PROTOCOL_DNS_SD, l)
            nsd = m; nsdListener = l
        }
    }

    fun stop() {
        runCatching { nsdListener?.let { nsd?.unregisterService(it) } }
        nsdListener = null
        runCatching { server?.close() }
        server = null
        address = null
    }

    fun localIp(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }?.hostAddress
    }.getOrNull()

    fun qr(text: String, size: Int = 360): Bitmap {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size)
        val px = IntArray(size * size) { i -> if (m[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
    }

    /** Reads the request line and headers byte by byte, so a request body can follow untouched. */
    private fun readHead(input: java.io.InputStream): List<String>? {
        val buf = java.io.ByteArrayOutputStream()
        var last4 = 0
        while (buf.size() < 16_384) {
            val b = input.read()
            if (b < 0) break
            buf.write(b)
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) break
        }
        if (buf.size() == 0) return null
        return buf.toString("ISO-8859-1").split("\r\n").filter { it.isNotEmpty() }
    }

    private fun handle(s: Socket) {
        val input = s.getInputStream()
        val head = readHead(input) ?: return
        val requestLine = head.first()
        var token: String? = null
        var length = 0L
        head.drop(1).forEach { l ->
            if (l.startsWith("X-Matazonic-Token:", ignoreCase = true)) token = l.substringAfter(":").trim()
            if (l.startsWith("Content-Length:", ignoreCase = true)) length = l.substringAfter(":").trim().toLongOrNull() ?: 0
        }
        val path = requestLine.split(" ").getOrNull(1) ?: "/"
        if (requestLine.startsWith("POST ") && path.startsWith("/api/v1/background")) { receiveBackground(s, input, token, length); return }
        if (requestLine.startsWith("POST ") && path.startsWith("/api/v1/room/play")) {
            val reply = if (RemoteApi.paired(token) == null) "{\"ok\":false,\"error\":\"not_paired\"}"
            else if (length <= 0 || length > 4_000_000) "{\"ok\":false,\"error\":\"Too big\"}"
            else {
                val bytes = ByteArray(length.toInt()); var read = 0
                while (read < bytes.size) { val n = input.read(bytes, read, bytes.size - read); if (n < 0) break; read += n }
                Rooms.receive(String(bytes, 0, read, Charsets.UTF_8), main)
            }
            val out = reply.toByteArray()
            s.getOutputStream().apply {
                write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray())
                write(out); flush()
            }
            return
        }
        if (path.startsWith("/art/")) { sendArt(s, path.removePrefix("/art/").substringBefore("?")); return }
        if (path.startsWith("/icon.png")) { sendIcon(s); return }
        val (body, type) = when {
            path.startsWith("/api/v1/") -> RemoteApi.handle(path, params(path), token ?: params(path)["t"], ::artLink) to "application/json"
            path.startsWith("/api/share/hello") ->
                JSONObject().put("app", "matazonic").put("sharing", ShareSetup.active).put("name", "${android.os.Build.MODEL} (${localIp()})").toString() to "application/json"
            path.startsWith("/api/share/get") ->
                (appCtx?.let { ShareSetup.answer(it, params(path)["code"].orEmpty()) } ?: "{\"ok\":false}") to "application/json"
            else -> page() to "text/html; charset=utf-8"
        }
        val bytes = body.toByteArray()
        val out = s.getOutputStream()
        out.write("HTTP/1.1 200 OK\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(bytes)
        out.flush()
    }

    /** A paired phone sends a picture to use as this TV's background (raw image bytes, up to 20 MB). */
    private fun receiveBackground(s: Socket, input: java.io.InputStream, token: String?, length: Long) {
        val ctx = appCtx
        val prefs = PlayerConn.currentPrefs
        val msg = when {
            RemoteApi.paired(token) == null -> JSONObject().put("ok", false).put("error", "not_paired")
            ctx == null || prefs == null -> JSONObject().put("ok", false).put("error", "Sign in on the TV first")
            length <= 0 || length > 20_000_000 -> JSONObject().put("ok", false).put("error", "Pictures up to 20 MB only")
            else -> {
                val bytes = ByteArray(length.toInt())
                var read = 0
                while (read < bytes.size) { val n = input.read(bytes, read, bytes.size - read); if (n < 0) break; read += n }
                val err = if (read < bytes.size) "The picture didn't arrive in full" else CustomBg.set(ctx, prefs) { bytes.inputStream() }
                if (err == null) main.post { PlayerConn.toast = "New background from your phone" }
                JSONObject().put("ok", err == null).apply { err?.let { put("error", it) } }
            }
        }
        val out = msg.toString().toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${out.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(out); flush()
        }
    }

    private var pageCache: String? = null
    private fun page(): String = pageCache ?: runCatching {
        appCtx!!.assets.open("remote.html").bufferedReader().use { it.readText() }
    }.getOrDefault(PAGE).also { pageCache = it }

    private fun sendIcon(s: Socket) {
        val out = s.getOutputStream()
        val bytes = runCatching { appCtx!!.resources.openRawResource(R.drawable.ic_launcher).use { it.readBytes() } }.getOrNull()
        if (bytes == null) out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        else {
            out.write("HTTP/1.1 200 OK\r\nContent-Type: image/png\r\nContent-Length: ${bytes.size}\r\nCache-Control: max-age=86400\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes)
        }
        out.flush()
    }

    private fun sendArt(s: Socket, key: String) {
        val out = s.getOutputStream()
        val real = synchronized(arts) { arts[key] }
        val img = real?.let { u ->
            runCatching {
                artHttp.newCall(okhttp3.Request.Builder().url(u).build()).execute().use { r ->
                    if (r.isSuccessful) (r.body?.bytes() to (r.header("Content-Type") ?: "image/jpeg")) else null
                }
            }.getOrNull()
        }
        val bytes = img?.first
        if (bytes == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        } else {
            out.write("HTTP/1.1 200 OK\r\nContent-Type: ${img.second}\r\nContent-Length: ${bytes.size}\r\nCache-Control: max-age=86400\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(bytes)
        }
        out.flush()
    }

    private fun params(path: String): Map<String, String> =
        path.substringAfter("?", "").split("&").mapNotNull { p ->
            p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to java.net.URLDecoder.decode(it[1], "UTF-8") }
        }.toMap()

    private fun search(q: String): String {
        val api = PlayerConn.api
        if (!party || api == null || q.isBlank()) return "[]"
        val songs = runCatching { kotlinx.coroutines.runBlocking { api.search(q).songs } }.getOrDefault(emptyList()).take(25)
        val arr = JSONArray()
        songs.forEach { s ->
            found[s.id] = s
            arr.put(JSONObject().put("id", s.id).put("title", s.title).put("artist", s.artist).put("album", s.album).put("art", artLink(api.coverUrl(s.coverArt, 120))))
        }
        return arr.toString()
    }

    private fun add(id: String, next: Boolean): String {
        val api = PlayerConn.api
        val song = found[id]
        if (!party || api == null || song == null) return "{\"ok\":false}"
        main.post {
            if (next) PlayerConn.playNext(api, listOf(song)) else PlayerConn.addToQueue(api, listOf(song))
            PlayerConn.toast = "🎉 Guest added ${song.title}"
        }
        return "{\"ok\":true}"
    }

    private fun state(): String {
        val p = PlayerConn
        val up = JSONArray()
        p.upNext.take(15).forEach { up.put(JSONObject().put("i", it.index).put("title", it.title).put("artist", it.artist).put("art", artLink(it.art))) }
        return JSONObject()
            .put("title", p.title).put("artist", p.artist).put("album", p.album).put("art", artLink(p.artUri))
            .put("playing", p.playingNow).put("pos", p.shownPosition).put("dur", p.shownDuration)
            .put("shuffle", p.shuffle).put("repeat", p.repeat).put("loved", p.current?.starred == true)
            .put("cast", Cast.active?.name ?: "").put("upNext", up).put("party", party)
            .toString()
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
            "shuffle" -> p.controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
            "repeat" -> p.controller?.let { it.repeatMode = (it.repeatMode + 1) % 3 }
            "love" -> p.toggleStar()
            "volup" -> audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
            "voldown" -> audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
        }
    }

    private val PAGE = """<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Matazonic remote</title><style>
body{margin:0;font-family:system-ui,sans-serif;background:#0b0420;color:#fff;text-align:center}
.bg{position:fixed;inset:0;background-size:cover;background-position:center;filter:blur(40px) brightness(.45);z-index:-1}
h1{font-size:18px;letter-spacing:4px;margin:18px 0 6px;background:linear-gradient(#fff,#7ee8ff 46%,#ff6ad5 54%,#b94cff);-webkit-background-clip:text;color:transparent}
img.art{width:min(72vw,320px);aspect-ratio:1;object-fit:cover;border-radius:16px;margin-top:10px;box-shadow:0 20px 50px #0008;background:#2b1555}
.t{font-size:22px;font-weight:800;margin:16px 16px 2px}.a{color:#ff9fe0;font-size:16px}.al{color:#c9bde6;font-size:13px;margin-top:2px}
.bar{height:6px;background:#ffffff33;border-radius:3px;margin:16px 24px 4px}.bar div{height:6px;background:#fff;border-radius:3px;width:0}
.tm{display:flex;justify-content:space-between;margin:0 24px;font-size:12px;color:#ddd}
.row{display:flex;justify-content:center;align-items:center;gap:12px;margin:14px 0}
button{border:0;border-radius:99px;background:#ffffff1f;color:#fff;font-size:15px;padding:12px 16px;min-width:52px}
button.big{background:#ff2975;font-size:26px;width:76px;height:76px}button.on{background:#ff2975}
ul{list-style:none;padding:0 14px;text-align:left;margin:10px 0 30px}li{display:flex;gap:10px;align-items:center;padding:8px;border-radius:10px}
li:active{background:#ffffff22}li img{width:42px;height:42px;border-radius:6px;object-fit:cover;background:#2b1555}li small{color:#bbb;display:block}
.cast{color:#7ee8ff;font-size:13px}
</style></head><body><div class="bg" id="bg"></div><h1>MATAZONIC</h1><div class="cast" id="cast"></div>
<img class="art" id="art" alt=""><div class="t" id="t">Nothing playing</div><div class="a" id="a"></div><div class="al" id="al"></div>
<div class="bar"><div id="p"></div></div><div class="tm"><span id="pos">0:00</span><span id="dur">0:00</span></div>
<div class="row"><button onclick="c('prev')">⏮</button><button onclick="c('back')">−10</button><button class="big" id="pp" onclick="c('toggle')">▶</button><button onclick="c('fwd')">+10</button><button onclick="c('next')">⏭</button></div>
<div class="row"><button id="sh" onclick="c('shuffle')">Shuffle</button><button id="rp" onclick="c('repeat')">Repeat</button><button id="lv" onclick="c('love')">♡</button></div>
<div class="row"><button onclick="c('voldown')">Vol −</button><button onclick="c('volup')">Vol +</button></div>
<div id="party" style="display:none;margin:6px 14px 0"><h3 style="margin:8px 0">🎉 Add a song</h3>
<input id="sq" placeholder="Search songs or artists" style="width:100%;box-sizing:border-box;padding:12px 14px;border-radius:12px;border:0;font-size:16px;background:#ffffff1f;color:#fff">
<ul id="res"></ul></div>
<h3 style="margin:8px 0 0">Up next</h3><ul id="q"></ul>
<script>
function f(ms){ms=Math.max(0,ms|0);var s=Math.floor(ms/1000);return Math.floor(s/60)+':'+('0'+s%60).slice(-2)}
function c(x,i){fetch('/api/cmd?c='+x+(i!=null?'&i='+i:'')).then(function(){setTimeout(u,300)})}
function u(){fetch('/api/state').then(function(r){return r.json()}).then(function(s){
 document.getElementById('t').textContent=s.title||'Nothing playing';document.getElementById('a').textContent=s.artist;document.getElementById('al').textContent=s.album;
 if(s.art){document.getElementById('art').src=s.art;document.getElementById('bg').style.backgroundImage='url("'+s.art+'")'}
 document.getElementById('pp').textContent=s.playing?'❚❚':'▶';document.getElementById('pos').textContent=f(s.pos);document.getElementById('dur').textContent=f(s.dur);
 document.getElementById('p').style.width=(s.dur>0?Math.min(100,100*s.pos/s.dur):0)+'%';
 document.getElementById('sh').className=s.shuffle?'on':'';document.getElementById('rp').className=s.repeat>0?'on':'';
 document.getElementById('rp').textContent=s.repeat==1?'Repeat one':s.repeat==2?'Repeat all':'Repeat';
 document.getElementById('lv').textContent=s.loved?'♥':'♡';document.getElementById('cast').textContent=s.cast?('Playing on '+s.cast):'';
 var q=document.getElementById('q');q.innerHTML='';s.upNext.forEach(function(it){var li=document.createElement('li');li.onclick=function(){c('jump',it.i)};
 li.innerHTML='<img src="'+it.art+'"><div></div>';li.children[1].textContent=it.title;var sm=document.createElement('small');sm.textContent=it.artist;li.children[1].appendChild(sm);q.appendChild(li)})
}).catch(function(){})}
var st;document.getElementById('sq').oninput=function(e){clearTimeout(st);var v=e.target.value;st=setTimeout(function(){sr(v)},400)};
function sr(v){var r=document.getElementById('res');if(!v){r.innerHTML='';return}
 fetch('/api/search?q='+encodeURIComponent(v)).then(function(x){return x.json()}).then(function(l){r.innerHTML='';
 l.forEach(function(it){var li=document.createElement('li');li.innerHTML='<img src="'+it.art+'"><div style="flex:1;min-width:0"></div>';
 li.children[1].textContent=it.title;var sm=document.createElement('small');sm.textContent=it.artist;li.children[1].appendChild(sm);
 [['Next',1],['+ Queue',0]].forEach(function(b){var bt=document.createElement('button');bt.textContent=b[0];bt.style.padding='8px 10px';bt.style.fontSize='13px';
 bt.onclick=function(){fetch('/api/add?id='+encodeURIComponent(it.id)+'&next='+b[1]).then(function(){bt.textContent='✓ Added';bt.className='on';setTimeout(u,300)})};li.appendChild(bt)});
 r.appendChild(li)})})}
var _u=u;u=function(){fetch('/api/state').then(function(r){return r.json()}).then(function(s){document.getElementById('party').style.display=s.party?'block':'none'}).catch(function(){});_u()};
u();setInterval(u,1500);
</script></body></html>"""
}
