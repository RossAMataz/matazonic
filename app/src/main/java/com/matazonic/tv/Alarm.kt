package com.matazonic.tv

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Calendar

/** Wake-up alarm: opens Matazonic at a set time and fades a playlist in. */
object WakeAlarm {
    private fun sp(ctx: Context) = ctx.applicationContext.getSharedPreferences("matazonic_profiles", Context.MODE_PRIVATE)

    fun on(ctx: Context) = sp(ctx).getBoolean("alarmOn", false)
    fun hour(ctx: Context) = sp(ctx).getInt("alarmHour", 7)
    fun minute(ctx: Context) = sp(ctx).getInt("alarmMinute", 0)
    /** Playlist id, or "favourites" for a shuffle of favourite songs. */
    fun source(ctx: Context) = sp(ctx).getString("alarmSource", "favourites") ?: "favourites"
    fun sourceName(ctx: Context) = sp(ctx).getString("alarmSourceName", "Favourite songs") ?: "Favourite songs"

    fun save(ctx: Context, on: Boolean, hour: Int, minute: Int, source: String, sourceName: String) {
        sp(ctx).edit().putBoolean("alarmOn", on).putInt("alarmHour", hour).putInt("alarmMinute", minute)
            .putString("alarmSource", source).putString("alarmSourceName", sourceName).apply()
        schedule(ctx)
    }

    /** Set when Matazonic was opened by the alarm; the app then starts the music. */
    var ringing by mutableStateOf(false)

    private fun intent(ctx: Context) = PendingIntent.getActivity(
        ctx, 4242,
        Intent(ctx, MainActivity::class.java).putExtra("wake", true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun nextTime(ctx: Context): Long {
        val c = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour(ctx)); set(Calendar.MINUTE, minute(ctx)); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        if (c.timeInMillis <= System.currentTimeMillis() + 5_000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = intent(ctx)
        am.cancel(pi)
        if (!on(ctx)) return
        val at = nextTime(ctx)
        runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAlarmClock(AlarmManager.AlarmClockInfo(at, pi), pi)
        }
    }

    /** Loads the alarm's music and plays it, fading in over a minute. */
    suspend fun ring(ctx: Context, api: Subsonic): Boolean {
        ringing = false
        val src = source(ctx)
        val songs = runCatching {
            if (src == "favourites") api.starredSongs().shuffled().ifEmpty { api.randomSongs(60, null) }
            else api.playlist(src).second
        }.getOrDefault(emptyList())
        schedule(ctx) // tomorrow
        if (songs.isEmpty()) { PlayerConn.toast = "Wake-up alarm: couldn't load ${sourceName(ctx)}"; return false }
        PlayerConn.fadeInUntil = System.currentTimeMillis() + 60_000L
        PlayerConn.play(api, songs)
        PlayerConn.toast = "Good morning! Playing ${sourceName(ctx)}"
        return true
    }
}
