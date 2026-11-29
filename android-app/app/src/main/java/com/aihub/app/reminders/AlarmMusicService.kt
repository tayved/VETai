package com.aihub.app.reminders

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.MediaPlayer
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class AlarmMusicService : Service() {
    private var player: MediaPlayer? = null
    private val channelId = "vt_ai_alarm_music"
    private val notificationId = 9401

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMusic()
            stopSelf()
            return START_NOT_STICKY
        }
        val message = intent?.getStringExtra("message") ?: "Hatırlatma zamanı."
        val uriText = intent?.getStringExtra("music_uri")
        createChannel()
        startForeground(notificationId, buildNotification(message))
        try {
            player?.release()
            player = MediaPlayer().apply {
                isLooping = true
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                val volume = ReminderStore.getVolume(this@AlarmMusicService) / 100f
                setVolume(volume, volume)
                if (!uriText.isNullOrBlank()) setDataSource(this@AlarmMusicService, Uri.parse(uriText))
                else {
                    val defaultAlarm = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                    setDataSource(this@AlarmMusicService, defaultAlarm)
                }
                setOnPreparedListener { it.start() }
                setOnErrorListener { _, _, _ -> stopMusic(); stopSelf(); true }
                prepareAsync()
            }
        } catch (_: Exception) {
            stopMusic()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(channelId, "VT AI müzikli alarmlar", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun buildNotification(message: String): Notification {
        val stopIntent = Intent(this, AlarmMusicService::class.java).setAction(ACTION_STOP)
        val snooze5 = snoozePendingIntent(message, 5)
        val snooze10 = snoozePendingIntent(message, 10)
        val stopPending = PendingIntent.getService(
            this, 9402, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("VT AI alarmı çalıyor")
            .setContentText(message)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .addAction(android.R.drawable.ic_media_rew, "5 dk ertele", snooze5)
            .addAction(android.R.drawable.ic_media_rew, "10 dk ertele", snooze10)
            .addAction(android.R.drawable.ic_media_pause, "Alarmı durdur", stopPending)
            .build()
    }

    private fun snoozePendingIntent(message: String, minutes: Int): PendingIntent {
        val intent = Intent(this, ReminderReceiver::class.java).apply {
            action = ReminderReceiver.ACTION_SNOOZE
            putExtra("id", notificationId)
            putExtra("message", message)
            putExtra("minutes", minutes)
        }
        return PendingIntent.getBroadcast(this, 9500 + minutes, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun stopMusic() {
        try { player?.stop() } catch (_: Exception) { }
        player?.release()
        player = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopMusic()
        super.onDestroy()
    }

    companion object { const val ACTION_STOP = "com.aihub.app.STOP_ALARM_MUSIC" }
}
