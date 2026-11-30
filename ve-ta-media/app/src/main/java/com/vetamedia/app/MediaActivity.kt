package com.vetamedia.app

import android.Manifest
import android.app.AlertDialog
import android.animation.ValueAnimator
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContentValues
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.graphics.BitmapFactory
import android.media.audiofx.Equalizer
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.text.Editable
import android.text.TextWatcher
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.*
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.io.RandomAccessFile
import android.graphics.Matrix
import android.provider.OpenableColumns
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

class MediaActivity : AppCompatActivity() {
    private data class MediaFile(val uri: Uri, val name: String, val duration: Long = 0L, val folderPath: String = "")
    private val images = mutableListOf<MediaFile>()
    private val audios = mutableListOf<MediaFile>()
    private val videos = mutableListOf<MediaFile>()
    private var player: ExoPlayer? = null
    private var fallbackPlayer: MediaPlayer? = null
    private var fallbackActive = false
    private var currentAudio = -1
    private var currentImage = -1
    private var pendingMediaEdit: Pair<Uri, ContentValues>? = null
    private var currentVideo = -1
    private var currentAudioUri: Uri? = null
    private var selectedAudioDurationMs = 0L
    private var currentTab = TAB_IMAGES
    private var muted = false
    private var lastVolume = 1f
    private var zoom = 1f
    private var imageRotation = 0f
    private var equalizer: Equalizer? = null
    private var equalizerSessionId: Int = 0
    private val equalizerLevels = IntArray(10)
    private val equalizerFrequencies = intArrayOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    private var videoFullscreen = false
    private lateinit var videoPosition: SeekBar
    private lateinit var videoCurrentTime: TextView
    private lateinit var videoDurationText: TextView
    private lateinit var artistArtwork: ImageView
    private lateinit var fullscreenOverlay: LinearLayout
    private lateinit var fullscreenSeek: SeekBar
    private lateinit var fullscreenCurrent: TextView
    private lateinit var fullscreenDuration: TextView
    private lateinit var fullscreenPlay: Button
    private lateinit var list: LinearLayout
    private lateinit var imageSearch: EditText
    private lateinit var audioSearch: EditText
    private lateinit var videoSearch: EditText
    private lateinit var imagePanel: View
    private lateinit var audioPanel: View
    private lateinit var videoView: PlayerView
    private lateinit var imagePreview: ImageView
    private lateinit var playButton: Button
    private lateinit var titleView: TextView
    private lateinit var position: SeekBar
    private lateinit var volume: SeekBar
    private lateinit var videoVolume: SeekBar
    private lateinit var currentTime: TextView
    private lateinit var durationText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val mediaExecutor = Executors.newSingleThreadExecutor()
    private val mediaLoadVersion = AtomicLong(0L)
    private var displayedItemsLimit = 120
    private var pendingAudioIndex: Int? = null
    private var pendingVideoIndex: Int? = null
    // Invalidates delayed fallback preparations whenever playback changes.
    private var playbackGeneration: Long = 0L
    private val audioNavigationTask = Runnable {
        val target = pendingAudioIndex
        pendingAudioIndex = null
        if (target != null && target in audios.indices) playAudio(target)
    }
    private val videoNavigationTask = Runnable {
        val target = pendingVideoIndex
        pendingVideoIndex = null
        if (target != null && target in videos.indices) playVideo(target)
    }
    private val bars by lazy { (1..10).map { findViewById<View>(resources.getIdentifier("bar$it", "id", packageName)) } }
    private val animators = mutableListOf<ValueAnimator>()
    private lateinit var fullscreenBackCallback: OnBackPressedCallback
    private var normalRootPadding = 0
    private val mediaCommandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                MediaNotificationService.COMMAND_PREVIOUS -> queueAudioNavigation(-1)
                MediaNotificationService.COMMAND_PLAY_PAUSE -> togglePlayback()
                MediaNotificationService.COMMAND_NEXT -> queueAudioNavigation(1)
                MediaNotificationService.COMMAND_STOP -> {
                    stopAllPlayback(clearMedia = false)
                    position.progress = 0
                    currentTime.text = "0:00"
                    updatePlaybackButtons()
                }
            }
        }
    }

    private val progressTask = object : Runnable {
        override fun run() {
            if (currentTab == TAB_VIDEO) {
                val d = player?.duration ?: 0L
                val c = player?.currentPosition ?: 0L
                if (d > 0L && d < Long.MAX_VALUE / 2) {
                    if (!videoPosition.isPressed) videoPosition.progress = ((c.coerceAtLeast(0L).coerceAtMost(d) * 1000L) / d).toInt().coerceIn(0, 1000)
                    videoCurrentTime.text = formatTime(c)
                    videoDurationText.text = formatTime(d)
                    if (::fullscreenSeek.isInitialized) { fullscreenSeek.progress = videoPosition.progress; fullscreenCurrent.text = formatTime(c); fullscreenDuration.text = formatTime(d) }
                }
            }
            if (currentTab == TAB_AUDIO) {
                val liveDuration = if (fallbackActive) fallbackPlayer?.duration?.toLong() ?: 0L else player?.duration ?: 0L
                val duration = if (liveDuration > 0L && liveDuration < Long.MAX_VALUE / 2) liveDuration else selectedAudioDurationMs
                val current = if (fallbackActive) fallbackPlayer?.currentPosition?.toLong() ?: 0L else player?.currentPosition ?: 0L
                if (duration > 0L) {
                    if (!position.isPressed) {
                        position.max = 1000
                        position.progress = ((current.coerceAtLeast(0L).coerceAtMost(duration) * 1000L) / duration).toInt().coerceIn(0, 1000)
                    }
                    currentTime.text = formatTime(current)
                    durationText.text = formatTime(duration)
                }
            }
            handler.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media)
        ContextCompat.registerReceiver(this, mediaCommandReceiver,
            IntentFilter().apply {
                addAction(MediaNotificationService.COMMAND_PREVIOUS)
                addAction(MediaNotificationService.COMMAND_PLAY_PAUSE)
                addAction(MediaNotificationService.COMMAND_NEXT)
                addAction(MediaNotificationService.COMMAND_STOP)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() { toggleVideoFullscreen() }
        }.also { fullscreenBackCallback = it })
        list = findViewById(R.id.mediaList)
        imageSearch = findViewById(R.id.imageSearch)
        audioSearch = findViewById(R.id.audioSearch)
        videoSearch = findViewById(R.id.videoSearch)
        fun bindSearch(field: EditText) {
            field.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { showItems() }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        bindSearch(imageSearch); bindSearch(audioSearch); bindSearch(videoSearch)
        normalRootPadding = (12 * resources.displayMetrics.density).toInt()
        imagePanel = findViewById(R.id.imagePanel)
        audioPanel = findViewById(R.id.audioPanel)
        videoView = findViewById(R.id.videoPlayerView)
        imagePreview = findViewById(R.id.imagePreview)
        playButton = findViewById(R.id.btnPlayPause)
        titleView = findViewById(R.id.tvTrackInfo)
        artistArtwork = findViewById(R.id.artistArtwork)
        position = findViewById(R.id.seekPosition)
        volume = findViewById(R.id.seekVolume)
        videoVolume = findViewById(R.id.seekVideoVolume)
        currentTime = findViewById(R.id.tvCurrentTime)
        durationText = findViewById(R.id.tvDuration)
        videoPosition = findViewById(R.id.seekVideoPosition)
        videoCurrentTime = findViewById(R.id.tvVideoCurrentTime)
        videoDurationText = findViewById(R.id.tvVideoDuration)
        position.max = 1000
        videoView.useController = false
        videoView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        buildFullscreenOverlay()

        // Apply one raised, non-orange style to every audio/video playback control.
        val playbackControlIds = intArrayOf(
            R.id.btnPlayPause, R.id.btnPrevious, R.id.btnStop, R.id.btnNext, R.id.btnMute, R.id.btnImagePrevious, R.id.btnImageNext,
            R.id.btnVideoPrevious, R.id.btnVideoPlayPause, R.id.btnVideoStop, R.id.btnVideoNext,
            R.id.btnVideoMute, R.id.btnVideoFullscreen,
            R.id.btnRotateLeft, R.id.btnRotateRight, R.id.btnZoomIn, R.id.btnZoomOut, R.id.btnZoomReset
        )
        playbackControlIds.forEach { id ->
            findViewById<Button>(id).apply {
                // Override the Material/AppCompat theme tint explicitly. A null tint
                // can fall back to the theme's orange pressed-state color on some devices.
                background = resources.getDrawable(R.drawable.play_button_background, theme)
                // Explicitly pin the pressed/selected tint to teal; null lets some
                // Android themes re-apply their orange accent when pressed.
                backgroundTintList = ColorStateList.valueOf(0xFF087F9D.toInt())
                // Remove the framework's default orange ripple/foreground entirely.
                foreground = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
                isPressed = false
                stateListAnimator = null
                elevation = 6f * resources.displayMetrics.density
                translationZ = 2f * resources.displayMetrics.density
                minHeight = (54 * resources.displayMetrics.density).toInt()
                textSize = if (id == R.id.btnPlayPause || id == R.id.btnVideoPlayPause) 30f else 27f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                minWidth = 0
                setPadding(0, 0, 0, 0)
                setTextColor(android.graphics.Color.WHITE)
                isAllCaps = false
                gravity = android.view.Gravity.CENTER
                includeFontPadding = false
                textAlignment = View.TEXT_ALIGNMENT_CENTER
            }
        }

        findViewById<Button>(R.id.tabImages).setOnClickListener { selectTab(TAB_IMAGES) }
        findViewById<Button>(R.id.tabAudio).setOnClickListener { selectTab(TAB_AUDIO) }
        findViewById<Button>(R.id.tabVideo).setOnClickListener { selectTab(TAB_VIDEO) }
        playButton.setOnClickListener { togglePlayback() }
        findViewById<Button>(R.id.btnStop).setOnClickListener {
            // Stop every possible audio engine, not just whichever one the UI
            // currently believes is active.
            stopAllPlayback(clearMedia = false)
            position.progress = 0
            currentTime.text = "0:00"
            playButton.text = "▶"
        }
        findViewById<Button>(R.id.btnPrevious).setOnClickListener { queueAudioNavigation(-1) }
        findViewById<Button>(R.id.btnNext).setOnClickListener { queueAudioNavigation(1) }
        findViewById<Button>(R.id.btnMute).setOnClickListener { toggleMute() }
        findViewById<Button>(R.id.btnVideoPlayPause).setOnClickListener { togglePlayback() }
        findViewById<Button>(R.id.btnVideoPrevious).setOnClickListener { queueVideoNavigation(-1) }
        findViewById<Button>(R.id.btnVideoNext).setOnClickListener { queueVideoNavigation(1) }
        findViewById<Button>(R.id.btnVideoMute).setOnClickListener { toggleVideoMute() }
        updateVideoMuteIcon(false)
        updateAudioMuteIcon(false)
        findViewById<Button>(R.id.btnVideoStop).setOnClickListener {
            stopAllPlayback(clearMedia = false)
            findViewById<Button>(R.id.btnVideoPlayPause).text = "▶"
            videoPosition.progress = 0
            videoCurrentTime.text = "0:00"
        }

        volume.progress = 100
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {
                if (!muted) setPlaybackVolume(value.coerceIn(0, 100) / 100f)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        videoVolume.progress = 100
        videoVolume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {
                player?.volume = value.coerceIn(0, 100) / 100f
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        position.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                val duration = if (fallbackActive) fallbackPlayer?.duration?.toLong() ?: 0L else player?.duration ?: 0L
                if (duration > 0L) {
                    val target = duration * position.progress / 1000L
                    if (fallbackActive) fallbackPlayer?.seekTo(target.toInt()) else player?.seekTo(target)
                    currentTime.text = formatTime(target)
                }
            }
        })
        findViewById<Button>(R.id.btnImagePrevious).setOnClickListener { navigateImage(-1) }
        findViewById<Button>(R.id.btnImageNext).setOnClickListener { navigateImage(1) }
        findViewById<Button>(R.id.btnRotateLeft).setOnClickListener { rotateImage(-90f) }
        findViewById<Button>(R.id.btnRotateRight).setOnClickListener { rotateImage(90f) }
        for (band in 0 until 10) {
            val upId = resources.getIdentifier("eqUp${band + 1}", "id", packageName)
            val downId = resources.getIdentifier("eqDown${band + 1}", "id", packageName)
            findViewById<Button>(upId).setOnClickListener { changeEqualizerBand(band, 1) }
            findViewById<Button>(downId).setOnClickListener { changeEqualizerBand(band, -1) }
        }
        videoPosition.max = 1000
        videoPosition.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                val d = player?.duration ?: 0L
                if (d > 0L) player?.seekTo(d * videoPosition.progress / 1000L)
            }
        })
        findViewById<Button>(R.id.btnVideoFullscreen).setOnClickListener { toggleVideoFullscreen() }
        findViewById<Button>(R.id.btnZoomIn).setOnClickListener { changeZoom(1.25f) }
        findViewById<Button>(R.id.btnZoomOut).setOnClickListener { changeZoom(0.8f) }
        findViewById<Button>(R.id.btnZoomReset).setOnClickListener { resetZoom() }
        handler.post(progressTask)
        if (hasMediaPermission()) loadMedia() else requestMediaPermission()
        selectTab(TAB_IMAGES)
        applyOrientationLayout(resources.configuration.orientation)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        if (incoming?.action != Intent.ACTION_VIEW) return
        val uri = incoming.data ?: return
        val mime = incoming.type ?: contentResolver.getType(uri).orEmpty()
        val name = queryDisplayName(uri)
        val lower = name.lowercase()
        when {
            mime.startsWith("image/") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
                lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif") ||
                lower.endsWith(".bmp") || lower.endsWith(".heic") -> {
                selectTab(TAB_IMAGES)
                showImage(MediaFile(uri, name))
            }
            mime.startsWith("audio/") || lower.endsWith(".mp3") || lower.endsWith(".m4a") ||
                lower.endsWith(".aac") || lower.endsWith(".wav") || lower.endsWith(".ogg") ||
                lower.endsWith(".flac") || lower.endsWith(".opus") || lower.endsWith(".wma") -> {
                selectTab(TAB_AUDIO)
                val found = audios.indexOfFirst { it.uri == uri }
                if (found >= 0) playAudio(found) else {
                    audios.add(0, MediaFile(uri, name))
                    currentAudio = 0
                    startMedia(audios[0], true)
                    showItems()
                }
            }
            mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".mkv") ||
                lower.endsWith(".webm") || lower.endsWith(".3gp") || lower.endsWith(".mov") ||
                lower.endsWith(".avi") -> {
                selectTab(TAB_VIDEO)
                startMedia(MediaFile(uri, name), false)
            }
            else -> Toast.makeText(this, "Bu dosya türü desteklenmiyor.", Toast.LENGTH_LONG).show()
        }
    }

    private fun queryDisplayName(uri: Uri): String {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "Medya dosyası"
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) name = c.getString(0) ?: name
            }
        } catch (_: Exception) {}
        return name
    }

    private fun setPlaybackVolume(value: Float) {
        if (fallbackActive) fallbackPlayer?.setVolume(value, value) else player?.volume = value
    }

    private fun toggleMute() {
        if (!muted) {
            lastVolume = (volume.progress / 100f).coerceAtLeast(0.05f)
            setPlaybackVolume(0f)
            muted = true
            updateAudioMuteIcon(true)
        } else {
            val restored = if (volume.progress == 0) lastVolume else volume.progress / 100f
            setPlaybackVolume(restored)
            if (volume.progress == 0) volume.progress = (restored * 100).toInt()
            muted = false
            updateAudioMuteIcon(false)
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(
            Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING or Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING
        )
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .build().also { exo ->
                exo.volume = volume.progress / 100f
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        updatePlaybackButtons()
                        if (currentTab == TAB_AUDIO && !fallbackActive) {
                            if (isPlaying) { attachEqualizer(); startEqualizer() } else stopEqualizer()
                        }
                    }
                    override fun onPlaybackStateChanged(state: Int) {
                        updatePlaybackButtons()
                        if (currentTab == TAB_AUDIO && !fallbackActive && state == Player.STATE_READY) {
                            val d = exo.duration
                            if (d > 0L && d < Long.MAX_VALUE / 2) {
                                selectedAudioDurationMs = d
                                durationText.text = formatTime(d)
                            }
                        }
                        if (state == Player.STATE_ENDED && currentTab == TAB_AUDIO) {
                            position.progress = 1000
                            stopEqualizer()
                        }
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        val failedUri = currentAudioUri
                        if (currentTab == TAB_AUDIO && failedUri != null && !fallbackActive) {
                            startFallbackPlayer(failedUri, error.errorCodeName)
                        } else {
                            Toast.makeText(this@MediaActivity,
                                "Bu dosya oynatılamadı: ${error.errorCodeName}", Toast.LENGTH_LONG).show()
                        }
                    }
                })
                player = exo
                videoView.player = exo
            }
    }

    private fun startFallbackPlayer(uri: Uri, originalError: String) {
        val requestGeneration = playbackGeneration
        fallbackPlayer?.release()
        fallbackActive = true
        Toast.makeText(this, "Alternatif ses çözümleyicisi deneniyor…", Toast.LENGTH_SHORT).show()
        Thread {
            var preparedFile: File? = null
            var frameOffset = 0L
            try {
                val isMp3 = queryDisplayName(uri).lowercase().endsWith(".mp3") ||
                    contentResolver.getType(uri) == "audio/mpeg"
                if (isMp3) {
                    val source = File.createTempFile("veta_mp3_source_", ".bin", cacheDir)
                    contentResolver.openInputStream(uri)?.use { input ->
                        source.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Dosya okunamadı")
                    preparedFile = source
                    frameOffset = findFirstMp3Frame(source)
                    if (frameOffset < 0L) throw IllegalArgumentException("Geçerli MP3 ses karesi bulunamadı")
                }
                runOnUiThread {
                    // A slow MP3 preparation from a previous track must never
                    // start after the user has selected another file or video.
                    if (requestGeneration != playbackGeneration || currentAudioUri != uri) {
                        preparedFile?.delete()
                        return@runOnUiThread
                    }
                    try {
                        val mp = MediaPlayer()
                        fallbackPlayer = mp
                        mp.setOnPreparedListener {
                            it.setVolume(if (muted) 0f else volume.progress / 100f, if (muted) 0f else volume.progress / 100f)
                            selectedAudioDurationMs = it.duration.toLong()
                            durationText.text = formatTime(it.duration.toLong())
                            updateTrackInformation(MediaFile(currentAudioUri ?: Uri.EMPTY, queryDisplayName(currentAudioUri ?: Uri.EMPTY), it.duration.toLong()))
                            position.progress = 0
                            it.start()
                            updateAudioButtons()
                            attachEqualizer()
                            startEqualizer()
                            Toast.makeText(this, if (frameOffset > 0L) "MP3 başındaki bozuk veri atlandı; alternatif oynatıcı kullanılıyor." else "Alternatif oynatıcı kullanılıyor.", Toast.LENGTH_LONG).show()
                        }
                        mp.setOnCompletionListener {
                            playButton.text = "▶"
                            position.progress = 1000
                            stopEqualizer()
                        }
                        mp.setOnErrorListener { _, what, extra ->
                            fallbackActive = false
                            stopEqualizer()
                            Toast.makeText(this, "Ses açılamadı (Exo: $originalError, sistem: $what/$extra).", Toast.LENGTH_LONG).show()
                            true
                        }
                        if (preparedFile != null) {
                            RandomAccessFile(preparedFile, "r").use { raf ->
                                mp.setDataSource(raf.fd, frameOffset, raf.length() - frameOffset)
                            }
                        } else {
                            mp.setDataSource(this, uri)
                        }
                        mp.prepareAsync()
                    } catch (e: Exception) {
                        fallbackActive = false
                        Toast.makeText(this, "Alternatif oynatıcı başlatılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                preparedFile?.delete()
                runOnUiThread {
                    if (requestGeneration == playbackGeneration) {
                        fallbackActive = false
                        Toast.makeText(this, "MP3 açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }.start()
    }

    // Finds a valid MPEG Layer III frame and verifies that the next frame is aligned.
    // Returns the byte offset, or -1 when no valid frame is found.
    private fun findFirstMp3Frame(file: File): Long {
        RandomAccessFile(file, "r").use { raf ->
            val limit = minOf(raf.length() - 4L, 1024L * 1024L)
            var offset = 0L
            while (offset <= limit) {
                raf.seek(offset)
                val b0 = raf.read()
                val b1 = raf.read()
                val b2 = raf.read()
                val b3 = raf.read()
                if (b3 < 0) break
                val header = (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
                val frameLength = mp3FrameLength(header)
                if (frameLength == null) { offset++; continue }
                val next = offset + frameLength
                if (next + 4L <= raf.length()) {
                    raf.seek(next)
                    val n0 = raf.read(); val n1 = raf.read(); val n2 = raf.read(); val n3 = raf.read()
                    val nextHeader = (n0 shl 24) or (n1 shl 16) or (n2 shl 8) or n3
                    if (mp3FrameLength(nextHeader) != null) return offset
                } else if (offset == 0L) {
                    return offset
                }
                offset++
            }
        }
        return -1L
    }

    private fun mp3FrameLength(header: Int): Int? {
        if ((header ushr 21) and 0x7FF != 0x7FF) return null
        val version = (header ushr 19) and 0x3
        val layer = (header ushr 17) and 0x3
        val bitrateIndex = (header ushr 12) and 0xF
        val sampleIndex = (header ushr 10) and 0x3
        val padding = (header ushr 9) and 0x1
        if (version == 1 || layer != 1 || bitrateIndex == 0 || bitrateIndex == 15 || sampleIndex == 3) return null
        val mpeg1Bitrates = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
        val mpeg2Bitrates = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
        val rates = when (version) {
            3 -> intArrayOf(44100, 48000, 32000)
            2 -> intArrayOf(22050, 24000, 16000)
            else -> intArrayOf(11025, 12000, 8000)
        }
        val bitrate = (if (version == 3) mpeg1Bitrates else mpeg2Bitrates)[bitrateIndex] * 1000
        val sampleRate = rates[sampleIndex]
        return if (version == 3) (144 * bitrate / sampleRate) + padding
            else (72 * bitrate / sampleRate) + padding
    }


    private fun startMediaNotification() {
        val intent = Intent(this, MediaNotificationService::class.java)
            .setAction(MediaNotificationService.ACTION_START)
        ContextCompat.startForegroundService(this, intent)
    }

    private fun updateMediaNotification(playing: Boolean) {
        val intent = Intent(this, MediaNotificationService::class.java)
            .setAction(MediaNotificationService.ACTION_UPDATE)
            .putExtra(MediaNotificationService.EXTRA_PLAYING, playing)
        try { startService(intent) } catch (_: Exception) {}
    }

    private fun stopMediaNotification() {
        val intent = Intent(this, MediaNotificationService::class.java)
            .setAction(MediaNotificationService.ACTION_DISMISS)
        try { startService(intent) } catch (_: Exception) {}
    }

    private fun updateAudioButtons() = updatePlaybackButtons()

    private fun updatePlaybackButtons() {
        val playing = if (fallbackActive) fallbackPlayer?.isPlaying == true else player?.isPlaying == true
        playButton.text = if (playing) "⏸" else "▶"
        if (::videoView.isInitialized) findViewById<Button>(R.id.btnVideoPlayPause).text = if (playing) "⏸" else "▶"
        if (currentTab == TAB_AUDIO && playing) startEqualizer() else stopEqualizer()
        playButton.isEnabled = true
        if (::videoView.isInitialized) findViewById<Button>(R.id.btnVideoPlayPause).isEnabled = true
        if (::fullscreenPlay.isInitialized) fullscreenPlay.text = if (playing) "⏸" else "▶"
        if (currentTab == TAB_AUDIO) updateMediaNotification(playing)
    }

    private fun togglePlayback() {
        try {
            if (currentTab == TAB_AUDIO && fallbackActive) {
                fallbackPlayer?.let { if (it.isPlaying) it.pause() else it.start() }
            } else {
                val exo = player ?: return
                if (exo.isPlaying) exo.pause() else exo.play()
            }
        } catch (_: Exception) { }
        updatePlaybackButtons()
        handler.postDelayed({ updatePlaybackButtons() }, 120L)
    }


    private fun updateAudioMuteIcon(muted: Boolean) {
        val button = findViewById<Button>(R.id.btnMute)
        val icon = if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up
        button.text = ""
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        button.compoundDrawablePadding = 0
        button.contentDescription = if (muted) "Sesi aç" else "Sesi kapat"
    }

    private fun updateVideoMuteIcon(muted: Boolean) {
        val button = findViewById<Button>(R.id.btnVideoMute)
        val icon = if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up
        button.text = ""
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0)
        button.compoundDrawablePadding = 0
        button.contentDescription = if (muted) "Video sesini aç" else "Video sesini kapat"
    }

    private fun toggleVideoMute() {
        val exo = player ?: return
        if (exo.volume > 0f) {
            exo.volume = 0f
            updateVideoMuteIcon(true)
        } else {
            exo.volume = videoVolume.progress.coerceAtLeast(1) / 100f
            updateVideoMuteIcon(false)
        }
    }

    private fun hasMediaPermission(): Boolean {
        if (Build.VERSION.SDK_INT < 33) return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        val audio = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
        val video = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
        val imagesGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            (Build.VERSION.SDK_INT >= 34 && ContextCompat.checkSelfPermission(this, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED") == PackageManager.PERMISSION_GRANTED)
        return audio && video && imagesGranted
    }

    private fun requestMediaPermission() {
        val permissions = if (Build.VERSION.SDK_INT >= 34) arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VIDEO, "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
        ) else if (Build.VERSION.SDK_INT >= 33) arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO
        ) else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        ActivityCompat.requestPermissions(this, permissions, 41)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && hasMediaPermission()) loadMedia()
        else Toast.makeText(this, "Resim, ses ve video erişim izinleri gerekli.", Toast.LENGTH_LONG).show()
    }

    // Keep MediaStore queries off the UI thread; discard stale refresh results.
    private fun loadMedia() {
        val version = mediaLoadVersion.incrementAndGet()
        mediaExecutor.execute {
            val loadedImages = mutableListOf<MediaFile>()
            val loadedAudios = mutableListOf<MediaFile>()
            val loadedVideos = mutableListOf<MediaFile>()
            try {
                readItems(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, loadedImages, false)
                readItems(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, loadedAudios, true)
                readItems(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, loadedVideos, true)
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && version == mediaLoadVersion.get()) {
                        Toast.makeText(this, "Medya listesi yenilenemedi: ${e.localizedMessage ?: "bilinmeyen hata"}", Toast.LENGTH_LONG).show()
                    }
                }
                return@execute
            }
            runOnUiThread {
                if (isFinishing || isDestroyed || version != mediaLoadVersion.get()) return@runOnUiThread
                images.clear(); images.addAll(loadedImages)
                audios.clear(); audios.addAll(loadedAudios)
                videos.clear(); videos.addAll(loadedVideos)
                displayedItemsLimit = 120
                currentImage = currentImage.coerceIn(-1, images.lastIndex)
                currentAudio = currentAudio.coerceIn(-1, audios.lastIndex)
                currentVideo = currentVideo.coerceIn(-1, videos.lastIndex)
                showItems()
            }
        }
    }

    private fun readItems(uri: Uri, target: MutableList<MediaFile>, withDuration: Boolean) {
        val pathColumn = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        val projection = if (withDuration) arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DURATION, pathColumn)
            else arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, pathColumn)
        contentResolver.query(uri, projection, null, null, MediaStore.MediaColumns.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val durCol = c.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val pathCol = c.getColumnIndex(pathColumn)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val rawPath = if (pathCol >= 0 && !c.isNull(pathCol)) c.getString(pathCol).orEmpty() else ""
                val folder = if (Build.VERSION.SDK_INT < 29 && rawPath.contains("/")) {
                    val parent = rawPath.substringBeforeLast("/")
                    parent.substringAfter("/storage/emulated/0/", parent)
                } else rawPath
                target.add(MediaFile(Uri.withAppendedPath(uri, id.toString()), c.getString(nameCol) ?: "Medya dosyası",
                    if (durCol >= 0 && !c.isNull(durCol)) c.getLong(durCol) else 0L, folder))
            }
        }
    }

    private fun selectTab(tab: Int) {
        if (currentTab != tab) stopAllPlayback(clearMedia = true)
        currentTab = tab
        updateTabButtonAppearance(tab)
        imagePanel.visibility = if (tab == TAB_IMAGES) View.VISIBLE else View.GONE
        audioPanel.visibility = if (tab == TAB_AUDIO) View.VISIBLE else View.GONE
        videoView.visibility = if (tab == TAB_VIDEO) View.VISIBLE else View.GONE
        findViewById<View>(R.id.imageControls).visibility = if (tab == TAB_IMAGES) View.VISIBLE else View.GONE
        imageSearch.visibility = if (tab == TAB_IMAGES) View.VISIBLE else View.GONE
        audioSearch.visibility = if (tab == TAB_AUDIO) View.VISIBLE else View.GONE
        videoSearch.visibility = if (tab == TAB_VIDEO) View.VISIBLE else View.GONE
        findViewById<View>(R.id.audioControls).visibility = if (tab == TAB_AUDIO) View.VISIBLE else View.GONE
        findViewById<View>(R.id.seekVolume).visibility = if (tab == TAB_AUDIO) View.VISIBLE else View.GONE
        findViewById<View>(R.id.videoControls).visibility = if (tab == TAB_VIDEO) View.VISIBLE else View.GONE
        stopEqualizer()
        showItems()
    }

    private fun updateTabButtonAppearance(selected: Int) {
        val buttons = listOf(
            findViewById<Button>(R.id.tabImages),
            findViewById<Button>(R.id.tabAudio),
            findViewById<Button>(R.id.tabVideo)
        )
        val selectedColor = 0xFF087F9D.toInt()
        val idleColor = 0xFF20364F.toInt()
        val selectedText = 0xFFFFFFFF.toInt()
        val idleText = 0xFFB8C9DC.toInt()
        buttons.forEachIndexed { index, button ->
            val active = index == selected
            button.backgroundTintList = ColorStateList.valueOf(if (active) selectedColor else idleColor)
            button.setTextColor(if (active) selectedText else idleText)
            button.alpha = if (active) 1f else 0.78f
            button.isSelected = active
            button.elevation = if (active) 6f * resources.displayMetrics.density else 0f
        }
    }

    private fun showItems() {
        list.removeAllViews()
        val items = when (currentTab) { TAB_IMAGES -> images; TAB_AUDIO -> audios; else -> videos }
        val query = when (currentTab) {
            TAB_IMAGES -> imageSearch.text.toString()
            TAB_AUDIO -> audioSearch.text.toString()
            else -> videoSearch.text.toString()
        }.trim()
        val filteredItems = items.withIndex().filter { (_, item) ->
            query.isBlank() || item.name.contains(query, ignoreCase = true) ||
                item.folderPath.contains(query, ignoreCase = true)
        }.sortedWith(compareBy<IndexedValue<MediaFile>>(
            { entry -> if (query.isNotBlank() && entry.value.name.startsWith(query, ignoreCase = true)) 0 else if (query.isNotBlank() && entry.value.name.contains(query, ignoreCase = true)) 1 else 2 },
            { entry -> entry.value.name.lowercase() }
        ))
        findViewById<View>(R.id.tvCount).visibility = View.GONE
        if (filteredItems.isEmpty()) {
            list.addView(TextView(this).apply { text = "Bu kategoride dosya bulunamadı."; textSize = 15f; setTextColor(0xFFEAF5FF.toInt()); setPadding(18, 24, 18, 24) })
        }
        val highlightedAudio = if (currentTab == TAB_AUDIO) (pendingAudioIndex ?: currentAudio) else -1
        val highlightedVideo = if (currentTab == TAB_VIDEO) (pendingVideoIndex ?: currentVideo) else -1
        filteredItems.take(displayedItemsLimit).forEach { entry ->
            val index = entry.index
            val item = entry.value
            val isCurrentAudio = currentTab == TAB_AUDIO && index == highlightedAudio
            val isCurrentVideo = currentTab == TAB_VIDEO && index == highlightedVideo
            val isCurrentImage = currentTab == TAB_IMAGES && index == currentImage
            val isSelectedMedia = isCurrentAudio || isCurrentVideo || isCurrentImage
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(5, 4, 5, 4)
                if (isSelectedMedia) setBackgroundColor(0xFF174C63.toInt())
            }
            val label = TextView(this).apply {
                val folder = displayFolder(item.folderPath, currentTab)
                val prefix = when (currentTab) {
                    TAB_IMAGES -> "▧  "
                    TAB_AUDIO -> if (isCurrentAudio) "♫  ▶  " else "♫  "
                    else -> if (isCurrentVideo) "▶  ▸  " else "▶  "
                }
                text = prefix + (if (folder.isNotBlank()) folder + "/" else "") + item.name +
                    if (item.duration > 0) "   •   " + formatTime(item.duration) else ""
                textSize = 13f
                setTextColor(if (isSelectedMedia) 0xFFFFFFFF.toInt() else 0xFFEAF5FF.toInt())
                setPadding(8, 12, 4, 12)
                gravity = android.view.Gravity.CENTER_VERTICAL
                setOnClickListener {
                    when (currentTab) {
                        TAB_IMAGES -> { currentImage = index; showImage(item); showItems() }
                        TAB_AUDIO -> playAudio(index)
                        else -> playVideo(item)
                    }
                }
            }
            row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
            val edit = ImageButton(this).apply {
                setImageResource(android.R.drawable.ic_menu_edit)
                contentDescription = "Dosyayı düzenle"
                backgroundTintList = ColorStateList.valueOf(0xFF245B76.toInt())
                setColorFilter(0xFFFFFFFF.toInt())
                setOnClickListener { showEditDialog(item) }
            }
            row.addView(edit, LinearLayout.LayoutParams((42 * resources.displayMetrics.density).toInt(), (42 * resources.displayMetrics.density).toInt()))
            val delete = ImageButton(this).apply {
                setImageResource(android.R.drawable.ic_menu_delete)
                contentDescription = "Dosyayı telefondan sil"
                backgroundTintList = ColorStateList.valueOf(0xFF7A3038.toInt())
                setColorFilter(0xFFFFFFFF.toInt())
                setOnClickListener { confirmDelete(item) }
            }
            row.addView(delete, LinearLayout.LayoutParams((42 * resources.displayMetrics.density).toInt(), (42 * resources.displayMetrics.density).toInt()))
            list.addView(row, LinearLayout.LayoutParams(-1, -2))
            list.addView(View(this).apply { setBackgroundColor(0xFF26394D.toInt()) }, LinearLayout.LayoutParams(-1, 1))
        }
        if (filteredItems.size > displayedItemsLimit) {
            val remaining = filteredItems.size - displayedItemsLimit
            list.addView(Button(this).apply {
                text = "Daha fazla dosya göster  (+$remaining)"
                textSize = 13f
                setTextColor(android.graphics.Color.WHITE)
                background = resources.getDrawable(R.drawable.play_button_background, theme)
                backgroundTintList = ColorStateList.valueOf(0xFF245B76.toInt())
                setOnClickListener {
                    displayedItemsLimit = (displayedItemsLimit + 120).coerceAtMost(filteredItems.size)
                    showItems()
                }
            }, LinearLayout.LayoutParams(-1, (48 * resources.displayMetrics.density).toInt()))
        }
    }

    private fun showImage(item: MediaFile) {
        try {
            imagePreview.setImageURI(item.uri)
            imagePreview.contentDescription = item.name
            imageRotation = 0f
            resetZoom()
        } catch (e: Exception) {
            Toast.makeText(this, "Resim açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun showEditDialog(item: MediaFile) {
        val ext = item.name.substringAfterLast('.', "").lowercase()
        val isAudio = ext in listOf("mp3", "m4a", "aac", "wav", "ogg", "flac", "opus", "wma")
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 8, 20, 4)
        }
        fun input(hintText: String, initial: String): EditText {
            return EditText(this).apply {
                hint = hintText
                setSingleLine(true)
                setText(initial)
            }
        }
        val nameInput = input("Dosya adı", item.name)
        fields.addView(nameInput)
        var titleInput: EditText? = null
        var artistInput: EditText? = null
        var albumInput: EditText? = null
        if (isAudio) {
            var title = item.name.substringBeforeLast('.', item.name)
            var artist = ""
            var album = ""
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(this, item.uri)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.let { title = it }
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
                album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
                retriever.release()
            } catch (_: Exception) {}
            titleInput = input("Parça adı", title)
            artistInput = input("Sanatçı", artist)
            albumInput = input("Albüm", album)
            fields.addView(titleInput)
            fields.addView(artistInput)
            fields.addView(albumInput)
        }
        AlertDialog.Builder(this)
            .setTitle("Dosya bilgilerini düzenle")
            .setView(fields)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Kaydet") { _, _ ->
                val newName = nameInput.text.toString().trim()
                if (newName.isBlank() || newName.contains("/") || newName.contains("\\")) {
                    Toast.makeText(this, "Geçerli bir dosya adı girin.", Toast.LENGTH_LONG).show()
                } else {
                    val values = ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
                        if (isAudio) {
                            put(MediaStore.Audio.Media.TITLE, titleInput?.text?.toString()?.trim().orEmpty())
                            put(MediaStore.Audio.Media.ARTIST, artistInput?.text?.toString()?.trim().orEmpty())
                            put(MediaStore.Audio.Media.ALBUM, albumInput?.text?.toString()?.trim().orEmpty())
                        }
                    }
                    requestMediaWrite(item.uri, values)
                }
            }
            .show()
    }

    private fun requestMediaWrite(uri: Uri, values: ContentValues) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val request = MediaStore.createWriteRequest(contentResolver, listOf(uri))
                pendingMediaEdit = uri to values
                startIntentSenderForResult(request.intentSender, 72, null, 0, 0, 0)
            } else {
                applyMediaChanges(uri, values)
                loadMedia()
                Toast.makeText(this, "Dosya bilgileri güncellendi.", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Dosya düzenlenemedi: " + (e.localizedMessage ?: "izin gerekli"), Toast.LENGTH_LONG).show()
        }
    }

    private fun applyMediaChanges(uri: Uri, values: ContentValues) {
        if (Build.VERSION.SDK_INT >= 29) {
            val pending = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 1) }
            contentResolver.update(uri, pending, null, null)
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        }
        val changed = contentResolver.update(uri, values, null, null)
        if (changed <= 0) throw IllegalStateException("Dosya bilgileri güncellenemedi")
    }
    private fun confirmDelete(item: MediaFile) {
        AlertDialog.Builder(this)
            .setTitle("Dosya telefondan silinsin mi?")
            .setMessage("\"" + item.name + "\" cihazdan tamamen silinecek. Bu işlem geri alınamaz.")
            .setNegativeButton("İptal", null)
            .setPositiveButton("Sil") { _, _ -> requestMediaDelete(item.uri) }
            .show()
    }

    private fun requestMediaDelete(uri: Uri) {
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                val request = MediaStore.createDeleteRequest(contentResolver, listOf(uri))
                startIntentSenderForResult(request.intentSender, 73, null, 0, 0, 0)
            } else {
                val count = contentResolver.delete(uri, null, null)
                if (count > 0) {
                    loadMedia()
                    Toast.makeText(this, "Dosya telefondan silindi.", Toast.LENGTH_SHORT).show()
                } else Toast.makeText(this, "Dosya silinemedi.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= 29 && e is android.app.RecoverableSecurityException) {
                startIntentSenderForResult(e.userAction.actionIntent.intentSender, 73, null, 0, 0, 0)
            } else {
                Toast.makeText(this, "Silme işlemi yapılamadı: " + (e.localizedMessage ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    @Deprecated("Activity result callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 72) {
            val pending = pendingMediaEdit
            pendingMediaEdit = null
            if (resultCode == RESULT_OK && pending != null) {
                try {
                    applyMediaChanges(pending.first, pending.second)
                    loadMedia()
                    Toast.makeText(this, "Dosya adı ve bilgileri kaydedildi.", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, "Değişiklik kaydedilemedi: " + (e.localizedMessage ?: ""), Toast.LENGTH_LONG).show()
                }
            }
        } else if (requestCode == 73) {
            if (resultCode == RESULT_OK) {
                stopAllPlayback(clearMedia = false)
                currentAudio = -1
                currentVideo = -1
                currentImage = -1
                pendingAudioIndex = null
                pendingVideoIndex = null
                loadMedia()
                Toast.makeText(this, "Dosya telefondan silindi.", Toast.LENGTH_SHORT).show()
            } else Toast.makeText(this, "Silme izni verilmedi.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun navigateImage(direction: Int) {
        if (images.isEmpty()) return
        val base = if (currentImage in images.indices) currentImage else 0
        val target = (base + direction).coerceIn(0, images.lastIndex)
        if (target == base) return
        currentImage = target
        showImage(images[target])
        showItems()
    }

    private fun displayFolder(raw: String, tab: Int): String {
        val parts = raw.trim('/').split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return when (tab) {
            TAB_IMAGES -> "Resimlerim"
            TAB_AUDIO -> "Müziklerim"
            else -> "Videolarım"
        }
        val first = when (parts.first().lowercase()) {
            "pictures", "dcim" -> "Resimlerim"
            "music" -> "Müziklerim"
            "movies" -> "Videolarım"
            else -> parts.first()
        }
        return (listOf(first) + parts.drop(1)).joinToString("/")
    }

    private fun applyImageTransform() {
        val drawable = imagePreview.drawable ?: return
        val viewW = imagePreview.width.toFloat()
        val viewH = imagePreview.height.toFloat()
        if (viewW <= 0f || viewH <= 0f) return
        val sourceW = drawable.intrinsicWidth.toFloat().coerceAtLeast(1f)
        val sourceH = drawable.intrinsicHeight.toFloat().coerceAtLeast(1f)
        val radians = Math.toRadians(imageRotation.toDouble())
        val rotatedW = kotlin.math.abs(sourceW * kotlin.math.cos(radians)) + kotlin.math.abs(sourceH * kotlin.math.sin(radians))
        val rotatedH = kotlin.math.abs(sourceW * kotlin.math.sin(radians)) + kotlin.math.abs(sourceH * kotlin.math.cos(radians))
        val fit = minOf(viewW / rotatedW, viewH / rotatedH)
        val scale = (fit * zoom).toFloat()
        val matrix = Matrix()
        matrix.postTranslate(-sourceW / 2f, -sourceH / 2f)
        matrix.postScale(scale, scale)
        matrix.postRotate(imageRotation)
        matrix.postTranslate(viewW / 2f, viewH / 2f)
        imagePreview.scaleType = ImageView.ScaleType.MATRIX
        imagePreview.imageMatrix = matrix
    }

    private fun rotateImage(degrees: Float) {
        imageRotation = (imageRotation + degrees + 360f) % 360f
        applyImageTransform()
    }

    private fun updateTrackInformation(item: MediaFile) {
        var artist = ""
        var album = ""
        var title = item.name.substringBeforeLast('.', item.name)
        var art: android.graphics.Bitmap? = null
        try {
            val retriever = MediaMetadataRetriever()
            retriever.setDataSource(this, item.uri)
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty()
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty()
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }?.let { title = it }
            retriever.embeddedPicture?.let { bytes -> art = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
            retriever.release()
        } catch (_: Exception) {}
        try {
            contentResolver.query(item.uri, arrayOf(MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.takeIf { it.isNotBlank() }?.let { title = it }
                    cursor.getString(1)?.takeIf { it.isNotBlank() }?.let { artist = it }
                    cursor.getString(2)?.takeIf { it.isNotBlank() }?.let { album = it }
                }
            }
        } catch (_: Exception) {}
        titleView.text = listOf("Parça: $title", artist.takeIf { it.isNotBlank() }?.let { "Sanatçı: $it" }, album.takeIf { it.isNotBlank() }?.let { "Albüm: $it" })
            .filterNotNull().joinToString("\n")
        if (art != null) artistArtwork.setImageBitmap(art)
        else {
            try { artistArtwork.setImageDrawable(packageManager.getApplicationIcon(packageName)) }
            catch (_: Exception) { artistArtwork.setImageResource(R.mipmap.ic_launcher) }
            artistArtwork.scaleType = ImageView.ScaleType.FIT_CENTER
        }
    }

    private fun buildFullscreenOverlay() {
        val frame = findViewById<FrameLayout>(R.id.mediaViewerFrame)
        fullscreenOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)
            setBackgroundColor(0x55000000)
            visibility = View.GONE
        }
        val top = LinearLayout(this).apply { gravity = android.view.Gravity.END }
        val back = Button(this).apply {
            text = "↩"
            textSize = 24f
            contentDescription = "Tam ekrandan çık"
            setOnClickListener { if (videoFullscreen) toggleVideoFullscreen() }
        }
        val dp = resources.displayMetrics.density
        top.addView(back, LinearLayout.LayoutParams((52 * dp).toInt(), (52 * dp).toInt()))
        fullscreenOverlay.addView(top, LinearLayout.LayoutParams(-1, -2))
        fullscreenOverlay.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        val bottom = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((12 * dp).toInt(), (10 * dp).toInt(), (12 * dp).toInt(), (18 * dp).toInt()); setBackgroundColor(0x99000000.toInt()) }
        val times = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
        fullscreenCurrent = TextView(this).apply { text = "0:00"; setTextColor(-1) }
        fullscreenDuration = TextView(this).apply { text = "0:00"; setTextColor(-1); gravity = android.view.Gravity.END }
        fullscreenSeek = SeekBar(this).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) { val d = player?.duration ?: 0L; if (d > 0L) player?.seekTo(d * progress / 1000L) }
            })
        }
        times.addView(fullscreenCurrent, LinearLayout.LayoutParams((52 * dp).toInt(), -2))
        times.addView(fullscreenSeek, LinearLayout.LayoutParams(0, (42 * dp).toInt(), 1f))
        times.addView(fullscreenDuration, LinearLayout.LayoutParams(48, -2))
        bottom.addView(times)
        val actions = LinearLayout(this).apply { gravity = android.view.Gravity.CENTER }
        fullscreenPlay = Button(this).apply {
            setBackgroundResource(R.drawable.play_button_background)
            backgroundTintList = ColorStateList.valueOf(0xFF087F9D.toInt())
            foreground = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
            stateListAnimator = null
            elevation = 6f * dp
            translationZ = 2f * dp
            setTextColor(android.graphics.Color.WHITE)
            text = "▶"; textSize = 30f
            setOnClickListener { player?.let { if (it.isPlaying) it.pause() else it.play(); text = if (it.isPlaying) "⏸" else "▶" } }
        }
        val stop = Button(this).apply { text = "■"; textSize = 22f; setOnClickListener { player?.pause(); player?.seekTo(0); fullscreenSeek.progress = 0; fullscreenCurrent.text = "0:00"; fullscreenPlay.text = "▶" } }
        actions.addView(fullscreenPlay, LinearLayout.LayoutParams((76 * dp).toInt(), (54 * dp).toInt()))
        actions.addView(stop, LinearLayout.LayoutParams(0, 48, 1f))
        bottom.addView(actions)
        fullscreenOverlay.addView(bottom, LinearLayout.LayoutParams(-1, -2))
        frame.addView(fullscreenOverlay, FrameLayout.LayoutParams(-1, -1))
    }

    private fun toggleVideoFullscreen() {
        val exo = player
        val wasPlaying = exo?.isPlaying == true
        videoFullscreen = !videoFullscreen
        fullscreenBackCallback.isEnabled = videoFullscreen
        val chrome = if (videoFullscreen) View.GONE else View.VISIBLE
        findViewById<View>(R.id.appTitle).visibility = chrome
        findViewById<View>(R.id.tabImages).visibility = chrome
        findViewById<View>(R.id.tabAudio).visibility = chrome
        findViewById<View>(R.id.tabVideo).visibility = chrome
        findViewById<View>(R.id.tvCount).visibility = View.GONE
        fullscreenOverlay.visibility = if (videoFullscreen) View.VISIBLE else View.GONE
        findViewById<View>(R.id.videoControls).visibility = if (videoFullscreen) View.GONE else View.VISIBLE
        (findViewById<View>(R.id.mediaList).parent as View).visibility = chrome
        val root = findViewById<LinearLayout>(R.id.rootLayout)
        if (videoFullscreen) {
            root.setPadding(0, 0, 0, 0)
            val frameParams = findViewById<View>(R.id.mediaViewerFrame).layoutParams as LinearLayout.LayoutParams
            frameParams.height = 0
            frameParams.weight = 1f
            findViewById<View>(R.id.mediaViewerFrame).layoutParams = frameParams
            window.decorView.systemUiVisibility =
                (View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                 View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                 View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
        } else {
            root.setPadding(normalRootPadding, normalRootPadding, normalRootPadding, normalRootPadding)
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
            applyOrientationLayout(resources.configuration.orientation)
        }
        findViewById<Button>(R.id.btnVideoFullscreen).text = "⛶"
        // Keep the same player and playback position while the video surface resizes.
        videoView.player = exo
        videoView.requestLayout()
        fullscreenOverlay.requestLayout()
        if (wasPlaying) videoView.post { exo?.play() }
    }

    private fun attachEqualizer() {
        try {
            val session = if (fallbackActive) fallbackPlayer?.audioSessionId ?: 0 else player?.audioSessionId ?: 0
            if (session <= 0) return

            // Keep the effect attached to the active audio session. Releasing and
            // recreating it for every +/- tap can interrupt playback on some devices.
            if (equalizer == null || equalizerSessionId != session) {
                equalizer?.release()
                equalizer = Equalizer(0, session)
                equalizerSessionId = session
            }

            val eq = equalizer ?: return
            eq.enabled = true
            for (i in 0 until eq.numberOfBands.toInt()) {
                val center = (eq.getCenterFreq(i.toShort()).toInt() / 1000).coerceAtLeast(1)
                val closest = equalizerFrequencies.indices
                    .sortedBy { kotlin.math.abs(kotlin.math.ln(equalizerFrequencies[it].toDouble() / center.toDouble())) }
                    .take(2)
                val weights = closest.map {
                    1.0 / (kotlin.math.abs(kotlin.math.ln(equalizerFrequencies[it].toDouble() / center.toDouble())) + 0.001)
                }
                val weightedDb = closest.indices.sumOf { equalizerLevels[closest[it]] * weights[it] } / weights.sum()
                val range = eq.bandLevelRange
                eq.setBandLevel(i.toShort(), (weightedDb * 100.0).toInt().coerceIn(range[0].toInt(), range[1].toInt()).toShort())
            }
        } catch (_: Exception) {
            // An unavailable device equalizer must not affect the music player.
            equalizer = null
            equalizerSessionId = 0
        }
    }

    private fun changeEqualizerBand(index: Int, delta: Int) {
        equalizerLevels[index] = (equalizerLevels[index] + delta).coerceIn(-12, 12)
        val labelId = resources.getIdentifier("eqValue${index + 1}", "id", packageName)
        findViewById<TextView>(labelId).text = "${equalizerLevels[index]} dB"
        attachEqualizer()
    }


    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyOrientationLayout(newConfig.orientation)
    }

    private fun applyOrientationLayout(orientation: Int) {
        val landscape = orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = findViewById<LinearLayout>(R.id.rootLayout)
        val filesScroll = list.parent as View
        filesScroll.visibility = if (landscape) View.GONE else View.VISIBLE
        val filesIndex = root.indexOfChild(filesScroll)
        if (filesIndex > 0) root.getChildAt(filesIndex - 1).visibility = if (landscape) View.GONE else View.VISIBLE
        findViewById<View>(R.id.mediaViewerFrame).layoutParams =
            findViewById<View>(R.id.mediaViewerFrame).layoutParams.apply {
                height = 0
                (this as LinearLayout.LayoutParams).weight = if (landscape) 1.65f else 1.1f
            }
        window.decorView.post {
            videoView.requestLayout()
            imagePreview.requestLayout()
            audioPanel.requestLayout()
            applyImageTransform()
        }
    }

    private fun changeZoom(factor: Float) {
        zoom = (zoom * factor).coerceIn(0.5f, 5f)
        imagePreview.scaleType = ImageView.ScaleType.MATRIX
        val matrix = Matrix()
        matrix.postRotate(imageRotation, imagePreview.width / 2f, imagePreview.height / 2f)
        matrix.postScale(zoom, zoom, imagePreview.width / 2f, imagePreview.height / 2f)
        applyImageTransform()
    }

    private fun resetZoom() {
        zoom = 1f
        imagePreview.scaleType = ImageView.ScaleType.FIT_CENTER
        imagePreview.imageMatrix = Matrix()
    }

    private fun stopAllPlayback(clearMedia: Boolean) {
        stopMediaNotification()
        playbackGeneration++
        handler.removeCallbacks(audioNavigationTask)
        handler.removeCallbacks(videoNavigationTask)
        pendingAudioIndex = null
        pendingVideoIndex = null

        // Release the fallback engine first, then stop the shared ExoPlayer.
        // This prevents a late MediaPlayer prepare callback from overlapping it.
        fallbackPlayer?.setOnPreparedListener(null)
        fallbackPlayer?.setOnCompletionListener(null)
        fallbackPlayer?.setOnErrorListener(null)
        try { fallbackPlayer?.stop() } catch (_: Exception) {}
        fallbackPlayer?.release()
        fallbackPlayer = null
        fallbackActive = false

        player?.let { exo ->
            try {
                exo.pause()
                if (clearMedia) {
                    exo.stop()
                    exo.clearMediaItems()
                } else {
                    exo.seekTo(0L)
                }
            } catch (_: Exception) {}
        }
        stopEqualizer()
    }

    private fun startMedia(item: MediaFile, audio: Boolean) {
        try {
            stopAllPlayback(clearMedia = true)
            if (audio) {
                currentAudioUri = item.uri
                startMediaNotification()
                selectedAudioDurationMs = item.duration
            } else currentAudioUri = null
            val exo = ensurePlayer()
            exo.stop()
            exo.clearMediaItems()
            val lowerName = item.name.lowercase()
            val mediaItem = if (audio && (lowerName.endsWith(".mp3") || contentResolver.getType(item.uri) == "audio/mpeg")) {
                ExoMediaItem.Builder().setUri(item.uri).setMimeType(MimeTypes.AUDIO_MPEG)
                    .setMediaMetadata(MediaMetadata.Builder().setTitle(item.name).build()).build()
            } else ExoMediaItem.Builder().setUri(item.uri)
                .setMediaMetadata(MediaMetadata.Builder().setTitle(item.name).build()).build()
            exo.setMediaItem(mediaItem)
            exo.prepare()
            exo.play()
            if (audio) {
                attachEqualizer()
                updateTrackInformation(item)
                position.progress = 0
                currentTime.text = "0:00"
                durationText.text = if (item.duration > 0) formatTime(item.duration) else "0:00"
            }
        } catch (e: Exception) {
            if (audio) startFallbackPlayer(item.uri, "başlatma hatası")
            else Toast.makeText(this, "Medya açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    // Coalesce rapid next/previous taps into one player transition. ExoPlayer
    // must finish the current asynchronous prepare/stop transition before another
    // media item is installed; restarting it on every tap can freeze or crash.
    private fun queueAudioNavigation(direction: Int) {
        if (currentTab != TAB_AUDIO || audios.isEmpty()) return
        val base = pendingAudioIndex ?: currentAudio
        val start = if (base in audios.indices) base else 0
        val target = (start + direction).coerceIn(0, audios.lastIndex)
        if (target == start) return
        pendingAudioIndex = target
        // Show the destination in the playlist immediately, even while rapid
        // taps are being coalesced into one playback transition.
        showItems()
        handler.removeCallbacks(audioNavigationTask)
        handler.postDelayed(audioNavigationTask, 250L)
    }

    private fun playAudio(index: Int) {
        if (index !in audios.indices) return
        currentAudio = index
        pendingAudioIndex = null
        showItems()
        startMedia(audios[index], true)
    }

    private fun playVideo(item: MediaFile) {
        val index = videos.indexOfFirst { it.uri == item.uri }
        if (index >= 0) playVideo(index) else {
            currentVideo = -1
            pendingVideoIndex = null
            showItems()
            startMedia(item, false)
        }
    }

    private fun playVideo(index: Int) {
        if (index !in videos.indices) return
        currentVideo = index
        pendingVideoIndex = null
        showItems()
        startMedia(videos[index], false)
        updatePlaybackButtons()
    }

    private fun queueVideoNavigation(direction: Int) {
        if (currentTab != TAB_VIDEO || videos.isEmpty()) return
        val base = pendingVideoIndex ?: currentVideo
        val start = if (base in videos.indices) base else 0
        val target = (start + direction).coerceIn(0, videos.lastIndex)
        if (target == start) return
        pendingVideoIndex = target
        showItems()
        handler.removeCallbacks(videoNavigationTask)
        handler.postDelayed(videoNavigationTask, 250L)
    }

    private fun startEqualizer() {
        if (animators.isNotEmpty()) return
        bars.forEachIndexed { i, bar ->
            val animator = ValueAnimator.ofInt(12 + i * 3, 42 + (i % 4) * 17, 18 + (i % 3) * 8).apply {
                duration = 240L + i * 45L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { value ->
                    val h = (value.animatedValue as Int)
                    bar.layoutParams = bar.layoutParams.apply { height = (h * resources.displayMetrics.density).toInt() }
                }
            }
            animators.add(animator)
            animator.start()
        }
    }

    private fun stopEqualizer() {
        animators.forEach { it.cancel() }
        animators.clear()
    }

    private fun formatTime(ms: Long): String {
        val sec = (ms.coerceAtLeast(0L)) / 1000
        return String.format("%d:%02d", sec / 60, sec % 60)
    }

    override fun onDestroy() {
        mediaLoadVersion.incrementAndGet()
        mediaExecutor.shutdownNow()
        try { unregisterReceiver(mediaCommandReceiver) } catch (_: Exception) {}
        stopMediaNotification()
        handler.removeCallbacks(progressTask)
        handler.removeCallbacks(audioNavigationTask)
        pendingAudioIndex = null
        stopEqualizer()
        equalizer?.release()
        equalizer = null
        equalizerSessionId = 0
        videoView.player = null
        player?.release()
        player = null
        fallbackPlayer?.release()
        fallbackPlayer = null
        super.onDestroy()
    }

    companion object {
        private const val TAB_IMAGES = 0
        private const val TAB_AUDIO = 1
        private const val TAB_VIDEO = 2
    }
}
