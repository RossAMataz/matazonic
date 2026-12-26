package com.matazonic.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import org.json.JSONObject
import java.io.IOException

/**
 * Keeps you signed in to Audiobookshelf. Newer servers hand out a pass that lasts an hour and a key to renew it with;
 * this adds the pass to every request (pages, covers and the sound itself) and renews it quietly when it runs out.
 */
object BookAuth : Interceptor {
    private var app: android.content.Context? = null
    fun init(ctx: android.content.Context) { app = ctx.applicationContext }
    /** The profile in use right now, as each has its own audiobook login. */
    private val prefs get() = Prefs(app!!)
    private val server get() = app?.let { prefs.absServer }?.takeIf { it.isNotBlank() }?.let(::normalizeServer)

    /** What a sign-in gave us: the pass, and the key to renew it ("" on older servers, whose pass lasts). Null if neither. */
    fun passes(user: JSONObject): Pair<String, String>? {
        val pass = user.text("accessToken"); val key = user.text("refreshToken")
        if (pass.isNotBlank() && key.isNotBlank()) return pass to key
        return user.text("token").ifBlank { pass }.takeIf { it.isNotBlank() }?.let { it to "" }
    }


    private fun ours(u: HttpUrl): Boolean {
        val b = server?.toHttpUrlOrNull() ?: return false
        return u.scheme == b.scheme && u.host == b.host && u.port == b.port && u.encodedPath.startsWith(b.encodedPath.trimEnd('/') + "/api/")
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        if (!ours(req.url)) return chain.proceed(req)
        fun with(pass: String) = req.newBuilder().header("Authorization", "Bearer $pass").build()
        var pass = prefs.absToken
        if (pass.isBlank()) return chain.proceed(req)
        if (runsOut(pass) < System.currentTimeMillis() + 60_000) pass = renew(pass) ?: pass
        val r = chain.proceed(with(pass))
        if (r.code != 401) return r
        val fresh = renew(pass) ?: return r
        r.close()
        return chain.proceed(with(fresh))
    }

    /** When a pass stops working, in ms. Old-style passes never do. */
    fun runsOut(pass: String): Long = runCatching {
        val body = pass.split('.')[1].decodeBase64()!!.utf8()
        Regex("\"exp\"\\s*:\\s*(\\d+)").find(body)!!.groupValues[1].toLong() * 1000
    }.getOrDefault(Long.MAX_VALUE)

    /** Swaps the renewal key for a new pass. One at a time, so ten covers loading at once don't each do it. */
    @Synchronized
    private fun renew(old: String): String? {
        val now = prefs.absToken
        if (now.isNotBlank() && now != old) return now
        val key = prefs.absRefresh
        // No key means it was signed in by an older version of this app, or by an old server.
        if (key.isBlank()) { signedOut(old); return null }
        val base = server ?: return null
        val req = Request.Builder().url("$base/auth/refresh").header("x-refresh-token", key).post(ByteArray(0).toRequestBody()).build()
        Subsonic.http.newCall(req).execute().use { r ->
            if (r.code == 401 || r.code == 403) { signedOut(old); return null }
            // The server is busy or restarting: that's no reason to sign anyone out.
            if (!r.isSuccessful) throw IOException("Renewing the audiobook sign-in failed (${r.code})")
            val u = runCatching { JSONObject(r.body?.string().orEmpty()).getJSONObject("user") }.getOrNull() ?: throw IOException("Unexpected answer")
            val pass = u.text("accessToken"); if (pass.isBlank()) throw IOException("Unexpected answer")
            prefs.saveBookPass(pass, u.text("refreshToken").ifBlank { key })
            return pass
        }
    }

    /** The server really has ended the sign-in. The username is kept, ready for next time. */
    private fun signedOut(old: String) {
        if (prefs.absToken != old) return
        prefs.saveBookPass("", "")
        MainScope().launch { Abs.version++; PlayerConn.toast = "The audiobook server signed you out. Please sign in again." }
    }

    /** Signing out here also ends it on the server. */
    fun signOut(p: Prefs) {
        val key = p.absRefresh; val base = p.absServer.takeIf { it.isNotBlank() }?.let(::normalizeServer)
        p.saveBookPass("", "")
        if (key.isNotBlank() && base != null) MainScope().launch(Dispatchers.IO) {
            runCatching { Subsonic.http.newCall(Request.Builder().url("$base/logout").header("x-refresh-token", key).post(ByteArray(0).toRequestBody()).build()).execute().close() }
        }
    }

    /** Text from JSON, treating null as empty. */
    fun JSONObject.text(k: String): String = if (isNull(k)) "" else optString(k)
}
