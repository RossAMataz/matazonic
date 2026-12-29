package com.matazonic.tv

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

sealed interface Screen {
    data object Login : Screen
    data object Home : Screen
    data class AlbumPage(val id: String) : Screen
    data class PlaylistPage(val id: String) : Screen
    data class ArtistPage(val id: String) : Screen
    data object NowPlaying : Screen
    data object Settings : Screen
    data object Wrapped : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeState.current = Themes.byName(Prefs(this).theme)
        PlayerConn.connect(applicationContext)
        handleWake(intent)
        DeepLink.handle(intent?.data)
        // Button presses from Matazonic Remote on a phone.
        RemoteApi.keySink = { code ->
            if (code == -1) startActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            else {
                val now = android.os.SystemClock.uptimeMillis()
                dispatchKeyEvent(android.view.KeyEvent(now, now, android.view.KeyEvent.ACTION_DOWN, code, 0))
                dispatchKeyEvent(android.view.KeyEvent(now, now + 40, android.view.KeyEvent.ACTION_UP, code, 0))
            }
        }
        setContent { MatazonicTheme { App() } }
    }

    override fun onStart() { super.onStart(); Handoff.look() }

    override fun onDestroy() {
        RemoteApi.keySink = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleWake(intent)
        DeepLink.handle(intent.data)
    }

    private fun handleWake(i: android.content.Intent?) {
        if (i?.getBooleanExtra("wake", false) != true) return
        i.removeExtra("wake")
        WakeAlarm.ringing = true
        if (android.os.Build.VERSION.SDK_INT >= 27) { setTurnScreenOn(true); setShowWhenLocked(true) }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    var profile by remember { mutableStateOf(Profiles.active(ctx)) }
    var serversVersion by remember { mutableStateOf(0) }
    val prefs = remember(profile) { Prefs(ctx, profile) }
    var api by remember(profile, serversVersion) { mutableStateOf(prefs.api()) }
    val stack = remember(profile) { mutableStateListOf<Screen>(if (prefs.isLoggedIn) Screen.Home else Screen.Login) }
    val home = remember(api) { HomeState() }
    fun go(s: Screen) { stack.add(s) }
    // Profile PIN: asked before switching to a locked profile and before opening its Settings.
    var pinFor by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }
    var settingsUnlocked by remember(profile) { mutableStateOf(false) }

    // Each profile keeps its own look, and the player follows the profile in use.
    LaunchedEffect(profile) { ThemeState.current = Themes.byName(prefs.theme) }
    LaunchedEffect(api) { PlayerConn.attach(api, prefs) }
    // Look for a new version once each time the app opens.
    LaunchedEffect(Unit) { Updater.check(quiet = true) }
    // Text typed on a phone remote: open Search with it.
    LaunchedEffect(RemoteApi.pendingSearch) {
        val q = RemoteApi.pendingSearch ?: return@LaunchedEffect
        RemoteApi.pendingSearch = null
        if (!prefs.isLoggedIn) return@LaunchedEffect
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        home.tab = Tab.Search
        home.search.query = q
    }
    LaunchedEffect(Unit) { WakeAlarm.schedule(ctx) }
    // An album chosen from the TV's home-screen row.
    LaunchedEffect(DeepLink.album, api) {
        val id = DeepLink.album ?: return@LaunchedEffect
        if (api == null) return@LaunchedEffect
        DeepLink.album = null
        stack.add(Screen.AlbumPage(id))
    }
    LaunchedEffect(WakeAlarm.ringing, api) {
        val a = api ?: return@LaunchedEffect
        if (WakeAlarm.ringing && WakeAlarm.ring(ctx, a) && stack.lastOrNull() != Screen.NowPlaying) stack.add(Screen.NowPlaying)
    }
    BackHandler(enabled = stack.size > 1) { stack.removeAt(stack.lastIndex) }

    fun switchTo(id: String, unlocked: Boolean = false) {
        val locked = Prefs(ctx, id).pin
        if (!unlocked && id != profile && locked.isNotEmpty()) {
            pinFor = locked to { pinFor = null; switchTo(id, unlocked = true) }
            return
        }
        pinFor = null
        if (Cast.active != null) Cast.stop(resumeHere = false)
        PlayerConn.controller?.stop()
        Profiles.setActive(ctx, id)
        profile = id
    }

    LaunchedEffect(profile) { CustomBg.load(prefs) }
    val backdrop = ThemeState.current.backdrop
    val backdropImage = ThemeState.current.backdropImage
    val ownBg = CustomBg.file
    if (ownBg != null) coil.compose.AsyncImage(
        coil.request.ImageRequest.Builder(ctx).data(ownBg).memoryCacheKey(ownBg.path).diskCachePolicy(coil.request.CachePolicy.DISABLED).build(),
        null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    ) else if (backdropImage != null) androidx.compose.foundation.Image(
        androidx.compose.ui.res.painterResource(backdropImage), null, Modifier.fillMaxSize(),
        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
    )
    Box(Modifier.fillMaxSize().then(if (backdrop != null) Modifier.background(backdrop) else Modifier).background(Bg)) {
        val a = api
        val onAlbum: (String) -> Unit = { go(Screen.AlbumPage(it)) }
        val onArtist: (String) -> Unit = { go(Screen.ArtistPage(it)) }
        val onNowPlaying: () -> Unit = { if (stack.lastOrNull() != Screen.NowPlaying) go(Screen.NowPlaying) }
        PlayerConn.openPlayer = onNowPlaying
        when (val s = stack.last()) {
            Screen.Login -> LoginScreen(prefs) { newApi ->
                api = newApi
                stack.clear(); stack.add(Screen.Home)
            }
            Screen.Home -> if (a != null) HomeScreen(
                api = a, prefs = prefs, state = home,
                onAlbum = onAlbum,
                onPlaylist = { go(Screen.PlaylistPage(it)) },
                onArtist = onArtist,
                onNowPlaying = onNowPlaying,
                onWrapped = { go(Screen.Wrapped) },
                onSettings = {
                    if (prefs.pin.isEmpty() || settingsUnlocked) go(Screen.Settings)
                    else pinFor = prefs.pin to { pinFor = null; settingsUnlocked = true; go(Screen.Settings) }
                },
            )
            is Screen.AlbumPage -> if (a != null) AlbumScreen(a, s.id, onNowPlaying, onAlbum, onArtist)
            is Screen.PlaylistPage -> if (a != null) PlaylistScreen(a, s.id, onNowPlaying, onAlbum, onArtist)
            is Screen.ArtistPage -> if (a != null) ArtistScreen(a, s.id, onAlbum, onNowPlaying)
            Screen.NowPlaying -> NowPlayingScreen(onAlbum, onArtist)
            Screen.Wrapped -> if (a != null) WrappedScreen(a, onNowPlaying) { stack.removeAt(stack.lastIndex) }
            Screen.Settings -> SettingsScreen(
                prefs, a,
                onSignOut = {
                    PlayerConn.controller?.stop()
                    prefs.logout(); api = null
                    stack.clear(); stack.add(Screen.Login)
                },
                onServersChanged = { serversVersion++ },
                onSwitchProfile = { switchTo(it) },
                onAddProfile = { switchTo(Profiles.add(ctx)) },
                onRemoveProfile = {
                    val gone = prefs.profileId
                    Profiles.remove(ctx, gone)
                    switchTo(Profiles.active(ctx))
                },
            )
        }
        AlbumHoldHost(a, onAlbum, onArtist, onNowPlaying)
        pinFor?.let { (pin, ok) ->
            PinDialog("Enter PIN", "This profile is locked", { pinFor = null }) { if (it == pin) { ok(); null } else "Wrong PIN" }
        }
        PairCodeOverlay()
        ToastHost()
    }
}
