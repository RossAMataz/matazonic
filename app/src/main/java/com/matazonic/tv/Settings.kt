package com.matazonic.tv

import androidx.compose.foundation.background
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

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 64.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Settings", color = Ink, fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.weight(1f))
                Wordmark(24)
            }
        }
        item {
            Section("Theme", "Changes the look of the whole app on this TV.") {
                Themes.all.forEach { p ->
                    ThemeChoice(p, theme == p.name, if (p.name == theme) first else null) {
                        theme = p.name; prefs.theme = p.name; ThemeState.current = p
                    }
                }
            }
        }
        item {
            val ids = Profiles.ids(ctx)
            Section("Profiles", "Each profile has its own server login, libraries, theme and settings. Handy if more than one person uses this TV.") {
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
            Section(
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
        item {
            Section("Streaming quality", "Original plays your FLAC and MP3 files untouched. Lower settings convert to MP3 on the server, handy over Tailscale or a weak connection.") {
                listOf(0 to "Original", 320 to "320 kbps", 256 to "256 kbps", 192 to "192 kbps", 128 to "128 kbps").forEach { (v, label) ->
                    Pill(label, selected = quality == v) { quality = v; prefs.quality = v }
                }
            }
        }
        item {
            Section("Equaliser", "Shapes the sound: more bass, brighter treble, clearer vocals and so on.") {
                EqPresets.names.forEach { n -> Pill(n, selected = eq == n) { eq = n; prefs.eq = n } }
            }
        }
        item {
            Section("ReplayGain", "Evens out loudness between songs using the ReplayGain tags in your files. Album keeps the volume flow of an album intact.") {
                listOf("off" to "Off", "track" to "Track", "album" to "Album").forEach { (v, label) ->
                    Pill(label, selected = gain == v) { gain = v; prefs.replayGain = v }
                }
            }
        }
        item {
            Section("Skip silence", "Trims silent gaps at the start and end of tracks.") {
                Pill("Off", selected = !silence) { silence = false; prefs.skipSilence = false }
                Pill("On", selected = silence) { silence = true; prefs.skipSilence = true }
            }
        }
        item {
            Section("Crossfade", "Fades each song out at the end and the next one in, for smoother changes between tracks.") {
                listOf(0 to "Off", 2 to "2 s", 4 to "4 s", 6 to "6 s", 10 to "10 s").forEach { (v, label) ->
                    Pill(label, selected = crossfade == v) { crossfade = v; prefs.crossfade = v }
                }
            }
        }
        item {
            Section("Screensaver", "Shown on the player after 3 minutes without pressing anything. Visualiser shows moving bars in your theme's colours; Clock shows a big clock with what's playing.") {
                listOf("Cover", "Visualiser", "Clock").forEach { v -> Pill(v, selected = saver == v) { saver = v; prefs.screensaver = v } }
            }
        }
        item {
            Section("Artwork cache", "Keeps album covers on this device so they appear instantly instead of loading from the server each time. A new size applies the next time Matazonic opens.") {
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
        }
        item {
            Section("Phone remote", "Control Matazonic from your phone on the same Wi-Fi. iPhone or any phone: scan Web remote. Android: scan Android app for Matazonic Remote. Phones pair once with a code shown on the TV.") {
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
            Section("Party mode", "When on, anyone using the phone remote page can search your music and add songs to the queue. They need to be on the same Wi-Fi, and the phone remote must be on.") {
                Pill("Off", selected = !party) { party = false; prefs.partyMode = false; PhoneRemote.party = false }
                Pill("On", selected = party) {
                    party = true; prefs.partyMode = true; PhoneRemote.party = true
                    if (!remote) { remote = true; prefs.phoneRemote = true; PhoneRemote.start(ctx) }
                }
            }
        }
        item {
            Section("Profile PIN", if (hasPin) "This profile is locked. The PIN is needed to switch to it and to open Settings." else "Lock this profile with a 4-digit PIN, so others on this TV can't switch to it or change its settings.") {
                Pill(if (hasPin) "Change PIN" else "Set PIN") { settingPin = true }
                if (hasPin) Pill("Remove PIN") { prefs.pin = ""; hasPin = false; pinMsg = "PIN removed" }
                pinMsg?.let { Text(it, color = Cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp)) }
            }
        }
        item {
            val time = "%02d:%02d".format(alarmH, alarmM)
            Section("Wake-up alarm", if (alarmOn) "On: Matazonic opens at $time every day and fades in ${alarmSrc.second}. The TV needs to be left on standby (not switched off at the wall)." else "Opens Matazonic at a set time each day and gently fades in a playlist.") {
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
            val names = allLibs.filter { it.id in kidsLibs }.joinToString(", ") { it.name }
            Section(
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
            Section(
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
            Section("Report plays to Navidrome", "Keeps Most played and Jump back in up to date, and scrobbles to Last.fm or ListenBrainz if you've set that up in Navidrome.") {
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
            Section("Updates", status) {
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
            Section("Account", "Signed in as ${prefs.user} on ${prefs.server}") {
                Pill("Sign out", onClick = onSignOut)
            }
        }
        item {
            Text("Gapless playback is always on. Changes to quality apply to the next thing you play.", color = Muted, fontSize = 14.sp)
        }
    }
    LaunchedEffect(Unit) { delay(150); runCatching { first.requestFocus() } }
    if (pickingKids && allLibs.isNotEmpty()) LibraryPicker(allLibs, kidsLibs, onDismiss = { pickingKids = false }) { sel ->
        pickingKids = false
        kidsLibs = sel; prefs.allowedLibraries = sel; prefs.selectedLibraries = emptySet()
        onServersChanged()
    }
    if (copying) CopySetupDialog({ copying = false }) { (ctx as? android.app.Activity)?.recreate() }
    if (settingPin) NewPinDialog({ settingPin = false }) { prefs.pin = it; hasPin = true; settingPin = false; pinMsg = "PIN set" }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, description: String, options: @Composable () -> Unit) {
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
private fun SettingsField(label: String, value: String, onChange: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Pink, unfocusedBorderColor = PanelHi, focusedLabelColor = Cyan, unfocusedLabelColor = Muted,
            focusedTextColor = Ink, unfocusedTextColor = Ink, cursorColor = Pink,
        ),
        modifier = Modifier.width(420.dp),
    )
}
