package com.vetamedia.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.media.session.MediaButtonReceiver
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat

class MediaNotificationService : Service() {
    private var session: MediaSessionCompat? = null
    private var isPlaying = true

    override fun onCreate() {
        super.onCreate()
        createChannel()
        session = MediaSessionCompat(this, "VETAMediaSession").apply {
            setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = sendCommand(COMMAND_PLAY_PAUSE)
                override fun onPause() = sendCommand(COMMAND_PLAY_PAUSE)
                override fun onSkipToPrevious() = sendCommand(COMMAND_PREVIOUS)
                override fun onSkipToNext() = sendCommand(COMMAND_NEXT)
                override fun onStop() = stopFromNotification()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                isPlaying = true
                startForeground(NOTIFICATION_ID, buildNotification())
                updateSessionState()
            }
            ACTION_UPDATE -> {
                isPlaying = intent.getBooleanExtra(EXTRA_PLAYING, isPlaying)
                if (Build.VERSION.SDK_INT >= 24) {
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
                } else {
                    startForeground(NOTIFICATION_ID, buildNotification())
                }
                updateSessionState()
            }
            ACTION_PREVIOUS -> sendCommand(COMMAND_PREVIOUS)
            ACTION_PLAY_PAUSE -> sendCommand(COMMAND_PLAY_PAUSE)
            ACTION_NEXT -> sendCommand(COMMAND_NEXT)
            ACTION_STOP -> stopFromNotification()
            ACTION_DISMISS -> dismiss()
        }
        return START_NOT_STICKY
    }

    private fun updateSessionState() {
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_STOP
        session?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(if (isPlaying) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED, 0L, 1f)
                .build()
        )
    }

    private fun buildNotification(): Notification {
        val previous = actionPendingIntent(ACTION_PREVIOUS, 1)
        val playPause = actionPendingIntent(ACTION_PLAY_PAUSE, 2)
        val next = actionPendingIntent(ACTION_NEXT, 3)
        val close = actionPendingIntent(ACTION_STOP, 4)
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("VE-TA MEDIA")
            .setContentText("Medya oynatımı")
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(isPlaying)
            .addAction(android.R.drawable.ic_media_previous, "Önceki", previous)
            .addAction(if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) "Duraklat" else "Oynat", playPause)
            .addAction(android.R.drawable.ic_media_next, "Sonraki", next)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Kapat", close)
            .setStyle(androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session?.sessionToken)
                .setShowActionsInCompactView(0, 1, 2)
                .setShowCancelButton(true)
                .setCancelButtonIntent(close))
            .build()
    }

    private fun actionPendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MediaNotificationService::class.java).setAction(action)
        return PendingIntent.getService(this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    private fun sendCommand(action: String) {
        sendBroadcast(Intent(action).setPackage(packageName))
    }

    private fun stopFromNotification() {
        sendCommand(COMMAND_STOP)
        dismiss()
    }

    private fun dismiss() {
        session?.isActive = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Medya oynatımı", NotificationManager.IMPORTANCE_LOW)
            channel.description = "Müzik oynatım kontrolleri"
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.vetamedia.app.media.START"
        const val ACTION_UPDATE = "com.vetamedia.app.media.UPDATE"
        const val ACTION_DISMISS = "com.vetamedia.app.media.DISMISS"
        const val ACTION_PREVIOUS = "com.vetamedia.app.media.PREVIOUS"
        const val ACTION_PLAY_PAUSE = "com.vetamedia.app.media.PLAY_PAUSE"
        const val ACTION_NEXT = "com.vetamedia.app.media.NEXT"
        const val ACTION_STOP = "com.vetamedia.app.media.STOP"
        const val EXTRA_PLAYING = "playing"
        const val COMMAND_PREVIOUS = "com.vetamedia.app.media.COMMAND_PREVIOUS"
        const val COMMAND_PLAY_PAUSE = "com.vetamedia.app.media.COMMAND_PLAY_PAUSE"
        const val COMMAND_NEXT = "com.vetamedia.app.media.COMMAND_NEXT"
        const val COMMAND_STOP = "com.vetamedia.app.media.COMMAND_STOP"
        private const val CHANNEL_ID = "veta_media_playback"
        private const val NOTIFICATION_ID = 4107
    }
}
