# Security

## Reporting a problem

Please open an [issue](https://github.com/RossAMataz/matazonic/issues), or for anything sensitive, contact the maintainer through GitHub before posting details publicly.

## How Matazonic handles your data

- **Login details** (server address, username, password) are kept in the app's private storage on the device. Other apps can't read them, but anyone with root or ADB access to the device could.
- **Navidrome requests** use Subsonic token authentication: a random salt plus an MD5 hash of your password and that salt. The password itself isn't sent with each request. Use an `https://` server address when connecting over the internet; plain `http://` is allowed so local addresses like `http://192.168.1.20:4533` work.
- **Updates** come only from this repository's GitHub releases, and Android only installs an update signed with the same key as the installed app.

## Local-network features

These listen on or search your local network. None of them are reachable from the internet unless you forward ports to the TV yourself (don't).

| Feature | What it does | Who can use it |
|---|---|---|
| **Phone remote** (Settings → Phone remote, on by default; port 8484) | The web remote and the Matazonic Remote app | Anyone on the Wi-Fi can see what's playing. Control (D-pad, volume, library, play) needs a phone paired with a 4-digit code shown on the TV; 5 wrong codes cancel pairing. Settings → Phone remote → Forget paired phones removes them all. |
| **Party mode** (off by default) | Lets the phone remote page search your library and add songs to the queue | Anyone on the same Wi-Fi, while it's on |
| **Copy to another TV** (off until you press Share) | Sends your profiles, including logins, to another Matazonic TV | Only someone who types the 6-digit code shown on your TV. Sharing stops after one copy, 10 minutes, or 5 wrong codes. |
| **DLNA casting** | Searches for speakers (SSDP) and sends the chosen speaker a stream link | Your chosen speaker. The link includes a Navidrome login token, as every Subsonic stream link does, so only cast to devices you trust. |
| **Find Navidrome on my Wi-Fi** | Checks addresses on your Wi-Fi for a Navidrome server | Runs only when you press the button |
| **Multi-room** (Settings › Connections) | Sends the queue to another Matazonic TV and keeps the two in step | Only TVs you linked by typing a code shown on the other TV. A linked TV is paired just like a phone and can be removed with Forget paired phones. |
| **Background from your phone** | A paired phone sends a picture (up to 20 MB) to use as the TV's background | Paired phones only |

The Matazonic row on the Google TV / Android TV home screen stores album titles and cover links in the TV's own channel database; the cover links include a Navidrome login token, as all Subsonic cover links do. Other apps can't read Matazonic's channel rows.

For Audiobookshelf, Matazonic stores only the sign-in token the server gives it, never your Audiobookshelf password. Sign out in Settings › Profiles & servers to remove it.

The watch app talks to the TV directly over the watch's Wi-Fi, using its own pairing like a phone.

The phone remote page never receives your Navidrome login details: cover art is fetched by the TV and passed on. The phone remote and setup sharing use plain HTTP on your home network.
