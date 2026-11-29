package com.aihub.app.reminders

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.media.RingtoneManager
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject

object ReminderStore {
    private const val PREFS = "vt_ai_reminders"
    private const val KEY = "items"
    private const val CHANNEL = "vt_ai_alarm_music_silent_v4"
    private const val MUSIC_PREF = "music_uri"
    private const val VOLUME_PREF = "music_volume"

    private fun preferences(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun schedule(context: Context, id: Int, atMillis: Long, message: String) {
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.aihub.app.REMINDER_$id"
            putExtra("id", id)
            putExtra("message", message)
        }
        val pending = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending)
    }

    fun setMusicUri(context: Context, uri: String?) { preferences(context).edit().putString(MUSIC_PREF, uri).apply() }
    fun getMusicUri(context: Context): String? = preferences(context).getString(MUSIC_PREF, null)
    fun setVolume(context: Context, volume: Int) { preferences(context).edit().putInt(VOLUME_PREF, volume.coerceIn(0, 100)).apply() }
    fun getVolume(context: Context): Int = preferences(context).getInt(VOLUME_PREF, 80)

    fun add(context: Context, atMillis: Long, message: String): Int {
        val id = (System.currentTimeMillis() and 0x7fffffff).toInt()
        schedule(context, id, atMillis, message)
        val items = JSONArray(preferences(context).getString(KEY, "[]"))
        items.put(JSONObject().put("id", id).put("at", atMillis).put("message", message))
        preferences(context).edit().putString(KEY, items.toString()).apply()
        return id
    }

    fun getAll(context: Context): JSONArray =
        JSONArray(preferences(context).getString(KEY, "[]"))

    private fun cancelScheduled(context: Context, id: Int) {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            action = "com.aihub.app.REMINDER_$id"
            putExtra("id", id)
        }
        val pending = PendingIntent.getBroadcast(
            context, id, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarm = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarm.cancel(pending)
        pending.cancel()
    }

    fun remove(context: Context, id: Int) {
        cancelScheduled(context, id)
        val old = JSONArray(preferences(context).getString(KEY, "[]"))
        val updated = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            if (item.optInt("id") != id) updated.put(item)
        }
        preferences(context).edit().putString(KEY, updated.toString()).apply()
    }

    fun removeAll(context: Context): Int {
        val old = getAll(context)
        val count = old.length()
        for (i in 0 until old.length()) {
            val item = old.optJSONObject(i) ?: continue
            cancelScheduled(context, item.optInt("id"))
        }
        preferences(context).edit().putString(KEY, "[]").apply()
        return count
    }

    fun restore(context: Context) {
        val items = JSONArray(preferences(context).getString(KEY, "[]"))
        val now = System.currentTimeMillis()
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            val at = item.optLong("at")
            if (at > now) schedule(context, item.optInt("id"), at, item.optString("message"))
            else remove(context, item.optInt("id"))
        }
    }

    fun notify(context: Context, id: Int, message: String) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val alarmChannel = NotificationChannel(
                CHANNEL, "VT AI müzikli alarmlar", NotificationManager.IMPORTANCE_LOW
            )
            // Bildirim kanalı sessiz: alarm sesini yalnızca seçilen müzik servisi çalar.
            alarmChannel.setSound(null, null)
            alarmChannel.enableVibration(false)
            manager.createNotificationChannel(alarmChannel)
        }
        val stopIntent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_STOP
            putExtra("id", id)
        }
        val stopPending = PendingIntent.getBroadcast(
            context, id + 9700, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val snooze5Intent = Intent(context, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE
            putExtra("id", id)
            putExtra("message", message)
            putExtra("minutes", 5)
        }
        val snooze5Pending = PendingIntent.getBroadcast(
            context, id + 9800, snooze5Intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("VT AI hatırlatıyor")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Durdur", stopPending)
            .addAction(android.R.drawable.ic_media_play, "5 dk ertele", snooze5Pending)
            .build()
        manager.notify(id, notification)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_STOP) {
            val id = intent.getIntExtra("id", 0)
            context.stopService(Intent(context, AlarmMusicService::class.java))
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(id)
            manager.cancel(9401)
            return
        }
        if (intent.action == ACTION_SNOOZE) {
            val oldId = intent.getIntExtra("id", 0)
            val message = intent.getStringExtra("message") ?: "Hatırlatma zamanı."
            val minutes = intent.getIntExtra("minutes", 5).coerceIn(1, 60)
            ReminderStore.add(context, System.currentTimeMillis() + minutes * 60_000L, message)
            context.stopService(Intent(context, AlarmMusicService::class.java))
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.cancel(oldId)
            return
        }
        val id = intent.getIntExtra("id", 0)
        val message = intent.getStringExtra("message") ?: "Hatırlatma zamanı."
        ReminderStore.remove(context, id)
        ReminderStore.notify(context, 9401, message)
        // Servis başlamasa bile bildirim görünür. Servis aynı ID ile bu bildirimi günceller.
        val serviceIntent = Intent(context, AlarmMusicService::class.java).apply {
            putExtra("message", message)
            putExtra("music_uri", ReminderStore.getMusicUri(context))
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(serviceIntent)
            else context.startService(serviceIntent)
        } catch (error: Exception) {
            context.getSharedPreferences("vt_ai_reminders", Context.MODE_PRIVATE)
                .edit().putString("last_alarm_start_error", error.javaClass.simpleName + ": " + (error.message ?: "bilinmeyen hata")).apply()
        }
    }
    companion object { const val ACTION_SNOOZE = "com.aihub.app.SNOOZE_REMINDER"; const val ACTION_STOP = "com.aihub.app.STOP_REMINDER" }
}

class ReminderBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) ReminderStore.restore(context)
    }
}
