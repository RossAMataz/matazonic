package com.matazonic.tv

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

data class Library(val id: String, val name: String)

data class Artist(val id: String, val name: String, val coverArt: String?, val albumCount: Int)

data class Genre(val name: String, val albumCount: Int)

/** A song with its play stats (from Navidrome's own API). */
data class SongStat(val song: Song, val playCount: Int, val playDate: String)

data class RadioStation(val id: String, val name: String, val streamUrl: String, val homePage: String)

data class ArtistInfo(val bio: String, val imageUrl: String?)

data class LyricLine(val startMs: Long?, val text: String)

data class SearchResult(val artists: List<Artist>, val albums: List<Album>, val songs: List<Song>)

data class Playlist(val id: String, val name: String, val songCount: Int, val duration: Int, val coverArt: String?, val owner: String)

data class Album(
    val id: String,
    val name: String,
    val artist: String,
    val coverArt: String?,
    val year: Int,
    val created: String,
    val played: String,
    val playCount: Int,
    val songCount: Int,
    val artistId: String = "",
    val genre: String = "",
)

data class Song(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val coverArt: String?,
    val duration: Int,
    val track: Int,
    val year: Int = 0,
    val suffix: String = "",
    val bitRate: Int = 0,
    val samplingRate: Int = 0,
    val trackGain: Double? = null,
    val albumGain: Double? = null,
    val trackPeak: Double? = null,
    val albumPeak: Double? = null,
    val starred: Boolean = false,
    val artistId: String = "",
    val albumId: String = "",
    val genre: String = "",
    val rating: Int = 0,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("title", title); put("artist", artist); put("album", album); put("coverArt", coverArt ?: "")
        put("duration", duration); put("track", track); put("year", year); put("suffix", suffix); put("bitRate", bitRate)
        put("samplingRate", samplingRate); put("starred", starred); put("artistId", artistId); put("albumId", albumId); put("genre", genre); put("rating", rating)
        trackGain?.let { put("tg", it) }; albumGain?.let { put("ag", it) }; trackPeak?.let { put("tp", it) }; albumPeak?.let { put("ap", it) }
    }

    companion object {
        fun fromJson(o: JSONObject) = Song(
            id = o.optString("id"), title = o.optString("title"), artist = o.optString("artist"), album = o.optString("album"),
            coverArt = o.optString("coverArt").ifEmpty { null }, duration = o.optInt("duration"), track = o.optInt("track"),
            year = o.optInt("year"), suffix = o.optString("suffix"), bitRate = o.optInt("bitRate"), samplingRate = o.optInt("samplingRate"),
            trackGain = o.optDouble("tg").takeIf { !it.isNaN() }, albumGain = o.optDouble("ag").takeIf { !it.isNaN() },
            trackPeak = o.optDouble("tp").takeIf { !it.isNaN() }, albumPeak = o.optDouble("ap").takeIf { !it.isNaN() },
            starred = o.optBoolean("starred"), artistId = o.optString("artistId"), albumId = o.optString("albumId"), genre = o.optString("genre"),
            rating = o.optInt("rating"),
        )
    }
}

class SubsonicException(message: String) : Exception(message)

/** Several people (or servers) on one TV: each profile has its own login, libraries, theme and settings. */
object Profiles {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("matazonic_profiles", Context.MODE_PRIVATE)
    fun ids(ctx: Context): List<String> = (sp(ctx).getString("ids", "default") ?: "default").split(",").filter { it.isNotBlank() }
    fun active(ctx: Context): String = sp(ctx).getString("active", "default") ?: "default"
    fun setActive(ctx: Context, id: String) = sp(ctx).edit().putString("active", id).apply()
    fun add(ctx: Context): String {
        val id = "p" + System.currentTimeMillis()
        sp(ctx).edit().putString("ids", (ids(ctx) + id).joinToString(",")).apply()
        return id
    }
    /** Artwork kept on the device, in MB (0 = off). Shared by all profiles. */
    fun artCacheMb(ctx: Context): Int = sp(ctx).getInt("artCache", 250)
    fun setArtCacheMb(ctx: Context, mb: Int) = sp(ctx).edit().putInt("artCache", mb).apply()
    fun remove(ctx: Context, id: String) {
        val left = ids(ctx) - id
        sp(ctx).edit().putString("ids", left.ifEmpty { listOf("default") }.joinToString(",")).apply()
        Prefs(ctx, id).clear()
        if (active(ctx) == id) setActive(ctx, left.firstOrNull() ?: "default")
    }
}

/** Saved login and settings for one profile on this device. */
class Prefs(context: Context, val profileId: String = Profiles.active(context)) {
    private val sp = context.applicationContext.getSharedPreferences(
        if (profileId == "default") "matazonic" else "matazonic_$profileId", Context.MODE_PRIVATE,
    )
    private fun str(k: String, d: String = "") = sp.getString(k, d) ?: d
    private fun put(k: String, v: String) = sp.edit().putString(k, v).apply()

    var server: String get() = str("server"); set(v) = put("server", v)
    /** Optional second address used when the first can't be reached (e.g. Tailscale when away). */
    var awayServer: String get() = str("away"); set(v) = put("away", v)
    var user: String get() = str("user"); set(v) = put("user", v)
    var password: String get() = str("password"); set(v) = put("password", v)
    /** Empty set means "All libraries". */
    var selectedLibraries: Set<String>
        get() = sp.getStringSet("libraries", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("libraries", v).apply()
    var theme: String get() = str("theme", "Retro"); set(v) = put("theme", v)
    /** Max streaming bitrate in kbps; 0 = original file. */
    var quality: Int get() = sp.getInt("quality", 0); set(v) = sp.edit().putInt("quality", v).apply()
    /** "off", "track" or "album". */
    var replayGain: String get() = str("replayGain", "album"); set(v) = put("replayGain", v)
    var skipSilence: Boolean get() = sp.getBoolean("skipSilence", false); set(v) = sp.edit().putBoolean("skipSilence", v).apply()
    var scrobble: Boolean get() = sp.getBoolean("scrobble", true); set(v) = sp.edit().putBoolean("scrobble", v).apply()
    /** Seconds to fade between tracks; 0 = off. */
    var crossfade: Int get() = sp.getInt("crossfade", 0); set(v) = sp.edit().putInt("crossfade", v).apply()
    var phoneRemote: Boolean get() = sp.getBoolean("phoneRemote", true); set(v) = sp.edit().putBoolean("phoneRemote", v).apply()
    /** Equaliser preset name ("Off" = no change). */
    var eq: String get() = str("eq", "Off"); set(v) = put("eq", v)
    /** Lets people on the Wi-Fi search and add songs from the phone page. */
    var partyMode: Boolean get() = sp.getBoolean("party", false); set(v) = sp.edit().putBoolean("party", v).apply()
    /** "Cover" or "Visualiser". */
    var screensaver: String get() = str("saver", "Cover"); set(v) = put("saver", v)
    /** Home screen rows in order, each "id:1" (shown) or "id:0" (hidden). Empty = default layout. */
    var homeRows: String get() = str("homeRows"); set(v) = put("homeRows", v)
    /** Own background picture (a file in app storage), "" = the theme's own. */
    var customBg: String get() = str("customBg"); set(v) = put("customBg", v)
    /** Playback speed, 1.0 = normal. */
    var speed: Float get() = sp.getFloat("speed", 1f); set(v) = sp.edit().putFloat("speed", v).apply()
    /** Extra loudness in dB (0 = off), for quiet TVs. */
    var boost: Int get() = sp.getInt("boost", 0); set(v) = sp.edit().putInt("boost", v).apply()
    /** Bass boost strength 0–1000 (0 = off). */
    var bass: Int get() = sp.getInt("bass", 0); set(v) = sp.edit().putInt("bass", v).apply()
    /** Mix stereo down to mono (one-speaker setups). */
    var mono: Boolean get() = sp.getBoolean("mono", false); set(v) = sp.edit().putBoolean("mono", v).apply()
    /** ReplayGain adjustment in dB for tagged songs, and the level used for untagged ones. */
    var rgPreamp: Int get() = sp.getInt("rgPreamp", 0); set(v) = sp.edit().putInt("rgPreamp", v).apply()
    var rgFallback: Int get() = sp.getInt("rgFallback", 0); set(v) = sp.edit().putInt("rgFallback", v).apply()
    /** Audiobookshelf server, login name and session token (never the password). */
    var absServer: String get() = str("absServer"); set(v) = put("absServer", v)
    var absUser: String get() = str("absUser"); set(v) = put("absUser", v)
    var absToken: String get() = str("absToken"); set(v) = put("absToken", v)
    /** Renews the token above, which newer servers only make valid for an hour. */
    val absRefresh: String get() = str("absRefresh")
    /** Saved together and straight away: losing a renewed key would mean signing in again. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun saveBookPass(token: String, refresh: String) { sp.edit().putString("absToken", token).putString("absRefresh", refresh).commit() }
    /** 4-digit PIN for this profile ("" = none). Asked when switching to it and for Settings. */
    var pin: String get() = str("pin"); set(v) = put("pin", v)
    /** Kids profile: only these libraries are used anywhere in the app (empty = no limit). */
    var allowedLibraries: Set<String>
        get() = sp.getStringSet("allowed", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("allowed", v).apply()
    val isKids: Boolean get() = allowedLibraries.isNotEmpty()
    /** Everything this profile stores, for copying to another TV. */
    fun export(): JSONObject = JSONObject().apply {
        // A renewing audiobook sign-in only works on one TV: two sharing it would keep signing each other out.
        val own = if (absRefresh.isNotBlank()) setOf("absToken", "absRefresh") else emptySet()
        sp.all.forEach { (k, v) ->
            if (k !in own) when (v) {
                is Set<*> -> put(k, JSONObject().put("set", JSONArray(v.map { it.toString() })))
                is Boolean, is Int, is Long, is Float, is String -> put(k, JSONObject().put(v.javaClass.simpleName, v))
            }
        }
    }
    fun import(o: JSONObject) {
        val e = sp.edit().clear()
        o.keys().forEach { k ->
            val w = o.getJSONObject(k)
            when {
                w.has("set") -> e.putStringSet(k, w.getJSONArray("set").let { a -> (0 until a.length()).map { a.getString(it) }.toSet() })
                w.has("Boolean") -> e.putBoolean(k, w.getBoolean("Boolean"))
                w.has("Integer") -> e.putInt(k, w.getInt("Integer"))
                w.has("Long") -> e.putLong(k, w.getLong("Long"))
                w.has("Float") -> e.putFloat(k, w.getDouble("Float").toFloat())
                w.has("String") -> e.putString(k, w.getString("String"))
            }
        }
        e.apply()
    }
    /** The last queue, so the app can carry on where it left off. */
    var savedQueue: String get() = str("queue"); set(v) = put("queue", v)
    /** Share the queue with your phone through the server. */
    var handoff: Boolean get() = sp.getBoolean("handoff", true); set(v) = sp.edit().putBoolean("handoff", v).apply()

    fun listen(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = sp.registerOnSharedPreferenceChangeListener(l)
    fun unlisten(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = sp.unregisterOnSharedPreferenceChangeListener(l)
    val isLoggedIn get() = server.isNotBlank() && user.isNotBlank() && password.isNotEmpty()
    val label: String get() = if (user.isBlank()) "New profile" else "$user · ${Uri.parse(normalizeServer(server)).host ?: server}"
    fun logout() = sp.edit().remove("password").remove("libraries").remove("queue").apply()
    fun clear() = sp.edit().clear().apply()
    /** Stable per-profile salt for request signing (see Subsonic). */
    val salt: String
        get() = str("salt").ifBlank { UUID.randomUUID().toString().replace("-", "").take(12).also { put("salt", it) } }
    fun api(): Subsonic? = if (isLoggedIn) Subsonic(server, user, password, awayServer, salt, allowedLibraries) else null
}

fun normalizeServer(s: String): String = s.trim().trimEnd('/').let {
    val withScheme = if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
    // Tailscale addresses (Funnel / Serve) only answer over https.
    val host = runCatching { java.net.URI(withScheme).host }.getOrNull() ?: ""
    if (withScheme.startsWith("http://") && host.endsWith(".ts.net")) "https://" + withScheme.removePrefix("http://") else withScheme
}

/** Subsonic token authentication: md5(password + salt), so the password itself is never sent. */
fun subsonicToken(password: String, salt: String): String =
    MessageDigest.getInstance("MD5").digest((password + salt).toByteArray()).joinToString("") { "%02x".format(it) }

/** Minimal Subsonic / OpenSubsonic client for Navidrome, with a home and an away address. */
class Subsonic(
    server: String, private val user: String, private val pass: String, away: String = "", fixedSalt: String = "",
    /** Kids profile: limit everything to these libraries. */
    val allowed: Set<String> = emptySet(),
) {
    private val roots = listOf(server, away).filter { it.isNotBlank() }.map(::normalizeServer).distinct()

    /** The address currently in use. */
    @Volatile var root: String = roots.first()
        private set
    val usingAway: Boolean get() = roots.size > 1 && root != roots.first()

    // A salt saved with the profile keeps cover-art links identical between launches, so the artwork cache works.
    private val salt = fixedSalt.ifBlank { UUID.randomUUID().toString().replace("-", "").take(12) }
    private val token = subsonicToken(pass, salt)

    companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(BookAuth)
            .build()
    }

    fun url(method: String, params: List<Pair<String, String>> = emptyList(), base: String = root): String {
        val q = params.joinToString("") { "&${it.first}=${Uri.encode(it.second)}" }
        return "$base/rest/$method?u=${Uri.encode(user)}&t=$token&s=$salt&v=1.16.1&c=Matazonic&f=json$q"
    }

    private fun callAt(base: String, method: String, params: List<Pair<String, String>>): JSONObject =
        http.newCall(Request.Builder().url(url(method, params, base)).build()).execute().use { r ->
            if (!r.isSuccessful) throw SubsonicException("Server replied ${r.code}")
            val body = JSONObject(r.body?.string() ?: "{}").optJSONObject("subsonic-response")
                ?: throw SubsonicException("That doesn't look like a Navidrome server")
            if (body.optString("status") != "ok") {
                throw SubsonicException(body.optJSONObject("error")?.optString("message") ?: "Unknown error")
            }
            body
        }

    /** Calls the current address; if it can't be reached, tries the other one and sticks with whichever works. */
    private suspend fun call(method: String, params: List<Pair<String, String>> = emptyList()): JSONObject =
        withContext(Dispatchers.IO) {
            try {
                callAt(root, method, params)
            } catch (e: IOException) {
                for (other in roots - root) {
                    try {
                        val res = callAt(other, method, params)
                        root = other
                        return@withContext res
                    } catch (_: IOException) { }
                }
                throw e
            }
        }

    /** Back on the home network? Switch back to the home address. */
    suspend fun preferHome() = withContext(Dispatchers.IO) {
        if (!usingAway) return@withContext
        runCatching { callAt(roots.first(), "ping", emptyList()); root = roots.first() }
    }

    suspend fun ping() { call("ping") }

    /** Leaves your queue on the server for your other devices. Sent as a form, because a long one doesn't fit in an address. */
    suspend fun saveQueue(ids: List<String>, current: String, position: Long) = withContext(Dispatchers.IO) {
        val form = okhttp3.FormBody.Builder().apply { ids.forEach { add("id", it) } }.add("current", current).add("position", "$position").build()
        http.newCall(Request.Builder().url(url("savePlayQueue")).post(form).build()).execute().use { if (!it.isSuccessful) throw SubsonicException("Server replied ${it.code}") }
    }

    suspend fun sharedQueue(): SharedQueue? {
        val o = call("getPlayQueue").optJSONObject("playQueue") ?: return null
        val a = o.optJSONArray("entry") ?: return null
        val list = (0 until a.length()).map { parseSong(a.getJSONObject(it)) }
        if (list.isEmpty()) return null
        return SharedQueue(list, list.indexOfFirst { it.id == o.optString("current") }.coerceAtLeast(0), o.optLong("position"), o.optString("changedBy"), o.optString("changed"))
    }

    suspend fun libraries(all: Boolean = false): List<Library> =
        (call("getMusicFolders").optJSONObject("musicFolders")?.optJSONArray("musicFolder") ?: JSONArray())
            .objects().map { Library(it.optString("id"), it.optString("name")) }
            .filter { all || allowed.isEmpty() || it.id in allowed }

    /** For a kids profile, asks each allowed library in turn when no library was given. */
    private suspend fun <T> limited(folder: String?, fetch: suspend (String?) -> List<T>): List<T> =
        if (folder != null || allowed.isEmpty()) fetch(folder)
        else coroutineScope { allowed.map { async { fetch(it) } }.awaitAll() }.flatten()

    suspend fun albumList(type: String, size: Int, folder: String?, offset: Int = 0, extra: List<Pair<String, String>> = emptyList()): List<Album> {
        if (folder == null && allowed.isNotEmpty()) {
            val all = limited(null) { albumList(type, size, it, offset, extra) }.distinctBy { it.id }
            return when (type) {
                "newest" -> all.sortedByDescending { it.created }
                "recent" -> all.sortedByDescending { it.played }
                "frequent" -> all.sortedByDescending { it.playCount }
                "alphabeticalByName", "starred" -> all.sortedBy { it.name.lowercase() }
                "byYear" -> all.sortedBy { it.year }
                else -> all.shuffled()
            }.take(size)
        }
        val p = mutableListOf("type" to type, "size" to size.toString(), "offset" to offset.toString())
        if (folder != null) p += "musicFolderId" to folder
        p += extra
        return (call("getAlbumList2", p).optJSONObject("albumList2")?.optJSONArray("album") ?: JSONArray())
            .objects().map(::parseAlbum)
    }

    suspend fun album(id: String): Pair<Album, List<Song>> {
        val o = call("getAlbum", listOf("id" to id)).getJSONObject("album")
        return parseAlbum(o) to (o.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong)
    }

    suspend fun randomSongs(size: Int, folder: String?, genre: String? = null): List<Song> {
        if (folder == null && allowed.isNotEmpty()) return limited(null) { randomSongs(size, it, genre) }.shuffled().take(size)
        val p = mutableListOf("size" to size.toString())
        if (folder != null) p += "musicFolderId" to folder
        if (!genre.isNullOrBlank()) p += "genre" to genre
        return (call("getRandomSongs", p).optJSONObject("randomSongs")?.optJSONArray("song") ?: JSONArray())
            .objects().map(::parseSong)
    }

    suspend fun playlists(): List<Playlist> =
        (call("getPlaylists").optJSONObject("playlists")?.optJSONArray("playlist") ?: JSONArray())
            .objects().map(::parsePlaylist)

    suspend fun playlist(id: String): Pair<Playlist, List<Song>> {
        val o = call("getPlaylist", listOf("id" to id)).getJSONObject("playlist")
        return parsePlaylist(o) to (o.optJSONArray("entry") ?: JSONArray()).objects().map(::parseSong)
    }

    suspend fun addToPlaylist(playlistId: String, songIds: List<String>) {
        call("updatePlaylist", listOf("playlistId" to playlistId) + songIds.map { "songIdToAdd" to it })
    }

    suspend fun createPlaylist(name: String, songIds: List<String>) {
        call("createPlaylist", listOf("name" to name) + songIds.map { "songId" to it })
    }

    suspend fun search(query: String): SearchResult {
        if (allowed.isNotEmpty()) {
            val parts = coroutineScope { allowed.map { async { searchIn(query, it) } }.awaitAll() }
            return SearchResult(
                parts.flatMap { it.artists }.distinctBy { it.id }, parts.flatMap { it.albums }.distinctBy { it.id },
                parts.flatMap { it.songs }.distinctBy { it.id },
            )
        }
        return searchIn(query, null)
    }

    private suspend fun searchIn(query: String, folder: String?): SearchResult {
        val p = mutableListOf("query" to query, "artistCount" to "12", "albumCount" to "20", "songCount" to "30")
        if (folder != null) p += "musicFolderId" to folder
        val o = call("search3", p)
            .optJSONObject("searchResult3") ?: return SearchResult(emptyList(), emptyList(), emptyList())
        return SearchResult(
            (o.optJSONArray("artist") ?: JSONArray()).objects().map(::parseArtist),
            (o.optJSONArray("album") ?: JSONArray()).objects().map(::parseAlbum),
            (o.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong),
        )
    }

    suspend fun artist(id: String): Pair<Artist, List<Album>> {
        val o = call("getArtist", listOf("id" to id)).getJSONObject("artist")
        return parseArtist(o) to (o.optJSONArray("album") ?: JSONArray()).objects().map(::parseAlbum)
    }

    suspend fun artists(): List<Artist> = limited(null) { f ->
        (call("getArtists", if (f != null) listOf("musicFolderId" to f) else emptyList()).optJSONObject("artists")?.optJSONArray("index") ?: JSONArray()).objects()
            .flatMap { (it.optJSONArray("artist") ?: JSONArray()).objects().map(::parseArtist) }
    }.distinctBy { it.id }.sortedBy { it.name.lowercase() }

    suspend fun starredSongs(): List<Song> =
        (call("getStarred2").optJSONObject("starred2")?.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong)

    suspend fun genres(): List<Genre> =
        (call("getGenres").optJSONObject("genres")?.optJSONArray("genre") ?: JSONArray()).objects()
            .map { Genre(it.optString("value"), it.optInt("albumCount")) }
            .filter { it.name.isNotBlank() && it.albumCount > 0 }
            .sortedBy { it.name.lowercase() }

    suspend fun radioStations(): List<RadioStation> =
        (call("getInternetRadioStations").optJSONObject("internetRadioStations")?.optJSONArray("internetRadioStation") ?: JSONArray())
            .objects().map { RadioStation(it.optString("id"), it.optString("name"), it.optString("streamUrl"), it.optString("homePageUrl")) }
            .filter { it.streamUrl.isNotBlank() }

    /** Biography and photo (Navidrome gets these from Last.fm / Spotify when set up). */
    suspend fun artistInfo(id: String): ArtistInfo {
        val o = call("getArtistInfo2", listOf("id" to id)).optJSONObject("artistInfo2") ?: return ArtistInfo("", null)
        val bio = o.optString("biography")
            .replace(Regex("<a [^>]*>.*?</a>\\.?"), "").replace(Regex("<[^>]+>"), "")
            .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").trim()
        val img = listOf("largeImageUrl", "mediumImageUrl").map { o.optString(it) }
            .firstOrNull { it.isNotBlank() && !it.contains("2a96cbd8b46e442fc41c2b86b821562f") }
        return ArtistInfo(bio, img)
    }

    suspend fun setRating(id: String, rating: Int) { call("setRating", listOf("id" to id, "rating" to rating.toString())) }

    suspend fun star(id: String, on: Boolean) { call(if (on) "star" else "unstar", listOf("id" to id)) }

    /** Songs like this one (needs Last.fm set up in Navidrome); falls back to random songs from the same genre. */
    suspend fun songRadio(song: Song, count: Int = 60): List<Song> {
        val similar = runCatching {
            (call("getSimilarSongs", listOf("id" to song.id, "count" to count.toString())).optJSONObject("similarSongs")
                ?.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong)
        }.getOrDefault(emptyList())
        val list = if (similar.size >= 5) similar else randomSongs(count, null, song.genre.ifBlank { null })
        return listOf(song) + list.filter { it.id != song.id }
    }

    suspend fun artistRadio(artist: Artist, count: Int = 60): List<Song> {
        val similar = runCatching {
            (call("getSimilarSongs2", listOf("id" to artist.id, "count" to count.toString())).optJSONObject("similarSongs2")
                ?.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong)
        }.getOrDefault(emptyList())
        if (similar.size >= 5) return similar
        val top = runCatching {
            (call("getTopSongs", listOf("artist" to artist.name, "count" to "50")).optJSONObject("topSongs")
                ?.optJSONArray("song") ?: JSONArray()).objects().map(::parseSong)
        }.getOrDefault(emptyList())
        if (top.isNotEmpty()) return top.shuffled()
        // Last resort: every song from the artist's albums.
        return artist(artist.id).second.take(10).flatMap { album(it.id).second }.shuffled().take(count)
    }

    /** Synced lyrics if the server has them (OpenSubsonic), otherwise plain lyrics. */
    suspend fun lyrics(song: Song): List<LyricLine> {
        val structured = runCatching {
            val list = call("getLyricsBySongId", listOf("id" to song.id)).optJSONObject("lyricsList")
                ?.optJSONArray("structuredLyrics") ?: JSONArray()
            val all = list.objects()
            val pick = all.firstOrNull { it.optBoolean("synced") } ?: all.firstOrNull()
            pick?.let { l ->
                val synced = l.optBoolean("synced")
                (l.optJSONArray("line") ?: JSONArray()).objects().map {
                    LyricLine(if (synced && it.has("start")) it.optLong("start") else null, it.optString("value"))
                }
            } ?: emptyList()
        }.getOrDefault(emptyList())
        if (structured.isNotEmpty()) return structured
        val plain = runCatching {
            call("getLyrics", listOf("artist" to song.artist, "title" to song.title)).optJSONObject("lyrics")?.optString("value") ?: ""
        }.getOrDefault("")
        return plain.lines().map { LyricLine(null, it) }.dropWhile { it.text.isBlank() }
    }

    // Navidrome's own API (the Subsonic one has no "most played songs" list).
    private var ndToken: String? = null

    suspend fun topSongs(count: Int): List<Song> = songStats("playCount", "DESC", count).filter { it.playCount > 0 }.map { it.song }

    /** Songs from Navidrome's own API, sorted by e.g. playCount, rating, createdAt or playDate. */
    suspend fun songStats(sort: String, order: String, count: Int): List<SongStat> = withContext(Dispatchers.IO) {
        val token = ndToken ?: run {
            val body = JSONObject().put("username", user).put("password", pass).toString()
                .toRequestBody("application/json".toMediaType())
            http.newCall(Request.Builder().url("$root/auth/login").post(body).build()).execute().use { r ->
                if (!r.isSuccessful) throw SubsonicException("Login for top songs failed (${r.code})")
                JSONObject(r.body?.string() ?: "{}").optString("token").ifEmpty { throw SubsonicException("No token") }
            }
        }.also { ndToken = it }
        val req = Request.Builder()
            .url("$root/api/song?_start=0&_end=$count&_sort=$sort&_order=$order")
            .header("x-nd-authorization", "Bearer $token")
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) { ndToken = null; throw SubsonicException("Top songs failed (${r.code})") }
            JSONArray(r.body?.string() ?: "[]").objects().map { o ->
                SongStat(Song(
                    id = o.optString("id"), title = o.optString("title"), artist = o.optString("artist"),
                    album = o.optString("album"), coverArt = o.optString("albumId").ifEmpty { null }?.let { "al-$it" },
                    duration = o.optDouble("duration", 0.0).toInt(), track = o.optInt("trackNumber"),
                    year = o.optInt("year"), suffix = o.optString("suffix"), bitRate = o.optInt("bitRate"),
                    artistId = o.optString("artistId"), albumId = o.optString("albumId"), genre = o.optString("genre"),
                    starred = o.optBoolean("starred"), rating = o.optInt("rating"),
                ), o.optInt("playCount"), o.optString("playDate"))
            }
        }
    }

    fun streamUrl(id: String, maxBitRate: Int = 0, offsetSec: Int = 0): String {
        val p = mutableListOf("id" to id)
        if (maxBitRate > 0) { p += "maxBitRate" to maxBitRate.toString(); p += "format" to "mp3" }
        if (offsetSec > 0) p += "timeOffset" to offsetSec.toString()
        return url("stream", p)
    }

    suspend fun scrobble(id: String, submission: Boolean) {
        call("scrobble", listOf("id" to id, "submission" to submission.toString(), "time" to System.currentTimeMillis().toString()))
    }

    fun coverUrl(id: String?, size: Int = 400): String? = id?.let { url("getCoverArt", listOf("id" to it, "size" to size.toString())) }
}

/** Applies the library picker: asks each selected library and merges the answers. */
class Music(val api: Subsonic, private val selected: () -> Set<String>) {
    private suspend fun <T> perLibrary(fetch: suspend (String?) -> List<T>): List<List<T>> {
        val sel = selected()
        return if (sel.isEmpty()) listOf(fetch(null))
        else coroutineScope { sel.map { async { fetch(it) } }.awaitAll() }
    }

    suspend fun albums(type: String, size: Int = 30): List<Album> {
        val lists = perLibrary { api.albumList(type, size, it) }
        if (lists.size == 1) return lists[0]
        val all = lists.flatten().distinctBy { it.id }
        return when (type) {
            "newest" -> all.sortedByDescending { it.created }
            "recent" -> all.sortedByDescending { it.played }
            "frequent" -> all.sortedByDescending { it.playCount }
            "starred" -> all.sortedBy { it.name.lowercase() }
            else -> all.shuffled()
        }.take(size)
    }

    /** Albums released between two years (e.g. a decade). */
    suspend fun albumsBetween(from: Int, to: Int, size: Int = 60): List<Album> =
        perLibrary { api.albumList("byYear", size, it, extra = listOf("fromYear" to "$from", "toYear" to "$to")) }
            .flatten().distinctBy { it.id }.shuffled().take(size)

    suspend fun randomSongs(size: Int = 100): List<Song> =
        perLibrary { api.randomSongs(size, it) }.flatten().shuffled().take(size)
}

private fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }

private fun parseAlbum(o: JSONObject) = Album(
    id = o.optString("id"),
    name = o.optString("name").ifEmpty { o.optString("title") },
    artist = o.optString("artist"),
    coverArt = o.optString("coverArt").ifEmpty { null },
    year = o.optInt("year"),
    created = o.optString("created"),
    played = o.optString("played"),
    playCount = o.optInt("playCount"),
    songCount = o.optInt("songCount"),
    artistId = o.optString("artistId"),
    genre = o.optString("genre"),
)

private fun parseSong(o: JSONObject) = Song(
    id = o.optString("id"),
    title = o.optString("title"),
    artist = o.optString("artist"),
    album = o.optString("album"),
    coverArt = o.optString("coverArt").ifEmpty { null },
    duration = o.optInt("duration"),
    track = o.optInt("track"),
    year = o.optInt("year"),
    suffix = o.optString("suffix"),
    bitRate = o.optInt("bitRate"),
    samplingRate = o.optInt("samplingRate"),
    trackGain = o.optJSONObject("replayGain")?.optDouble("trackGain")?.takeIf { !it.isNaN() },
    albumGain = o.optJSONObject("replayGain")?.optDouble("albumGain")?.takeIf { !it.isNaN() },
    trackPeak = o.optJSONObject("replayGain")?.optDouble("trackPeak")?.takeIf { !it.isNaN() && it > 0 },
    albumPeak = o.optJSONObject("replayGain")?.optDouble("albumPeak")?.takeIf { !it.isNaN() && it > 0 },
    starred = o.has("starred"),
    artistId = o.optString("artistId"),
    albumId = o.optString("albumId"),
    genre = o.optString("genre"),
    rating = o.optInt("userRating"),
)

private fun parsePlaylist(o: JSONObject) = Playlist(
    id = o.optString("id"),
    name = o.optString("name"),
    songCount = o.optInt("songCount"),
    duration = o.optInt("duration"),
    coverArt = o.optString("coverArt").ifEmpty { null },
    owner = o.optString("owner"),
)

private fun parseArtist(o: JSONObject) = Artist(
    id = o.optString("id"),
    name = o.optString("name"),
    coverArt = o.optString("coverArt").ifEmpty { null },
    albumCount = o.optInt("albumCount"),
)
