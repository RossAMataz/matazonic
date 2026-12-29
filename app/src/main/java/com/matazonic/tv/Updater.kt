package com.matazonic.tv

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** The TV app's download in a release. The phone remote and watch apps sit beside it, so it's found by name, whatever the order. */
internal fun tvApk(release: JSONObject): String? {
    val assets = release.optJSONArray("assets") ?: return null
    return (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.optString("name").equals("Matazonic.apk", ignoreCase = true) }
        ?.optString("browser_download_url")?.takeIf { it.isNotBlank() }
}

/** Checks the GitHub releases page for a newer Matazonic and installs it. */
object Updater {
    private const val REPO = "RossAMataz/matazonic"

    data class Release(val version: String, val notes: String, val apkUrl: String)

    var latest by mutableStateOf<Release?>(null)
    var checking by mutableStateOf(false)
    var downloading by mutableStateOf(false)
    var progress by mutableFloatStateOf(0f)
    var message by mutableStateOf<String?>(null)

    val current: String get() = BuildConfig.VERSION_NAME
    val available: Boolean get() = latest?.let { isNewer(it.version, current) } == true

    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().trimStart('v', 'V').split('.', '-').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    suspend fun check(quiet: Boolean = false) {
        if (checking) return
        checking = true
        if (!quiet) message = null
        try {
            val r = withContext(Dispatchers.IO) {
                val req = Request.Builder()
                    .url("https://api.github.com/repos/$REPO/releases/latest")
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "Matazonic")
                    .build()
                Subsonic.http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) throw Exception("GitHub replied ${res.code}")
                    JSONObject(res.body?.string() ?: "{}")
                }
            }
            latest = tvApk(r)?.let { Release(r.optString("tag_name").trimStart('v', 'V'), r.optString("body"), it) }
            if (!quiet) message = if (available) null else "You're up to date"
        } catch (e: Exception) {
            if (!quiet) message = "Couldn't check for updates: ${e.message}"
        } finally {
            checking = false
        }
    }

    suspend fun downloadAndInstall(context: Context) {
        val rel = latest ?: return
        val ctx = context.applicationContext
        // Android needs Matazonic to be allowed to install apps first.
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            message = "Allow Matazonic to install apps on the next screen, then come back and press Install again."
            try {
                context.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: ActivityNotFoundException) {
                message = "Turn on Settings › My Fire TV › Developer options › Install unknown apps › Matazonic, then press Install again."
            }
            return
        }
        downloading = true
        progress = 0f
        message = null
        try {
            val file = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "Matazonic.apk")
                val req = Request.Builder().url(rel.apkUrl).header("User-Agent", "Matazonic").build()
                Subsonic.http.newCall(req).execute().use { res ->
                    if (!res.isSuccessful) throw Exception("Download failed (${res.code})")
                    val body = res.body ?: throw Exception("Empty download")
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        out.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                if (total > 0) progress = done.toFloat() / total
                            }
                        }
                    }
                }
                out
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            message = "Update failed: ${e.message}"
        } finally {
            downloading = false
        }
    }
}
