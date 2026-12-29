package com.matazonic.tv

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min
import kotlin.math.pow

/** Background player: keeps music going, answers the remote's media keys, applies audio settings. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var exo: ExoPlayer? = null
    private lateinit var prefs: Prefs
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> exo?.let(::applySettings) }
    private val handler = Handler(Looper.getMainLooper())
    private var baseVolume = 1f
    private var eq: android.media.audiofx.Equalizer? = null
    private var loud: android.media.audiofx.LoudnessEnhancer? = null
    private var bassFx: android.media.audiofx.BassBoost? = null
    private val mono = MonoProcessor()

    // Fades: brings the volume down at the end of a track and up at the start of the next.
    private val fader = object : Runnable {
        override fun run() {
            exo?.let { p ->
                val fade = prefs.crossfade * 1000L
                var mul = 1f
                if (fade > 0 && p.isPlaying) {
                    val pos = p.currentPosition
                    val dur = p.duration
                    if (pos < fade) mul = min(mul, pos.toFloat() / fade)
                    if (dur > 0 && p.hasNextMediaItem() && dur - pos < fade) mul = min(mul, (dur - pos).toFloat() / fade)
                }
                // Sleep timer: fade out gently over the last minute instead of stopping dead.
                if (p.isPlaying) {
                    val f = PlayerConn.fadeInUntil - System.currentTimeMillis()
                    if (f > 0) mul = min(mul, (1f - f / 60_000f).coerceIn(0.03f, 1f))
                    PlayerConn.sleepAt?.let { at -> mul = min(mul, ((at - System.currentTimeMillis()) / 60_000f).coerceIn(0f, 1f)) }
                    if (PlayerConn.sleepEndOfTrack && p.duration > 0) mul = min(mul, ((p.duration - p.currentPosition) / 30_000f).coerceIn(0f, 1f))
                }
                p.volume = (baseVolume * mul.coerceIn(0f, 1f)).coerceIn(0f, 1f)
            }
            handler.postDelayed(this, 100)
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        val dataSource = androidx.media3.datasource.DefaultDataSource.Factory(
            this, androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(Subsonic.http)
        )
        val renderers = object : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean) =
                androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(mono))
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSource))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = applyGain(player)
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                eq?.release(); eq = null
                runCatching { loud?.release() }; loud = null
                runCatching { bassFx?.release() }; bassFx = null
                applyEq(player); applyEffects(player)
            }
        })
        exo = player
        applySettings(player)
        prefs.listen(prefListener)
        handler.post(fader)
        session = MediaSession.Builder(this, player)
            .setCallback(object : MediaSession.Callback {
                override fun onAddMediaItems(
                    mediaSession: MediaSession,
                    controller: MediaSession.ControllerInfo,
                    mediaItems: MutableList<MediaItem>,
                ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(
                    mediaItems.map { it.buildUpon().setUri(it.requestMetadata.mediaUri).build() }.toMutableList()
                )
            })
            .build()
    }

    private fun applySettings(p: ExoPlayer) {
        p.skipSilenceEnabled = prefs.skipSilence
        p.setPlaybackSpeed(prefs.speed.coerceIn(0.5f, 2f))
        mono.enabled = prefs.mono
        applyGain(p)
        applyEq(p)
        applyEffects(p)
    }

    /** Volume boost and bass boost, using the device's own audio effects. */
    private fun applyEffects(p: ExoPlayer) {
        val sid = p.audioSessionId
        if (sid == C.AUDIO_SESSION_ID_UNSET) return
        runCatching {
            if (prefs.boost > 0) {
                val l = loud ?: android.media.audiofx.LoudnessEnhancer(sid).also { loud = it }
                l.setTargetGain(prefs.boost * 100); l.enabled = true
            } else loud?.enabled = false
        }.onFailure { if (prefs.boost > 0) PlayerConn.toast = "Volume boost isn't supported on this device" }
        runCatching {
            if (prefs.bass > 0) {
                val b = bassFx ?: android.media.audiofx.BassBoost(0, sid).also { bassFx = it }
                if (b.strengthSupported) b.setStrength(prefs.bass.coerceIn(0, 1000).toShort())
                b.enabled = true
            } else bassFx?.enabled = false
        }.onFailure { if (prefs.bass > 0) PlayerConn.toast = "Bass boost isn't supported on this device" }
    }

    /** Equaliser: shapes bass / mids / treble with the device's own audio effect. */
    private fun applyEq(p: ExoPlayer) {
        val name = prefs.eq
        if (EqPresets.gain(name, 1000) == null) { runCatching { eq?.enabled = false }; return }
        val sid = p.audioSessionId
        if (sid == C.AUDIO_SESSION_ID_UNSET) return
        runCatching {
            val e = eq ?: android.media.audiofx.Equalizer(0, sid).also { eq = it }
            val range = e.bandLevelRange
            for (b in 0 until e.numberOfBands) {
                val hz = e.getCenterFreq(b.toShort()) / 1000
                val mb = ((EqPresets.gain(name, hz) ?: 0.0) * 100).toInt().coerceIn(range[0].toInt(), range[1].toInt())
                e.setBandLevel(b.toShort(), mb.toShort())
            }
            e.enabled = true
        }.onFailure { PlayerConn.toast = "Equaliser isn't supported on this device" }
    }

    /** ReplayGain: turn loud tracks down so everything plays at a similar level. */
    private fun applyGain(p: ExoPlayer) {
        val ex = p.currentMediaItem?.mediaMetadata?.extras
        fun d(key: String) = ex?.getDouble(key, Double.NaN)?.takeIf { !it.isNaN() }
        val (gain, peak) = when (prefs.replayGain) {
            "track" -> (d("tg") ?: d("ag")) to (d("tp") ?: d("ap"))
            "album" -> (d("ag") ?: d("tg")) to (d("ap") ?: d("tp"))
            else -> null to null
        }
        val db = when {
            prefs.replayGain == "off" -> 0.0
            gain == null -> prefs.rgFallback.toDouble()
            else -> gain + prefs.rgPreamp
        }
        var vol = 10.0.pow(db / 20.0).toFloat()
        if (peak != null && peak > 0) vol = min(vol, (1.0 / peak).toFloat())
        baseVolume = vol.coerceIn(0.05f, 1f)
        if (prefs.crossfade <= 0) p.volume = baseVolume
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(fader)
        runCatching { eq?.release() }
        runCatching { loud?.release() }
        runCatching { bassFx?.release() }
        prefs.unlisten(prefListener)
        session?.run { player.release(); release() }
        session = null
        exo = null
        super.onDestroy()
    }
}

data class QueueItem(val index: Int, val title: String, val artist: String, val art: String?)

/** What the UI sees of the player, plus queue, sleep timer, play reporting and casting. */
object PlayerConn {
    var controller by mutableStateOf<MediaController?>(null)
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var album by mutableStateOf("")
    var artUri by mutableStateOf<String?>(null)
    var isPlaying by mutableStateOf(false)
    var hasMedia by mutableStateOf(false)
    var position by mutableLongStateOf(0L)
    var duration by mutableLongStateOf(0L)
    var index by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var current by mutableStateOf<Song?>(null)
    var error by mutableStateOf<String?>(null)
    var sleepAt by mutableStateOf<Long?>(null)
    var sleepEndOfTrack by mutableStateOf(false)
    var streamQuality by mutableIntStateOf(0)
    var upNext by mutableStateOf<List<QueueItem>>(emptyList())
    /** Where a restarted (seeked) converted stream began, in ms. */
    var offsetMs by mutableLongStateOf(0L)
    var toast by mutableStateOf<String?>(null)
    /** Wake-up alarm: volume rises until this time. */
    @Volatile var fadeInUntil = 0L

    var api: Subsonic? = null
        private set
    private var prefs: Prefs? = null
    /** The profile in use, for features outside the player (e.g. a background sent from a phone). */
    val currentPrefs: Prefs? get() = prefs
    private val songs = HashMap<String, Song>()
    private var pending: (() -> Unit)? = null
    private var appContext: Context? = null
    private var submitted: String? = null
    private val scope = MainScope()
    private var tickerStarted = false
    private var restored = false

    /** True when the server is converting this song (lower streaming quality than the file). */
    fun isTranscoded(s: Song?): Boolean =
        s != null && streamQuality > 0 && (!s.suffix.equals("mp3", ignoreCase = true) || s.bitRate == 0 || s.bitRate > streamQuality)

    val casting: Boolean get() = Cast.active != null
    val playingNow: Boolean get() = if (casting) Cast.playing else isPlaying

    /** Length to show: the server's known length for converted streams, which don't report one reliably. */
    val shownDuration: Long
        get() {
            val known = current?.duration?.let { it * 1000L }?.takeIf { it > 0 }
            if (casting) return Cast.duration.takeIf { it > 0 } ?: known ?: 0L
            return current?.takeIf { isTranscoded(it) || duration <= 0 }?.let { known } ?: duration
        }
    val shownPosition: Long get() = if (casting) Cast.position else offsetMs + position

    fun songFor(id: String?): Song? = id?.let { songs[it] }

    fun updateRating(id: String, n: Int) {
        songs[id]?.let { val u = it.copy(rating = n); songs[id] = u; if (current?.id == id) current = u }
    }

    // ------------------------------------------------------------ transport

    fun togglePlay() {
        if (casting) { Cast.togglePlay(); return }
        controller?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    fun next() { if (casting) Cast.step(1) else controller?.seekToNext() }
    fun previous() { if (casting) Cast.step(-1) else controller?.seekToPrevious() }
    fun jumpTo(i: Int) { if (casting) Cast.load(i) else controller?.seekTo(i, 0L) }

    fun seekTo(ms: Long) {
        if (casting) { Cast.seek(ms); return }
        val c = controller ?: return
        val s = current
        val a = api
        if (s != null && a != null && isTranscoded(s)) {
            // A live-converted stream can't jump, so ask the server to restart it from the new point.
            val target = ms.coerceIn(0L, (s.duration * 1000L - 2000L).coerceAtLeast(0L))
            val sec = (target / 1000L).toInt()
            offsetMs = sec * 1000L
            position = 0L
            c.replaceMediaItem(c.currentMediaItemIndex, buildItem(a, s, sec))
            c.play()
        } else {
            c.seekTo(ms.coerceAtLeast(0L))
        }
    }

    fun seekBy(deltaMs: Long) = seekTo(shownPosition + deltaMs)

    // ------------------------------------------------------------ setup

    fun connect(context: Context) {
        appContext = context.applicationContext
        if (prefs == null) prefs = Prefs(context.applicationContext)
        startTicker()
        if (controller != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            val c = runCatching { future.get() }.getOrElse {
                error = "Player failed to start: ${it.message}"
                return@addListener
            }
            controller = c
            c.addListener(object : Player.Listener {
                override fun onEvents(player: Player, events: Player.Events) = sync(player)
                override fun onIsPlayingChanged(playing: Boolean) { Handoff.tell(if (playing) 2500 else 500) }
                override fun onPlayerError(e: PlaybackException) {
                    error = "Can't play this track (${e.errorCodeName}): ${e.cause?.message ?: e.message}"
                }
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    error = null
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                        offsetMs = 0L
                        val hadOffset = mediaItem?.requestMetadata?.mediaUri?.getQueryParameter("timeOffset") != null
                        val song = mediaItem?.mediaId?.let { songs[it] }
                        val a = api
                        if (hadOffset && song != null && a != null) c.replaceMediaItem(c.currentMediaItemIndex, buildItem(a, song, 0))
                    }
                    if (sleepEndOfTrack && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        c.pause(); sleepEndOfTrack = false
                    }
                    if (!casting) mediaItem?.mediaId?.let { report(it, false) }
                    if (c.playWhenReady) Handoff.tell()
                }
            })
            sync(c)
            pending?.invoke(); pending = null
            restoreQueue()
            if (prefs?.phoneRemote == true) appContext?.let { PhoneRemote.start(it) }
        }, ContextCompat.getMainExecutor(context))
    }

    /** Called when someone signs in or switches profile. */
    fun attach(api: Subsonic?, prefs: Prefs) {
        val changedProfile = this.prefs?.profileId != prefs.profileId
        this.api = api
        this.prefs = prefs
        streamQuality = prefs.quality
        if (changedProfile) { restored = false; controller?.clearMediaItems() }
        restoreQueue()
        PhoneRemote.party = prefs.partyMode
        Handoff.found = null; Handoff.look(force = true)
        appContext?.let { if (prefs.phoneRemote) PhoneRemote.start(it) else PhoneRemote.stop() }
    }

    private fun startTicker() {
        if (tickerStarted) return
        tickerStarted = true
        scope.launch {
            var n = 0
            while (true) {
                delay(1000)
                n++
                val c = controller ?: continue
                sleepAt?.let { if (System.currentTimeMillis() >= it) { if (casting) Cast.pause() else c.pause(); sleepAt = null } }
                // Count a play once half the track (or 4 minutes) has been heard.
                val id = c.currentMediaItem?.mediaId
                val len = shownDuration
                if (id != null && id != submitted && len > 0 && shownPosition >= min(len / 2, 240_000L)) {
                    submitted = id
                    report(id, true)
                }
                if (n % 10 == 0) saveQueue()
                if (n % 45 == 0 && c.isPlaying) Handoff.tell(0)
            }
        }
    }

    private fun report(id: String, submission: Boolean) {
        if (id.startsWith("radio:")) return
        val a = api ?: return
        if (prefs?.scrobble == false) return
        scope.launch { runCatching { a.scrobble(id, submission) } }
    }

    fun sync(p: Player) {
        val m = p.mediaMetadata
        title = m.title?.toString() ?: ""
        artist = m.artist?.toString() ?: ""
        album = m.albumTitle?.toString() ?: ""
        artUri = m.artworkUri?.toString()
        isPlaying = p.isPlaying
        hasMedia = p.mediaItemCount > 0
        duration = p.duration.coerceAtLeast(0L)
        position = p.currentPosition
        index = p.currentMediaItemIndex
        count = p.mediaItemCount
        shuffle = p.shuffleModeEnabled
        repeat = p.repeatMode
        current = p.currentMediaItem?.mediaId?.let { songs[it] }
        // The next few tracks, in the order they'll actually play (shuffle included).
        val tl = p.currentTimeline
        val list = mutableListOf<QueueItem>()
        if (!tl.isEmpty && p.currentMediaItemIndex >= 0) {
            val mode = if (p.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else p.repeatMode
            var i = p.currentMediaItemIndex
            while (list.size < 30) {
                i = tl.getNextWindowIndex(i, mode, p.shuffleModeEnabled)
                if (i == C.INDEX_UNSET || i == p.currentMediaItemIndex) break
                val md = p.getMediaItemAt(i).mediaMetadata
                list += QueueItem(i, md.title?.toString() ?: "", md.artist?.toString() ?: "", md.artworkUri?.toString())
            }
        }
        upNext = list
    }

    fun setSleep(minutes: Int?) {
        sleepEndOfTrack = false
        sleepAt = minutes?.let { System.currentTimeMillis() + it * 60_000L }
    }

    // ------------------------------------------------------------ queue

    private fun buildItem(api: Subsonic, s: Song, offsetSec: Int): MediaItem {
        val uri = Uri.parse(api.streamUrl(s.id, streamQuality, offsetSec))
        val extras = Bundle().apply {
            s.trackGain?.let { putDouble("tg", it) }
            s.albumGain?.let { putDouble("ag", it) }
            s.trackPeak?.let { putDouble("tp", it) }
            s.albumPeak?.let { putDouble("ap", it) }
            putString("suffix", s.suffix)
        }
        return MediaItem.Builder()
            .setMediaId(s.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(s.title)
                    .setArtist(s.artist)
                    .setAlbumTitle(s.album)
                    .setArtworkUri(api.coverUrl(s.coverArt, 800)?.let(Uri::parse))
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    /** "at" is how far into the first song to begin, in ms. */
    fun play(api: Subsonic, list: List<Song>, start: Int = 0, shuffle: Boolean = false, at: Long = 0) {
        prefs?.let { p -> scope.launch { Abs.close(p) } }
        if (list.isEmpty()) return
        error = null
        this.api = api
        val c = controller
        if (c == null) {
            pending = { play(api, list, start, shuffle, at) }
            appContext?.let { connect(it) }
            return
        }
        streamQuality = prefs?.quality ?: 0
        list.forEach { songs[it.id] = it }
        val ordered = if (shuffle) list.shuffled() else list
        val first = if (shuffle) 0 else start
        // A converted stream can't jump, so it's asked for from the right place.
        val conv = at > 0 && isTranscoded(ordered[first])
        val items = ordered.mapIndexed { i, s -> buildItem(api, s, if (conv && i == first) (at / 1000).toInt() else 0) }
        offsetMs = if (conv) at / 1000 * 1000 else 0L
        c.shuffleModeEnabled = false
        c.setMediaItems(items, first, if (conv) 0L else at)
        c.prepare()
        if (casting) Cast.load(first) else c.play()
        restored = true
    }

    /** Adds songs straight after the current one. */
    fun playNext(api: Subsonic, list: List<Song>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(api, list); return }
        list.forEach { songs[it.id] = it }
        c.addMediaItems(c.currentMediaItemIndex + 1, list.map { buildItem(api, it, 0) })
        toast = if (list.size == 1) "Playing next: ${list[0].title}" else "${list.size} songs play next"
    }

    /** Adds songs to the end of the queue. */
    fun addToQueue(api: Subsonic, list: List<Song>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) { play(api, list); return }
        list.forEach { songs[it.id] = it }
        c.addMediaItems(list.map { buildItem(api, it, 0) })
        toast = if (list.size == 1) "Added to queue: ${list[0].title}" else "${list.size} songs added to queue"
    }

    /** Every song in the queue, in order (radio stations left out). */
    fun queueSongs(): List<Song> {
        val c = controller ?: return emptyList()
        return (0 until c.mediaItemCount).mapNotNull { songs[c.getMediaItemAt(it).mediaId] }
    }

    /** The songs in the order they're really playing, with which one is on and how far in. A very long queue is trimmed around it. */
    fun queueNow(): Triple<List<Song>, Int, Long>? {
        val c = controller ?: return null
        if (c.mediaItemCount == 0) return null
        val tl = c.currentTimeline; val sh = c.shuffleModeEnabled
        val order = generateSequence(tl.getFirstWindowIndex(sh).takeIf { it != C.INDEX_UNSET }) { i -> tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, sh).takeIf { it != C.INDEX_UNSET } }.toList()
        val from = (order.indexOf(c.currentMediaItemIndex) - 20).coerceAtLeast(0)
        val list = order.drop(from).take(250).mapNotNull { songs[c.getMediaItemAt(it).mediaId] }
        val i = list.indexOfFirst { it.id == c.currentMediaItem?.mediaId }
        return if (i < 0) null else Triple(list, i, shownPosition)
    }

    fun removeAt(i: Int) { controller?.let { if (i != it.currentMediaItemIndex) it.removeMediaItem(i) } }

    fun moveToNext(i: Int) {
        val c = controller ?: return
        val cur = c.currentMediaItemIndex
        if (i == cur) return
        c.moveMediaItem(i, if (i > cur) cur + 1 else cur)
    }

    private fun saveQueue() {
        val c = controller ?: return
        val p = prefs ?: return
        if (c.mediaItemCount == 0) return
        val arr = JSONArray()
        val from = (c.currentMediaItemIndex - 50).coerceAtLeast(0)
        val to = (from + 300).coerceAtMost(c.mediaItemCount)
        for (i in from until to) songs[c.getMediaItemAt(i).mediaId]?.let { arr.put(it.toJson()) }
        p.savedQueue = JSONObject()
            .put("index", c.currentMediaItemIndex - from)
            .put("pos", shownPosition)
            .put("songs", arr)
            .toString()
    }

    /** Puts the last queue back (paused), so you can carry on where you left off. */
    private fun restoreQueue() {
        if (restored) return
        val c = controller ?: return
        val a = api ?: return
        val p = prefs ?: return
        if (c.mediaItemCount > 0) { restored = true; return }
        val o = runCatching { JSONObject(p.savedQueue) }.getOrNull() ?: return
        val list = (o.optJSONArray("songs") ?: return).let { arr -> (0 until arr.length()).map { Song.fromJson(arr.getJSONObject(it)) } }
        if (list.isEmpty()) return
        restored = true
        streamQuality = p.quality
        list.forEach { songs[it.id] = it }
        val idx = o.optInt("index").coerceIn(0, list.size - 1)
        val pos = o.optLong("pos")
        val items = list.mapIndexed { i, s -> buildItem(a, s, if (i == idx && isTranscoded(s)) (pos / 1000).toInt() else 0) }
        offsetMs = if (isTranscoded(list[idx])) (pos / 1000) * 1000 else 0L
        c.setMediaItems(items, idx, if (isTranscoded(list[idx])) 0L else pos)
        c.prepare()
    }

    // ------------------------------------------------------------ extras

    fun toggleStar() {
        val s = current ?: return
        val a = api ?: return
        val on = !s.starred
        scope.launch {
            runCatching { a.star(s.id, on) }
                .onSuccess {
                    val updated = s.copy(starred = on)
                    songs[s.id] = updated
                    if (current?.id == s.id) current = updated
                    toast = if (on) "Added to favourites" else "Removed from favourites"
                }
                .onFailure { toast = "Couldn't update favourite: ${it.message}" }
        }
    }

    val isRadio: Boolean get() = controller?.currentMediaItem?.mediaId?.startsWith("radio:") == true

    /** Plays an internet radio station saved in Navidrome. */
    fun playRadio(api: Subsonic, st: RadioStation, then: () -> Unit = {}) {
        if (casting) { toast = "Stop casting to play radio"; return }
        this.api = api
        val c = controller
        if (c == null) { pending = { playRadio(api, st, then) }; appContext?.let { connect(it) }; return }
        val uri = Uri.parse(st.streamUrl)
        val item = MediaItem.Builder()
            .setMediaId("radio:" + st.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(st.name).setArtist("Internet radio").setAlbumTitle(st.name).build())
            .build()
        offsetMs = 0L
        error = null
        c.setMediaItems(listOf(item))
        c.prepare(); c.play()
        toast = "Tuning in to ${st.name}"
        then()
    }

    /** Plays ready-made items (audiobook files), starting part-way in. */
    fun playItems(items: List<MediaItem>, index: Int, positionMs: Long) {
        if (casting) { toast = "Stop casting to play audiobooks"; return }
        val c = controller
        if (c == null) { pending = { playItems(items, index, positionMs) }; appContext?.let { connect(it) }; return }
        offsetMs = 0L
        error = null
        c.setMediaItems(items, index.coerceIn(0, items.lastIndex), positionMs)
        c.prepare(); c.play()
    }

    /** Opens the Now playing screen (set by the app's navigation). */
    var openPlayer: (() -> Unit)? = null

    fun songRadio(api: Subsonic, s: Song, then: () -> Unit = {}) {
        toast = "Starting radio…"
        scope.launch {
            runCatching { api.songRadio(s) }
                .onSuccess { play(api, it); toast = "Radio based on ${s.title}"; then() }
                .onFailure { toast = "Couldn't start radio: ${it.message}" }
        }
    }

    fun artistRadio(api: Subsonic, artist: Artist, then: () -> Unit = {}) {
        toast = "Starting radio…"
        scope.launch {
            runCatching { api.artistRadio(artist) }
                .onSuccess { if (it.isNotEmpty()) { play(api, it); toast = "${artist.name} radio"; then() } else toast = "No songs found" }
                .onFailure { toast = "Couldn't start radio: ${it.message}" }
        }
    }
}

/** Mixes stereo down to mono when switched on (for a single speaker). 16-bit stereo only; anything else passes through. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class MonoProcessor : androidx.media3.common.audio.BaseAudioProcessor() {
    @Volatile var enabled = false

    override fun onConfigure(input: androidx.media3.common.audio.AudioProcessor.AudioFormat): androidx.media3.common.audio.AudioProcessor.AudioFormat {
        if (input.encoding != C.ENCODING_PCM_16BIT || input.channelCount != 2) return androidx.media3.common.audio.AudioProcessor.AudioFormat.NOT_SET
        return input
    }

    override fun queueInput(inputBuffer: java.nio.ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val out = replaceOutputBuffer(size)
        if (!enabled) { out.put(inputBuffer) } else {
            inputBuffer.order(java.nio.ByteOrder.nativeOrder())
            while (inputBuffer.remaining() >= 4) {
                val l = inputBuffer.short.toInt(); val r = inputBuffer.short.toInt()
                val m = ((l + r) / 2).toShort()
                out.putShort(m); out.putShort(m)
            }
            if (inputBuffer.hasRemaining()) out.put(inputBuffer)
        }
        out.flip()
    }
}
