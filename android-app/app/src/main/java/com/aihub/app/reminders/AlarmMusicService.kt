package com.aihub.app.reminders

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class AlarmMusicService : Service() {
    private var player: MediaPlayer? = null
    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null
    private var usingFallback = false
    private val channelId = "vt_ai_alarm_music_silent_v2"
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
        usingFallback = uriText.isNullOrBlank()
        startPlayback(uriText?.takeIf { it.isNotBlank() }?.let(Uri::parse))
        return START_NOT_STICKY
    }

    private fun startPlayback(selectedUri: Uri?) {
        releasePlayer()
        try {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            requestAlarmAudioFocus(attrs)
            player = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setWakeMode(this@AlarmMusicService, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                isLooping = true
                val volume = ReminderStore.getVolume(this@AlarmMusicService).coerceIn(1, 100) / 100f
                setVolume(volume, volume)
                if (selectedUri != null) {
                    if (selectedUri.scheme == "file" && !selectedUri.path.isNullOrBlank()) {
                        setDataSource(selectedUri.path!!)
                    } else {
                        setDataSource(this@AlarmMusicService, selectedUri)
                    }
                } else {
                    val defaultAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                        ?: throw IllegalStateException("Cihazda varsayılan alarm sesi bulunamadı.")
                    setDataSource(this@AlarmMusicService, defaultAlarm)
                }
                setOnPreparedListener { mediaPlayer ->
                    try {
                        mediaPlayer.start()
                    } catch (error: Exception) {
                        showPlaybackError(error)
                        stopMusic()
                        stopSelf()
                    }
                }
                setOnErrorListener { _, what, extra ->
                    showPlaybackError(IllegalStateException("MediaPlayer hata kodu: $what/$extra"))
                    stopMusic()
                    stopSelf()
                    true
                }
                prepareAsync()
            }
        } catch (error: Exception) {
            if (selectedUri != null) showPlaybackError(error)
            stopMusic()
            stopSelf()
        }
    }

    private fun showPlaybackError(error: Exception) {
        getSharedPreferences("vt_ai_reminders", MODE_PRIVATE).edit()
            .putString("last_music_error", error.javaClass.simpleName + ": " + (error.message ?: "bilinmeyen hata"))
            .apply()
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        manager.notify(notificationId, NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("VT AI: Alarm müziği çalınamadı")
            .setContentText(error.localizedMessage ?: "Seçilen müzik dosyası açılamadı.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build())
    }

    private fun requestAlarmAudioFocus(attrs: AudioAttributes) {
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attrs)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            audioManager?.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            audioManager?.requestAudioFocus(null, AudioManager.STREAM_ALARM, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(channelId, "VT AI müzikli alarmlar", NotificationManager.IMPORTANCE_LOW)
            channel.setSound(null, null)
            channel.enableVibration(false)
            manager.createNotificationChannel(channel)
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

    private fun releasePlayer() {
        try { player?.stop() } catch (_: Exception) { }
        try { player?.release() } catch (_: Exception) { }
        player = null
    }

    private fun stopMusic() {
        releasePlayer()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager?.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager?.abandonAudioFocus(null)
        }
        focusRequest = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopMusic()
        super.onDestroy()
    }

    companion object { const val ACTION_STOP = "com.aihub.app.STOP_ALARM_MUSIC" }
}
