package com.matazonic.tv

import androidx.compose.foundation.background
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    prefs: Prefs, api: Subsonic?, onSignOut: () -> Unit,
    onServersChanged: () -> Unit = {}, onSwitchProfile: (String) -> Unit = {}, onAddProfile: () -> Unit = {}, onRemoveProfile: () -> Unit = {},
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var crossfade by remember { mutableStateOf(prefs.crossfade) }
    var remote by remember { mutableStateOf(prefs.phoneRemote) }
    var artCache by remember { mutableStateOf(Profiles.artCacheMb(ctx)) }
    var home by remember { mutableStateOf(prefs.server) }
    var away by remember { mutableStateOf(prefs.awayServer) }
    var serverMsg by remember { mutableStateOf<String?>(null) }
    var finding by remember { mutableStateOf(false) }
    var foundServers by remember { mutableStateOf<List<String>?>(null) }
    val setScope = androidx.compose.runtime.rememberCoroutineScope()
    var cacheMsg by remember { mutableStateOf<String?>(null) }
    var theme by remember { mutableStateOf(prefs.theme) }
    var quality by remember { mutableStateOf(prefs.quality) }
    var gain by remember { mutableStateOf(prefs.replayGain) }
    var silence by remember { mutableStateOf(prefs.skipSilence) }
    var scrobble by remember { mutableStateOf(prefs.scrobble) }
    var eq by remember { mutableStateOf(prefs.eq) }
    var saver by remember { mutableStateOf(prefs.screensaver) }
    var party by remember { mutableStateOf(prefs.partyMode) }
    var hasPin by remember { mutableStateOf(prefs.pin.isNotEmpty()) }
    var settingPin by remember { mutableStateOf(false) }
    var pinMsg by remember { mutableStateOf<String?>(null) }
    var kidsLibs by remember { mutableStateOf(prefs.allowedLibraries) }
    var allLibs by remember { mutableStateOf<List<Library>>(emptyList()) }
    var pickingKids by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var alarmOn by remember { mutableStateOf(WakeAlarm.on(ctx)) }
    var alarmH by remember { mutableStateOf(WakeAlarm.hour(ctx)) }
    var alarmM by remember { mutableStateOf(WakeAlarm.minute(ctx)) }
    var alarmSrc by remember { mutableStateOf(WakeAlarm.source(ctx) to WakeAlarm.sourceName(ctx)) }
    var alarmLists by remember { mutableStateOf<List<Playlist>>(emptyList()) }
    LaunchedEffect(api) {
        if (api == null) return@LaunchedEffect
        allLibs = runCatching { api.libraries(all = true) }.getOrDefault(emptyList())
        alarmLists = runCatching { api.playlists() }.getOrDefault(emptyList())
    }
    fun saveAlarm() = WakeAlarm.save(ctx, alarmOn, alarmH, alarmM, alarmSrc.first, alarmSrc.second)
    val first = remember { FocusRequester() }
    var section by remember { mutableStateOf<String?>(null) }
    var lastSection by remember { mutableStateOf<String?>(null) }
    androidx.activity.compose.BackHandler(enabled = section != null) { lastSection = section; section = null }
    var rows by remember { mutableStateOf(HomeRows.load(prefs)) }
    val rowFocus = remember { mutableMapOf<String, FocusRequester>() }
    var refocus by remember { mutableStateOf<String?>(null) }
    var speed by remember { mutableStateOf(prefs.speed) }
    var boost by remember { mutableStateOf(prefs.boost) }
    var bass by remember { mutableStateOf(prefs.bass) }
    var mono by remember { mutableStateOf(prefs.mono) }
    var preamp by remember { mutableStateOf(prefs.rgPreamp) }
    var fallback by remember { mutableStateOf(prefs.rgFallback) }
    var pickingBg by remember { mutableStateOf(false) }
    var bgMsg by remember { mutableStateOf<String?>(null) }

    val sections = listOf(
        SettingsGroup("themes", "Themes & home screen", "Colours, backgrounds and which rows the home screen shows", androidx.compose.material.icons.Icons.Filled.Edit),
        SettingsGroup("profiles", "Profiles & servers", "Profiles, Navidrome and Audiobookshelf addresses, PIN, kids profile, sign out", androidx.compose.material.icons.Icons.Filled.Person),
        SettingsGroup("audio", "Audio", "Quality, equaliser, ReplayGain, crossfade, skip silence, speed, boosts and mono", androidx.compose.material.icons.Icons.Filled.PlayArrow),
        SettingsGroup("visuals", "Visuals", "Screensaver, your own background picture and the artwork cache", androidx.compose.material.icons.Icons.Filled.Star),
        SettingsGroup("connections", "Connections", "Phone remote, party mode and playing on other TVs", androidx.compose.material.icons.Icons.Filled.Phone),
        SettingsGroup("other", "Other", "Wake-up alarm, copy to another TV, play reporting, updates and about", androidx.compose.material.icons.Icons.Filled.Build),
    )
    val open = sections.firstOrNull { it.id == section }
    if (open == null) {
        SettingsMenu(sections, lastSection) { lastSection = it; section = it }
    } else LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 64.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill("‹ Settings", focusRequester = first) { lastSection = section; section = null }
                Spacer(Modifier.width(20.dp))
                Text(open.title, color = Ink, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.weight(1f))
                Wordmark(22)
            }
        }
        when (open.id) {
            "themes" -> {
            item {
                SettingsSection("Theme", "Changes the look of the whole app on this TV.") {
                    Themes.all.forEach { p ->
                        ThemeChoice(p, theme == p.name, null) {
                            theme = p.name; prefs.theme = p.name; ThemeState.current = p
                        }
                    }
                }
            }
            item {
                SettingsSection("Home screen rows", "Choose which rows show on the home screen and in what order. Move a row with ↑ and ↓; press Shown/Hidden to keep or remove it.") {
                    Pill("Reset to default") { rows = HomeRows.parse(""); HomeRows.save(prefs, rows) }
                }
                Column(Modifier.padding(start = 24.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    rows.forEachIndexed { i, r ->
                        val up = rowFocus.getOrPut(r.id + "u") { FocusRequester() }
                        val down = rowFocus.getOrPut(r.id + "d") { FocusRequester() }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Pill("↑", focusRequester = up) {
                                if (i > 0) { rows = HomeRows.move(rows, i, -1); HomeRows.save(prefs, rows); refocus = r.id + "u" }
                            }
                            Pill("↓", focusRequester = down) {
                                if (i < rows.lastIndex) { rows = HomeRows.move(rows, i, 1); HomeRows.save(prefs, rows); refocus = r.id + "d" }
                            }
                            Pill(if (r.shown) "Shown" else "Hidden", selected = r.shown) { rows = HomeRows.toggle(rows, i); HomeRows.save(prefs, rows) }
                            Text("${i + 1}. ${r.label}", color = if (r.shown) Ink else Muted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
                LaunchedEffect(refocus) { refocus?.let { delay(60); runCatching { rowFocus[it]?.requestFocus() }; refocus = null } }
            }
            }
            "profiles" -> {
            item {
                val ids = Profiles.ids(ctx)
                SettingsSection("Profiles", "Each profile has its own server login, libraries, theme and settings. Handy if more than one person uses this TV.") {
                    ids.forEach { id ->
                        val label = if (id == prefs.profileId) prefs.label else Prefs(ctx, id).label
                        Pill(label, selected = id == prefs.profileId) { if (id != prefs.profileId) onSwitchProfile(id) }
                    }
                    Pill("+ Add profile", onClick = onAddProfile)
                    if (ids.size > 1) Pill("Remove this profile", onClick = onRemoveProfile)
                }
            }
            item {
                val where = api?.let { if (it.usingAway) " Using the away address right now." else " Using the home address right now." } ?: ""
                SettingsSection(
                    "Server addresses",
                    "Matazonic uses the home address and switches to the away address if home can't be reached (for example your Tailscale address when you're out)." + where,
                ) {
                    SettingsField("Home address", home) { home = it }
                    SettingsField("Away address (optional)", away) { away = it }
                    Pill("Save addresses") {
                        if (home.isBlank()) { serverMsg = "The home address can't be empty"; return@Pill }
                        prefs.server = home.trim(); prefs.awayServer = away.trim(); serverMsg = "Saved"; onServersChanged()
                    }
                    Pill(if (finding) "Searching your Wi-Fi…" else "Find Navidrome on my Wi-Fi") {
                        if (finding) return@Pill
                        finding = true; foundServers = null; serverMsg = null
                        setScope.launch {
                            foundServers = NavidromeFinder.scan()
                            finding = false
                            if (foundServers.isNullOrEmpty()) serverMsg = "Couldn't find Navidrome on this Wi-Fi (it looks on ports 4533, 80 and 8080)"
                        }
                    }
                    foundServers?.forEach { url ->
                        Pill("Use $url at home", selected = normalizeServer(home) == url) {
                            setScope.launch {
                                serverMsg = "Checking $url…"
                                runCatching { Subsonic(url, prefs.user, prefs.password, "", prefs.salt).ping() }
                                    .onSuccess {
                                        val old = normalizeServer(prefs.server)
                                        if (old != url && prefs.awayServer.isBlank()) { prefs.awayServer = old; away = old }
                                        prefs.server = url; home = url
                                        serverMsg = "Saved. Home uses $url, and the away address when you're out."
                                        onServersChanged()
                                    }
                                    .onFailure { serverMsg = "That server didn't accept your login: ${it.message}" }
                            }
                        }
                    }
                    serverMsg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
            item { AudiobookshelfSettings(prefs) }
            item {
                SettingsSection("Profile PIN", if (hasPin) "This profile is locked. The PIN is needed to switch to it and to open Settings." else "Lock this profile with a 4-digit PIN, so others on this TV can't switch to it or change its settings.") {
                    Pill(if (hasPin) "Change PIN" else "Set PIN") { settingPin = true }
                    if (hasPin) Pill("Remove PIN") { prefs.pin = ""; hasPin = false; pinMsg = "PIN removed" }
                    pinMsg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
            item {
                val names = allLibs.filter { it.id in kidsLibs }.joinToString(", ") { it.name }
                SettingsSection(
                    "Kids profile",
                    if (kidsLibs.isNotEmpty()) "This profile only shows: $names. Set a PIN below so it can't be changed. Smart lists and Wrapped are hidden."
                    else "Limit this profile to chosen libraries (for example Xmas, Soundtracks and Now That's) for home rows, search, browse and mixes. For a watertight lock, also give the kids their own Navidrome login with only those libraries.",
                ) {
                    Pill(if (kidsLibs.isEmpty()) "Make this a kids profile" else "Change libraries") { pickingKids = true }
                    if (kidsLibs.isNotEmpty()) Pill("Turn off kids profile") {
                        kidsLibs = emptySet(); prefs.allowedLibraries = emptySet(); onServersChanged()
                    }
                }
            }
            item {
                SettingsSection("Account", "Signed in as ${prefs.user} on ${prefs.server}") {
                    Pill("Sign out", onClick = onSignOut)
                }
            }            }
            "audio" -> {
            item {
                SettingsSection("Streaming quality", "Original plays your FLAC and MP3 files untouched. Lower settings convert to MP3 on the server, handy over Tailscale or a weak connection.") {
                    listOf(0 to "Original", 320 to "320 kbps", 256 to "256 kbps", 192 to "192 kbps", 128 to "128 kbps").forEach { (v, label) ->
                        Pill(label, selected = quality == v) { quality = v; prefs.quality = v }
                    }
                }
            }
            item {
                SettingsSection("Equaliser", "Shapes the sound: more bass, brighter treble, clearer vocals and so on.") {
                    EqPresets.names.forEach { n -> Pill(n, selected = eq == n) { eq = n; prefs.eq = n } }
                }
            }
            item {
                SettingsSection("ReplayGain", "Evens out loudness between songs using the ReplayGain tags in your files. Album keeps the volume flow of an album intact.") {
                    listOf("off" to "Off", "track" to "Track", "album" to "Album").forEach { (v, label) ->
                        Pill(label, selected = gain == v) { gain = v; prefs.replayGain = v }
                    }
                }
            }
            item {
                SettingsSection("Crossfade", "Fades each song out at the end and the next one in, for smoother changes between tracks.") {
                    listOf(0 to "Off", 2 to "2 s", 4 to "4 s", 6 to "6 s", 10 to "10 s").forEach { (v, label) ->
                        Pill(label, selected = crossfade == v) { crossfade = v; prefs.crossfade = v }
                    }
                }
            }
            item {
                SettingsSection("Skip silence", "Trims silent gaps at the start and end of tracks.") {
                    Pill("Off", selected = !silence) { silence = false; prefs.skipSilence = false }
                    Pill("On", selected = silence) { silence = true; prefs.skipSilence = true }
                }
            }
            item {
                SettingsSection("ReplayGain fine-tuning", "Adjust: raises or lowers every tagged song by this much. Untagged songs: the level used for songs without ReplayGain tags.") {
                    Text("Adjust", color = Muted, fontSize = 16.sp, modifier = Modifier.padding(end = 4.dp))
                    listOf(-6, -3, 0, 3, 6).forEach { v -> Pill(if (v > 0) "+$v dB" else "$v dB", selected = preamp == v) { preamp = v; prefs.rgPreamp = v } }
                    Text("Untagged songs", color = Muted, fontSize = 16.sp, modifier = Modifier.padding(start = 16.dp, end = 4.dp))
                    listOf(-9, -6, -3, 0).forEach { v -> Pill("$v dB", selected = fallback == v) { fallback = v; prefs.rgFallback = v } }
                }
            }
            item {
                SettingsSection("Playback speed", "Speeds up or slows down playback without changing the pitch. Handy for audiobooks and podcasts.") {
                    listOf(0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f).forEach { v ->
                        Pill(if (v == 1f) "Normal" else "${v}×", selected = speed == v) { speed = v; prefs.speed = v }
                    }
                }
            }
            item {
                SettingsSection("Volume boost", "Makes everything louder than the TV's own maximum, for quiet TVs or soft recordings. Turn it down if you hear distortion.") {
                    listOf(0 to "Off", 3 to "+3 dB", 6 to "+6 dB", 9 to "+9 dB", 12 to "+12 dB").forEach { (v, label) -> Pill(label, selected = boost == v) { boost = v; prefs.boost = v } }
                }
            }
            item {
                SettingsSection("Bass boost", "Adds weight to the low end. Works best with a soundbar or headphones.") {
                    listOf(0 to "Off", 300 to "Light", 600 to "Medium", 1000 to "Strong").forEach { (v, label) -> Pill(label, selected = bass == v) { bass = v; prefs.bass = v } }
                }
            }
            item {
                SettingsSection("Mono", "Plays both channels through each speaker, for a single speaker or a one-sided hearing setup.") {
                    Pill("Off", selected = !mono) { mono = false; prefs.mono = false }
                    Pill("On", selected = mono) { mono = true; prefs.mono = true }
                }
            }
            item {
                Text("Gapless playback is always on. Changes to quality apply to the next thing you play.", color = Muted, fontSize = 14.sp)
            }
            }
            "visuals" -> {
            item {
                SettingsSection("Screensaver", "Shown on the player after 3 minutes without pressing anything. Visualiser shows moving bars in your theme's colours; Clock shows a big clock with what's playing.") {
                    listOf("Cover", "Visualiser", "Clock").forEach { v -> Pill(v, selected = saver == v) { saver = v; prefs.screensaver = v } }
                }
            }
            item {
                SettingsSection(
                    "Background picture",
                    if (CustomBg.file != null) "Using your own picture behind every screen of this profile. The theme still sets the colours."
                    else "Use your own picture instead of the theme's background: pick one from a folder on this TV or a USB stick, or send one from your phone with the web remote (TV tab › Background).",
                ) {
                    Pill("Choose from a folder") { pickingBg = true }
                    if (CustomBg.file != null) Pill("Use the theme's background") { CustomBg.clear(prefs); bgMsg = "Back to the theme's own background" }
                    bgMsg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }
            item {
                SettingsSection("Artwork cache", "Keeps album covers on this device so they appear instantly instead of loading from the server each time. A new size applies the next time Matazonic opens.") {
                    listOf(0 to "Off", 100 to "100 MB", 250 to "250 MB", 500 to "500 MB").forEach { (v, label) ->
                        Pill(label, selected = artCache == v) { artCache = v; Profiles.setArtCacheMb(ctx, v); cacheMsg = "Applies next time Matazonic opens" }
                    }
                    Pill("Clear artwork cache") {
                        val loader = coil.Coil.imageLoader(ctx)
                        loader.diskCache?.clear(); loader.memoryCache?.clear()
                        cacheMsg = "Artwork cache cleared"
                    }
                    cacheMsg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
                }
            }            }
            "connections" -> {
            item {
                var share by remember { mutableStateOf(prefs.handoff) }
                SettingsSection("Carry on from your phone", "Start something on your phone and finish it here, or the other way round. Needs Matazonic 0.16 or newer on the phone, signed in as the same person.") {
                    Pill("On", selected = share) { share = true; prefs.handoff = true }
                    Pill("Off", selected = !share) { share = false; prefs.handoff = false; Handoff.found = null }
                }
            }
            item {
                SettingsSection("Phone remote", "Control Matazonic from your phone on the same Wi-Fi. iPhone or any phone: scan Web remote. Android: scan Android app for Matazonic Remote. Phones pair once with a code shown on the TV.") {
                    Pill("On", selected = remote) { remote = true; prefs.phoneRemote = true; PhoneRemote.start(ctx) }
                    Pill("Off", selected = !remote) { remote = false; prefs.phoneRemote = false; PhoneRemote.stop() }
                    var pairedCount by remember { mutableStateOf(RemoteApi.pairedDevices().size) }
                    if (pairedCount > 0) Pill("Forget $pairedCount paired phone" + if (pairedCount == 1) "" else "s") { RemoteApi.forgetAll(); pairedCount = 0 }
                }
                val addr = PhoneRemote.address
                if (remote && addr != null) Row(Modifier.padding(start = 24.dp, top = 14.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
                    listOf(
                        Triple("Web remote", "iPhone and any phone", addr),
                        Triple("Android app", "Matazonic Remote", "https://github.com/RossAMataz/matazonic/releases/latest/download/MatazonicRemote.apk"),
                    ).forEach { (label, sub, link) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val qr = remember(link) { PhoneRemote.qr(link).asImageBitmap() }
                            androidx.compose.foundation.Image(qr, "QR code: $label", Modifier.size(140.dp).clip(RoundedCornerShape(8.dp)))
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text(label, color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                Text(sub, color = Muted, fontSize = 15.sp)
                                if (link == addr) Text(addr, color = Cyan, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
            }
            item {
                SettingsSection("Party mode", "When on, anyone using the phone remote page can search your music and add songs to the queue. They need to be on the same Wi-Fi, and the phone remote must be on.") {
                    Pill("Off", selected = !party) { party = false; prefs.partyMode = false; PhoneRemote.party = false }
                    Pill("On", selected = party) {
                        party = true; prefs.partyMode = true; PhoneRemote.party = true
                        if (!remote) { remote = true; prefs.phoneRemote = true; PhoneRemote.start(ctx) }
                    }
                }
            }
            item { MultiRoomSettings() }
            }
            "other" -> {
            item {
                val time = "%02d:%02d".format(alarmH, alarmM)
                SettingsSection("Wake-up alarm", if (alarmOn) "On: Matazonic opens at $time every day and fades in ${alarmSrc.second}. The TV needs to be left on standby (not switched off at the wall)." else "Opens Matazonic at a set time each day and gently fades in a playlist.") {
                    Pill("Off", selected = !alarmOn) { alarmOn = false; saveAlarm() }
                    Pill("On", selected = alarmOn) { alarmOn = true; saveAlarm() }
                    Pill("− 1 hour") { alarmH = (alarmH + 23) % 24; saveAlarm() }
                    Text(time, color = Cyan, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(horizontal = 6.dp))
                    Pill("+ 1 hour") { alarmH = (alarmH + 1) % 24; saveAlarm() }
                    Pill("− 5 min") { alarmM = (alarmM + 55) % 60; saveAlarm() }
                    Pill("+ 5 min") { alarmM = (alarmM + 5) % 60; saveAlarm() }
                }
                if (alarmOn) Column(Modifier.padding(start = 24.dp, top = 10.dp)) {
                    Text("Wake up to", color = Muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 8.dp))
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        (listOf("favourites" to "Favourite songs") + alarmLists.map { it.id to it.name }).forEach { (id, name) ->
                            Pill(name, selected = alarmSrc.first == id) { alarmSrc = id to name; saveAlarm() }
                        }
                    }
                }
            }
            item {
                SettingsSection(
                    "Copy to another TV",
                    if (ShareSetup.active) "Sharing for 10 minutes. On the other TV choose Copy from another TV (on its sign-in screen, or here in Settings) and type the code."
                    else "Copies every profile, login, theme and setting to another Matazonic TV on the same Wi-Fi.",
                ) {
                    if (ShareSetup.active) {
                        Text(ShareSetup.code ?: "", color = Cyan, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 6.sp, modifier = Modifier.padding(end = 10.dp))
                        Pill("Stop sharing") { ShareSetup.stop() }
                    } else Pill("Share this setup") { ShareSetup.start(ctx) }
                    Pill("Copy from another TV") { copying = true }
                }
            }
            item {
                SettingsSection("Report plays to Navidrome", "Keeps Most played and Jump back in up to date, and scrobbles to Last.fm or ListenBrainz if you've set that up in Navidrome.") {
                    Pill("On", selected = scrobble) { scrobble = true; prefs.scrobble = true }
                    Pill("Off", selected = !scrobble) { scrobble = false; prefs.scrobble = false }
                }
            }
            item {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val status = when {
                    Updater.downloading -> "Downloading… ${(Updater.progress * 100).toInt()}%"
                    Updater.checking -> "Checking…"
                    Updater.available -> "Version ${Updater.latest?.version} is available. You have ${Updater.current}."
                    else -> Updater.message ?: "You have version ${Updater.current}."
                }
                SettingsSection("Updates", status) {
                    if (Updater.available) Pill("Download & install v${Updater.latest?.version}", selected = true) {
                        if (!Updater.downloading) scope.launch { Updater.downloadAndInstall(ctx) }
                    }
                    Pill("Check for updates") { scope.launch { Updater.check() } }
                }
                if (Updater.available || Updater.message != null) {
                    val extra = if (Updater.available) Updater.message ?: Updater.latest?.notes?.lineSequence()?.firstOrNull { it.isNotBlank() } else null
                    if (!extra.isNullOrBlank()) Text(extra, color = Muted, fontSize = 14.sp, modifier = Modifier.padding(start = 24.dp, top = 6.dp))
                }
            }
            item {
                SettingsSection("About", "Matazonic ${Updater.current} · free and open source (GPL-3.0). Source code, releases and issues: github.com/RossAMataz/matazonic") {}
            }
            }
        }
    }
    LaunchedEffect(section) { if (section != null) { delay(150); runCatching { first.requestFocus() } } }
    if (pickingKids && allLibs.isNotEmpty()) LibraryPicker(allLibs, kidsLibs, onDismiss = { pickingKids = false }) { sel ->
        pickingKids = false
        kidsLibs = sel; prefs.allowedLibraries = sel; prefs.selectedLibraries = emptySet()
        onServersChanged()
    }
    if (copying) CopySetupDialog({ copying = false }) { (ctx as? android.app.Activity)?.recreate() }
    if (settingPin) NewPinDialog({ settingPin = false }) { prefs.pin = it; hasPin = true; settingPin = false; pinMsg = "PIN set" }
    if (pickingBg) BackgroundPicker(prefs, { pickingBg = false }) { bgMsg = it; pickingBg = false }
}

data class SettingsGroup(val id: String, val title: String, val blurb: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

/** The first Settings page: one tile per section. */
@Composable
private fun SettingsMenu(groups: List<SettingsGroup>, last: String?, onOpen: (String) -> Unit) {
    val focus = remember { groups.associate { it.id to FocusRequester() } }
    Column(Modifier.fillMaxSize().padding(horizontal = 64.dp, vertical = 36.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = Ink, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.weight(1f))
            Wordmark(24)
        }
        Spacer(Modifier.height(20.dp))
        groups.chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp), modifier = Modifier.padding(bottom = 22.dp)) {
                line.forEach { g ->
                    Focusable(
                        { onOpen(g.id) }, Modifier.weight(1f).height(190.dp), RoundedCornerShape(18.dp), focus[g.id], focusScale = 1.04f,
                        background = { if (it) PanelHi else Panel.copy(alpha = 0.7f) },
                    ) { f ->
                        Column(Modifier.padding(22.dp)) {
                            androidx.compose.material3.Icon(g.icon, null, Modifier.size(34.dp), tint = if (f) Pink else Cyan)
                            Spacer(Modifier.height(12.dp))
                            Text(g.title, color = Ink, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Text(g.blurb, color = Muted, fontSize = 14.sp, maxLines = 3, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { focus[last ?: groups.first().id]?.requestFocus() } }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun SettingsSection(title: String, description: String, options: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Panel.copy(alpha = 0.6f), RoundedCornerShape(16.dp)).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title, color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Text(description, color = Muted, fontSize = 15.sp)
        Spacer(Modifier.height(8.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { options() }
    }
}

@Composable
private fun ThemeChoice(p: Palette, selected: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    Focusable(
        onClick, Modifier, RoundedCornerShape(50), focus,
        background = { when { it -> Pink; selected -> PanelHi; else -> Panel } },
    ) { f ->
        Row(Modifier.padding(start = 10.dp, end = 20.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Little swatch: the theme's background and accent.
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(
                    p.backdrop ?: Brush.linearGradient(listOf(p.bg.copy(alpha = 1f), p.bg.copy(alpha = 1f), p.accent)), CircleShape,
                ).border(2.dp, if (selected) p.accent else Color.Transparent, CircleShape)
            ) {
                p.backdropImage?.let {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(it), null, Modifier.size(28.dp), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(
                if (selected && !f) "✓ ${p.name}" else p.name,
                color = if (f) OnAccent else if (selected) Cyan else Ink,
                fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
fun SettingsField(label: String, value: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Pink, unfocusedBorderColor = PanelHi, focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
            focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
        ),
        modifier = Modifier.width(420.dp),
    )
}
