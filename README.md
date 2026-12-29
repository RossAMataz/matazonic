<p align="center"><img src="docs/logo.png" alt="Matazonic" width="520"></p>

<p align="center"><b>A music player for Navidrome, built for Android TV and Fire TV remotes.</b><br>
Free and open source (GPL-3.0). No ads, no accounts, no tracking.</p>

<p align="center">
  <a href="https://github.com/RossAMataz/matazonic/actions/workflows/ci.yml"><img alt="Build and test" src="https://github.com/RossAMataz/matazonic/actions/workflows/ci.yml/badge.svg"></a>
  <a href="LICENSE"><img alt="Licence: GPL-3.0" src="https://img.shields.io/badge/licence-GPL--3.0-blue"></a>
</p>

<p align="center">
  <a href="https://github.com/RossAMataz/matazonic/releases/latest"><b>Download the latest release</b></a> ·
  <a href="#features">Features</a> ·
  <a href="#privacy-and-permissions">Privacy and permissions</a> ·
  <a href="#build-it-yourself">Build it yourself</a>
</p>

---

Most Subsonic/Navidrome apps are phone apps stretched onto a TV. Matazonic is designed around the D-pad: big focus highlights, a side menu, and every feature reachable with the remote's arrows, OK, Back and ≡ (Menu) buttons.

It talks **only to your own Navidrome server** (plus GitHub, to check for updates). It works with any server that speaks the Subsonic / OpenSubsonic API; a few extras (Top tracks, Smart lists, Your year) use Navidrome's own API.

## Screenshots

| Home (Xmas theme) | Player |
|---|---|
| ![Home](docs/screenshots/home-xmas.png) | ![Player](docs/screenshots/player.png) |
| **Home (Cool theme)** | **Decades and mixes (Bhoys theme)** |
| ![Home, Cool theme](docs/screenshots/home-cool.png) | ![Decades](docs/screenshots/home-bhoys-decades.png) |
| **Your year in music** | **Top songs** |
| ![Wrapped](docs/screenshots/wrapped.png) | ![Top songs](docs/screenshots/wrapped-top-songs.png) |

Theme backgrounds: ![Themes](docs/screenshots/theme-backgrounds.jpg)

## Features

**Home**
- Side menu: Home, Search, Library, Playlists, Audiobooks, Now playing, Your year, Settings
- Choose which home rows show and in what order (Settings › Themes & home screen)
- Continue listening, quick tiles (Favourite albums, Most played, Rediscover, On this day)
- Your mixes (by genre, each with its own artwork), Decades, Because you played…, Recently played, Recently added, Discover, internet radio
- Choose all Navidrome libraries or only some
- A mini player on every tab
- ≡ (Menu) on any album: play, shuffle, play next, add to queue, add to playlist, go to artist

**Playing**
- Blurred-artwork player with Up next or synced lyrics beside it, and full-screen karaoke lyrics
- Equaliser presets, ReplayGain (track/album, with adjustment and a level for untagged songs), crossfade, skip silence
- Playback speed, volume boost, bass boost and mono
- Sleep timer that fades out; wake-up alarm that fades in
- Transcoding (320–128 kbps MP3) with working seeking
- Song radio and artist radio, star ratings, favourites, queue editing, save queue as playlist
- Cast to DLNA / UPnP speakers and amplifiers
- Visualiser, clock and artwork screensavers
- **Audiobookshelf**: audiobooks and podcasts, with your place kept in sync with the server

**Browsing**
- Search songs, albums, artists and playlists, with voice search where the device supports it
- Browse artists, albums A–Z, genres and years; artist pages with bio and photo
- Server playlists, and smart lists (Top rated, Five stars, Never played, Forgotten favourites…)
- Your year in music: minutes listened, top songs, artists, albums and genre

**Household**
- Profiles, with an optional 4-digit PIN
- Kids profile limited to chosen libraries
- Carry on from your phone: start something in Matazonic Mobile (0.16 or newer) and finish it on the TV, or the other way round
- Phone remote page (scan a QR code); optional party mode so guests can add songs
- Copy your whole setup to another TV with a 6-digit code
- **Multi-room**: move what's playing to another TV, or play on two TVs at once in sync
- Home and away server addresses (great with Tailscale), and "Find Navidrome on my Wi-Fi"

**Themes**: Retro, Dark, Light, Cool, Warm, Glass, Spoti, Applify, Bhoys, Suzi Mode and Xmas, or your own background picture (from a folder on the TV, a USB stick, or sent from your phone).

**Also**: a Matazonic row on the Google TV / Android TV home screen (recently played albums), and screen-reader (TalkBack) labels on every control.

## Matazonic Remote (phone)

Control the TV from your phone, on the same Wi-Fi:

- **Android app** (`MatazonicRemote.apk`): a Fire TV-style D-pad, volume (including the phone's own volume buttons), favourites, artists, playlists and albums, search, party mode and switching between TVs. It finds Matazonic TVs on the Wi-Fi by itself and takes on the TV's theme.
- **Web remote** for iPhone and any other phone: scan the *Web remote* QR code in the TV's Settings → Phone remote. It has the same D-pad, volume, library and party mode in the browser, and can be added to the home screen.

- **Home-screen widget and notification controls** in the Android app: play, pause, skip and volume without opening it.
- **Watch app** (`MatazonicWatch.apk`, Wear OS 3+): play/pause, skip, favourite, and volume with the crown. It connects straight to the TV over the watch's own Wi-Fi, so it doesn't need Google services or the phone.

A phone or watch pairs once by typing a 4-digit code shown on the TV. Unpaired phones can only see what's playing and, while party mode is on, add songs.

## Matazonic Mobile (phone player)

Want your music on your phone too? [**Matazonic Mobile**](https://github.com/RossAMataz/matazonic-mobile) is a separate, full music and audiobook player for Android phones. It plays from your Navidrome and Audiobookshelf servers, downloads for offline listening, shares this app's themes, and can send what's playing to a TV running Matazonic.

[Download Matazonic Mobile](https://github.com/RossAMataz/matazonic-mobile/releases/latest)

## Install

1. Download `Matazonic.apk` from the [latest release](https://github.com/RossAMataz/matazonic/releases/latest). On Fire TV you can use the **Downloader** app with the release link.
2. Allow installs from that app when Android asks.
3. Open Matazonic and enter your Navidrome address, username and password.

Requires Android 7.0 or newer (Fire OS 6+). Updates are offered inside the app (Settings → Updates).

### Check the download

Each release lists the APK's SHA-256 checksum. Every release is signed with the same key; its certificate fingerprint is:

```
SHA-256: 3B:E8:96:89:38:3D:E6:65:70:E8:77:4C:06:87:B1:45:73:0B:54:28:F4:C2:38:F4:A8:6E:7E:C0:86:DB:E8:2A
```

Releases built by GitHub Actions also carry **build provenance**: proof that the APK was built by this repository's workflow from a specific commit. Check it with the [GitHub CLI](https://cli.github.com/): `gh attestation verify Matazonic.apk --repo RossAMataz/matazonic`.

Check the signature yourself with `apksigner verify --print-certs Matazonic.apk` (in the Android SDK's build-tools) and compare the "certificate SHA-256 digest" line. You can also build the APK from this source (below).

## Privacy and permissions

Matazonic has **no analytics, no ads and no third-party services**. It connects to:

- **Your Navidrome server**, to browse and stream your music.
- **api.github.com**, to check this repo for a newer release (and download it if you choose to update).
- **Your Audiobookshelf server**, only if you add one. Matazonic keeps a sign-in token for it, never the password.
- **Your own network**, only for the features you use: finding DLNA speakers, the phone remote page, multi-room, copying your setup to another TV, and "Find Navidrome on my Wi-Fi".

Your server address, username and password are stored only in the app's private storage on the device. Requests to Navidrome use Subsonic token authentication (a salted hash), so the password itself isn't sent with each request. Artist bios and photos come from your Navidrome server (which may fetch them from Last.fm if you've set that up), not from Matazonic.

| Permission | Why |
|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Talk to your Navidrome server |
| `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` | Find DLNA speakers and other Matazonic TVs on your Wi-Fi |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, `WAKE_LOCK` | Keep music playing with the screen off |
| `REQUEST_INSTALL_PACKAGES` | Install updates you choose to download from this repo |
| `SCHEDULE_EXACT_ALARM` | The wake-up alarm (only if you turn it on) |
| `READ_MEDIA_IMAGES` / `READ_EXTERNAL_STORAGE` | Pick your own background picture (asked only when you choose a folder) |
| `WRITE_EPG_DATA` | The Matazonic row on the Google TV / Android TV home screen |

No access to contacts, location, microphone or camera, and no files other than pictures you choose. See [SECURITY.md](SECURITY.md) for details on the local-network features.

## Build it yourself

You need JDK 17+ and the Android SDK (platform 35, build-tools 35.0.0).

```bash
git clone https://github.com/RossAMataz/matazonic.git
cd matazonic
./gradlew assembleDebug        # Windows: gradlew.bat assembleDebug
```

The APK appears in `app/build/outputs/apk/debug/`. A release build needs your own signing key in a `keystore.properties` file (see `app/build.gradle.kts`). Your build will have a different signature from the official releases, so Android will ask you to uninstall one before installing the other.

Run the unit tests with `./gradlew testDebugUnitTest`. Every push and pull request is built and tested automatically by [GitHub Actions](https://github.com/RossAMataz/matazonic/actions).

**Tech**: Kotlin, Jetpack Compose, Media3 / ExoPlayer, OkHttp, Coil.

## Feedback

Found a bug or have an idea? [Open an issue](https://github.com/RossAMataz/matazonic/issues).

## Licence

Matazonic is free software under the [GNU General Public License v3.0](LICENSE). Navidrome is a separate project and isn't affiliated with Matazonic.
