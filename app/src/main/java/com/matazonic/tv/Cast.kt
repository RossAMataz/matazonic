package com.matazonic.tv

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

/** Plays the queue on a DLNA / UPnP speaker (like a Denon CEOL) instead of the TV. */
object Cast {
    data class Device(val name: String, val avTransport: String, val location: String)

    var devices by mutableStateOf<List<Device>>(emptyList())
    var searching by mutableStateOf(false)
    var active by mutableStateOf<Device?>(null)
    var playing by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var status by mutableStateOf<String?>(null)

    private val scope = MainScope()
    private var poller: Job? = null
    private var castIndex = 0
    private var startedAt = 0L

    /** Looks for speakers on the network for a few seconds. */
    suspend fun discover(context: Context) {
        searching = true
        status = null
        val found = withContext(Dispatchers.IO) {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("matazonic-cast").apply { setReferenceCounted(false); acquire() }
            val locations = linkedSetOf<String>()
            try {
                DatagramSocket().use { socket ->
                    socket.soTimeout = 800
                    val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 2\r\n" +
                        "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n").toByteArray()
                    val group = InetAddress.getByName("239.255.255.250")
                    repeat(2) { socket.send(DatagramPacket(msg, msg.size, group, 1900)) }
                    val end = System.currentTimeMillis() + 4000
                    val buf = ByteArray(4096)
                    while (System.currentTimeMillis() < end) {
                        try {
                            val pkt = DatagramPacket(buf, buf.size)
                            socket.receive(pkt)
                            val text = String(pkt.data, 0, pkt.length)
                            Regex("(?im)^location:\\s*(\\S+)").find(text)?.groupValues?.get(1)?.let { locations += it }
                        } catch (_: SocketTimeoutException) { }
                    }
                }
            } finally {
                lock.release()
            }
            locations.mapNotNull { describe(it) }
        }
        devices = found.distinctBy { it.avTransport }
        searching = false
        if (devices.isEmpty()) status = "No speakers found. Check the speaker is on and on the same Wi-Fi."
    }

    private fun describe(location: String): Device? = runCatching {
        val xml = Subsonic.http.newCall(Request.Builder().url(location).build()).execute().use { it.body?.string() ?: "" }
        val name = Regex("<friendlyName>(.*?)</friendlyName>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)?.trim() ?: "Speaker"
        val base = Regex("<URLBase>(.*?)</URLBase>").find(xml)?.groupValues?.get(1)?.trim()?.ifBlank { null } ?: location
        val service = Regex("<service>(.*?)</service>", RegexOption.DOT_MATCHES_ALL).findAll(xml)
            .map { it.groupValues[1] }.firstOrNull { it.contains("AVTransport") } ?: return null
        val control = Regex("<controlURL>(.*?)</controlURL>").find(service)?.groupValues?.get(1)?.trim() ?: return null
        Device(unescape(name), java.net.URL(java.net.URL(base), control).toString(), location)
    }.getOrNull()

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'")
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun soap(action: String, args: String): String {
        val dev = active ?: return ""
        val body = """<?xml version="1.0" encoding="utf-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body><u:$action xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        val req = Request.Builder().url(dev.avTransport)
            .header("SOAPACTION", "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"")
            .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        return Subsonic.http.newCall(req).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) throw Exception("$action failed (${r.code})")
            text
        }
    }

    private fun tag(xml: String, name: String) = Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1) ?: ""

    private fun hms(t: String): Long {
        val p = t.split(":").mapNotNull { it.substringBefore('.').toLongOrNull() }
        return if (p.size == 3) (p[0] * 3600 + p[1] * 60 + p[2]) * 1000 else 0L
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) }

    /** Starts casting the current queue to this speaker. */
    fun start(device: Device) {
        val c = PlayerConn.controller ?: return
        active = device
        val pos = PlayerConn.shownPosition
        c.pause()
        load(c.currentMediaItemIndex.coerceAtLeast(0), pos)
    }

    fun stop(resumeHere: Boolean = true) {
        val pos = position
        val idx = castIndex
        poller?.cancel()
        scope.launch(Dispatchers.IO) { runCatching { soap("Stop", "") } }
        active = null
        playing = false
        if (resumeHere) PlayerConn.controller?.let { it.seekTo(idx, pos); it.play() }
    }

    /** Sends track [i] of the queue to the speaker. */
    fun load(i: Int, startAt: Long = 0L) {
        val c = PlayerConn.controller ?: return
        if (i < 0 || i >= c.mediaItemCount) return
        castIndex = i
        c.seekTo(i, 0L)
        c.pause()
        val item = c.getMediaItemAt(i)
        val raw = item.requestMetadata.mediaUri?.toString() ?: return
        // Speakers want the plain file, from the start.
        val uri = Uri.parse(raw).buildUpon().clearQuery().apply {
            Uri.parse(raw).queryParameterNames.filter { it != "timeOffset" }.forEach { k -> appendQueryParameter(k, Uri.parse(raw).getQueryParameter(k)) }
        }.build().toString()
        if (uri.startsWith("https")) status = "Tip: speakers often can't play https links. Add your home address in Settings › Server."
        val md = item.mediaMetadata
        val suffix = md.extras?.getString("suffix")?.lowercase() ?: "mp3"
        val mime = when {
            raw.contains("format=mp3") -> "audio/mpeg"
            suffix == "flac" -> "audio/flac"
            suffix == "m4a" || suffix == "aac" -> "audio/mp4"
            suffix == "ogg" -> "audio/ogg"
            else -> "audio/mpeg"
        }
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="1" parentID="0" restricted="1"><dc:title>${esc(md.title?.toString() ?: "")}</dc:title><upnp:artist>${esc(md.artist?.toString() ?: "")}</upnp:artist><upnp:album>${esc(md.albumTitle?.toString() ?: "")}</upnp:album>${md.artworkUri?.let { "<upnp:albumArtURI>${esc(it.toString())}</upnp:albumArtURI>" } ?: ""}<upnp:class>object.item.audioItem.musicTrack</upnp:class><res protocolInfo="http-get:*:$mime:*">${esc(uri)}</res></item></DIDL-Lite>"""
        position = 0L
        duration = 0L
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    runCatching { soap("Stop", "") }
                    soap("SetAVTransportURI", "<CurrentURI>${esc(uri)}</CurrentURI><CurrentURIMetaData>${esc(didl)}</CurrentURIMetaData>")
                    soap("Play", "<Speed>1</Speed>")
                    if (startAt > 5000) { delay(1500); runCatching { soap("Seek", "<Unit>REL_TIME</Unit><Target>${fmt(startAt)}</Target>") } }
                }.onFailure { status = "Couldn't play on ${active?.name}: ${it.message}" }.isSuccess
            }
            if (ok) { playing = true; startedAt = System.currentTimeMillis(); startPolling() }
        }
    }

    private fun startPolling() {
        poller?.cancel()
        poller = scope.launch {
            while (isActive && active != null) {
                delay(1500)
                val (pos, dur, state) = withContext(Dispatchers.IO) {
                    runCatching {
                        val p = soap("GetPositionInfo", "")
                        val t = soap("GetTransportInfo", "")
                        Triple(hms(tag(p, "RelTime")), hms(tag(p, "TrackDuration")), tag(t, "CurrentTransportState"))
                    }.getOrElse { Triple(position, duration, "") }
                }
                position = pos
                if (dur > 0) duration = dur
                if (state == "PLAYING") playing = true
                if (state == "PAUSED_PLAYBACK") playing = false
                // Track finished: move on to the next one.
                if (state == "STOPPED" && playing && System.currentTimeMillis() - startedAt > 8000) {
                    playing = false
                    val c = PlayerConn.controller
                    val next = when {
                        c == null -> -1
                        c.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE -> castIndex
                        castIndex + 1 < c.mediaItemCount -> castIndex + 1
                        c.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ALL -> 0
                        else -> -1
                    }
                    if (next >= 0) load(next)
                }
            }
        }
    }

    fun togglePlay() { if (playing) pause() else resume() }

    fun pause() {
        playing = false
        scope.launch(Dispatchers.IO) { runCatching { soap("Pause", "") } }
    }

    fun resume() {
        playing = true
        startedAt = System.currentTimeMillis()
        scope.launch(Dispatchers.IO) { runCatching { soap("Play", "<Speed>1</Speed>") } }
    }

    fun step(delta: Int) {
        val c = PlayerConn.controller ?: return
        val n = c.mediaItemCount
        if (n == 0) return
        if (delta < 0 && position > 5000) { seek(0); return }
        load((castIndex + delta).coerceIn(0, n - 1))
    }

    fun seek(ms: Long) {
        position = ms.coerceAtLeast(0)
        scope.launch(Dispatchers.IO) { runCatching { soap("Seek", "<Unit>REL_TIME</Unit><Target>${fmt(ms.coerceAtLeast(0))}</Target>") } }
    }
}
