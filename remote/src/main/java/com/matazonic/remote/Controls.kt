package com.matazonic.remote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject

/** What's playing on the TV in use, as the widget and notification show it. */
data class Glance(val tv: String, val title: String, val artist: String, val playing: Boolean, val art: Bitmap?)

/** Remote control from outside the app: home-screen widget buttons and notification buttons. */
object Quick {
    const val ACTION = "com.matazonic.remote.CONTROL"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun current(ctx: Context): TvDevice? {
        val s = Store(ctx)
        return s.tvs().firstOrNull { it.key == s.current } ?: s.tvs().firstOrNull()
    }

    fun intent(ctx: Context, cmd: String): PendingIntent = PendingIntent.getBroadcast(
        ctx, cmd.hashCode(), Intent(ctx, ControlReceiver::class.java).setAction(ACTION).putExtra("c", cmd),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Sends one button press to the TV, then refreshes the widget and notification. */
    fun send(ctx: Context, cmd: String) {
        val app = ctx.applicationContext
        scope.launch {
            val tv = current(app) ?: return@launch
            runCatching { TvClient(tv).get("cmd", mapOf("c" to cmd)) }
            delay(600)
            refresh(app)
        }
    }

    suspend fun glance(ctx: Context): Glance? = withContext(Dispatchers.IO) {
        val tv = current(ctx) ?: return@withContext null
        val j = runCatching { TvClient(tv).get("state") }.getOrNull() ?: return@withContext null
        val art = j.optString("art").takeIf { it.isNotBlank() }?.let { path ->
            runCatching {
                TvClient.http.newCall(Request.Builder().url(tv.base + path).build()).execute().use { r ->
                    r.body?.byteStream()?.let { BitmapFactory.decodeStream(it) }
                }
            }.getOrNull()
        }
        Glance(j.optString("tv", tv.name), j.optString("title"), j.optString("artist"), j.optBoolean("playing"), art)
    }

    suspend fun refresh(ctx: Context) {
        val g = glance(ctx)
        RemoteWidget.draw(ctx, g)
        if (NowService.running) NowService.post(ctx, g)
    }
}

class ControlReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = intent.getStringExtra("c") ?: return
        if (c == "stop") { context.stopService(Intent(context, NowService::class.java)); return }
        Quick.send(context, c)
    }
}

/** Home-screen widget: what's playing on the TV, with previous, play/pause, next and volume buttons. */
class RemoteWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { draw(context, Quick.glance(context)) } finally { pending.finish() }
        }
    }

    companion object {
        fun draw(ctx: Context, g: Glance?) {
            val m = AppWidgetManager.getInstance(ctx)
            val ids = m.getAppWidgetIds(ComponentName(ctx, RemoteWidget::class.java))
            if (ids.isEmpty()) return
            val v = RemoteViews(ctx.packageName, R.layout.widget_remote)
            v.setTextViewText(R.id.w_title, g?.title?.ifBlank { null } ?: if (g == null) "Can't reach the TV" else "Nothing playing")
            v.setTextViewText(R.id.w_artist, g?.let { listOf(it.artist, it.tv).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: "Open Matazonic Remote to pick a TV")
            if (g?.art != null) v.setImageViewBitmap(R.id.w_art, g.art) else v.setImageViewResource(R.id.w_art, R.mipmap.ic_launcher)
            v.setImageViewResource(R.id.w_play, if (g?.playing == true) R.drawable.ic_w_pause else R.drawable.ic_w_play)
            v.setOnClickPendingIntent(R.id.w_prev, Quick.intent(ctx, "prev"))
            v.setOnClickPendingIntent(R.id.w_play, Quick.intent(ctx, "toggle"))
            v.setOnClickPendingIntent(R.id.w_next, Quick.intent(ctx, "next"))
            v.setOnClickPendingIntent(R.id.w_voldown, Quick.intent(ctx, "voldown"))
            v.setOnClickPendingIntent(R.id.w_volup, Quick.intent(ctx, "volup"))
            v.setOnClickPendingIntent(R.id.w_art, Quick.openApp(ctx))
            v.setOnClickPendingIntent(R.id.w_text, Quick.openApp(ctx))
            m.updateAppWidget(ids, v)
        }
    }
}

/**
 * Keeps TV controls in the notification shade (and on the lock screen) while the app is in the background,
 * refreshing every few seconds. Stops by itself when the TV has been paused or unreachable for 10 minutes.
 */
class NowService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loop: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        val first = build(this, null)
        if (Build.VERSION.SDK_INT >= 34) startForeground(ID, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(ID, first)
        if (loop?.isActive != true) loop = scope.launch {
            var idleSince = System.currentTimeMillis()
            while (isActive) {
                val g = Quick.glance(this@NowService)
                post(this@NowService, g)
                RemoteWidget.draw(this@NowService, g)
                if (g?.playing == true) idleSince = System.currentTimeMillis()
                else if (System.currentTimeMillis() - idleSince > 10 * 60_000) { stopSelf(); break }
                delay(4000)
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() { running = false; loop?.cancel(); super.onDestroy() }

    companion object {
        const val ID = 42
        private const val CHANNEL = "tv_controls"
        @Volatile var running = false

        fun start(ctx: Context) {
            if (!Store(ctx).notifyControls) return
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, NowService::class.java)) }
        }

        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, NowService::class.java)) }

        fun post(ctx: Context, g: Glance?) {
            ctx.getSystemService(NotificationManager::class.java).notify(ID, build(ctx, g))
        }

        fun build(ctx: Context, g: Glance?): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
                nm.createNotificationChannel(NotificationChannel(CHANNEL, "TV controls", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Play, pause and skip on your TV from the notification shade"
                    setShowBadge(false)
                })
            }
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_w_play)
                .setContentTitle(g?.title?.ifBlank { null } ?: if (g == null) "Connecting to your TV…" else "Nothing playing")
                .setContentText(g?.let { listOf(it.artist, it.tv).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: "")
                .setLargeIcon(g?.art)
                .setContentIntent(Quick.openApp(ctx))
                .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .addAction(R.drawable.ic_w_prev, "Previous", Quick.intent(ctx, "prev"))
                .addAction(if (g?.playing == true) R.drawable.ic_w_pause else R.drawable.ic_w_play, if (g?.playing == true) "Pause" else "Play", Quick.intent(ctx, "toggle"))
                .addAction(R.drawable.ic_w_next, "Next", Quick.intent(ctx, "next"))
                .addAction(R.drawable.ic_w_close, "Hide", Quick.intent(ctx, "stop"))
                .setStyle(androidx.media.app.NotificationCompat.MediaStyle().setShowActionsInCompactView(0, 1, 2))
                .build()
        }
    }
}
