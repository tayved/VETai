package com.aihub.app.ui

import com.aihub.app.R
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp3.Mp3Extractor
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.media3.ui.PlayerView
import androidx.media3.ui.AspectRatioFrameLayout

class MediaLibraryActivity : AppCompatActivity() {
    private data class MediaFile(val uri: Uri, val name: String, val duration: Long)
    private val audioItems = mutableListOf<MediaFile>()
    private val videoItems = mutableListOf<MediaFile>()
    private var player: ExoPlayer? = null
    private var currentAudio = -1
    private lateinit var list: LinearLayout
    private lateinit var playerView: PlayerView
    private lateinit var audioPanel: LinearLayout
    private lateinit var playButton: Button
    private lateinit var titleView: TextView
    private lateinit var volume: SeekBar
    private lateinit var position: SeekBar
    private lateinit var currentTimeView: TextView
    private lateinit var durationView: TextView
    private val progressHandler = Handler(Looper.getMainLooper())
    private val progressUpdater = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && p.duration > 0 && !position.isPressed) {
                position.progress = ((p.currentPosition.toFloat() / p.duration) * 1000f).toInt().coerceIn(0, 1000)
                currentTimeView.text = formatTime(p.currentPosition)
                durationView.text = formatTime(p.duration)
            }
            progressHandler.postDelayed(this, 500)
        }
    }
    private var showingAudio = true
    private var muted = false
    private var previousVolume = 1f
    private val equalizerAnimators = mutableListOf<ValueAnimator>()
    private val equalizerBars by lazy { (1..9).map { findViewById<View>(resources.getIdentifier("equalizerBar$it", "id", packageName)) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_library)
        title = "Telefon Medya Oynatıcı"
        list = findViewById(R.id.mediaList)
        playerView = findViewById(R.id.videoPlayerView)
        playerView.useController = true
        playerView.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
        audioPanel = findViewById(R.id.audioPanel)
        playButton = findViewById(R.id.btnPlayPause)
        titleView = findViewById(R.id.tvNowPlaying)
        volume = findViewById(R.id.seekVolume)
        position = findViewById(R.id.seekPosition)
        currentTimeView = findViewById(R.id.tvCurrentTime)
        durationView = findViewById(R.id.tvDuration)
        position.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {
                val p = player
                if (fromUser && p != null && p.duration > 0) p.seekTo((p.duration * value / 1000L))
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        progressHandler.post(progressUpdater)
        findViewById<Button>(R.id.btnBackMedia).setOnClickListener { finish() }
        findViewById<Button>(R.id.btnStopMedia).setOnClickListener { player?.stop(); position.progress=0; currentTimeView.text="0:00"; playButton.text="▶ ÇAL"; titleView.text="Bir dosya seçin" }
        findViewById<Button>(R.id.btnAudioTab).setOnClickListener {
            showingAudio = true; audioPanel.visibility = View.VISIBLE
            playerView.visibility = View.GONE; showItems()
        }
        findViewById<Button>(R.id.btnVideoTab).setOnClickListener {
            showingAudio = false; audioPanel.visibility = View.GONE
            playerView.visibility = View.VISIBLE; showItems()
        }
        playButton.setOnClickListener {
            player?.let { if (it.isPlaying) { it.pause(); playButton.text="▶ Devam et" }
                else { it.play(); playButton.text="⏸ Duraklat" } }
        }
        findViewById<Button>(R.id.btnPrevious).setOnClickListener { if (currentAudio > 0) playAudio(currentAudio-1) }
        findViewById<Button>(R.id.btnNext).setOnClickListener { if (currentAudio < audioItems.lastIndex) playAudio(currentAudio+1) }
        volume.progress=100
        findViewById<Button>(R.id.btnVolumeControl).setOnClickListener {
            val p = player
            if (!muted) {
                previousVolume = (p?.volume ?: volume.progress / 100f).coerceAtLeast(0.05f)
                p?.volume = 0f
                muted = true
                findViewById<Button>(R.id.btnVolumeControl).text = "🔇 SESSİZ"
            } else {
                val restored = if (volume.progress == 0) previousVolume else volume.progress / 100f
                p?.volume = restored
                if (volume.progress == 0) volume.progress = (restored * 100).toInt()
                muted = false
                findViewById<Button>(R.id.btnVolumeControl).text = "🔊 SES"
            }
        }
        volume.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s:SeekBar?, value:Int, fromUser:Boolean) { if (!muted) player?.volume=value.coerceIn(0,100)/100f }
            override fun onStartTrackingTouch(s:SeekBar?) {}
            override fun onStopTrackingTouch(s:SeekBar?) {}
        })
        if (hasMediaPermission()) loadMedia() else requestMediaPermission()
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val extractors = DefaultExtractorsFactory().setMp3ExtractorFlags(
            Mp3Extractor.FLAG_ENABLE_CONSTANT_BITRATE_SEEKING or Mp3Extractor.FLAG_ENABLE_INDEX_SEEKING
        )
        return ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this, extractors))
            .build().also { exo ->
            exo.volume=volume.progress/100f
            exo.addListener(object: Player.Listener {
                override fun onIsPlayingChanged(isPlaying:Boolean) {
                    if (showingAudio) playButton.text=if(isPlaying) "⏸ Duraklat" else "▶ Çal"
                    if (showingAudio) { if (isPlaying) startEqualizerAnimation() else stopEqualizerAnimation() }
                }
                override fun onPlayerError(error:PlaybackException) {
                    Toast.makeText(this@MediaLibraryActivity,
                        "Oynatma hatası: ${error.errorCodeName}. Dosya biçimi veya kodlaması desteklenmiyor olabilir.",
                        Toast.LENGTH_LONG).show()
                    playButton.text="▶ Çal"
                }
            })
            player=exo
            playerView.player=exo
        }
    }

    private fun hasMediaPermission():Boolean {
        val p=if(Build.VERSION.SDK_INT>=33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO,Manifest.permission.READ_MEDIA_VIDEO)
            else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        return p.all { ContextCompat.checkSelfPermission(this,it)==PackageManager.PERMISSION_GRANTED }
    }
    private fun requestMediaPermission() {
        val p=if(Build.VERSION.SDK_INT>=33) arrayOf(Manifest.permission.READ_MEDIA_AUDIO,Manifest.permission.READ_MEDIA_VIDEO)
            else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        ActivityCompat.requestPermissions(this,p,41)
    }
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==41 && hasMediaPermission()) loadMedia()
        else Toast.makeText(this,"Medya erişim izni gerekli.",Toast.LENGTH_LONG).show()
    }
    private fun loadMedia() {
        audioItems.clear(); videoItems.clear()
        readItems(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,audioItems)
        readItems(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,videoItems)
        showItems()
    }
    private fun readItems(collection:Uri,target:MutableList<MediaFile>) {
        val projection=arrayOf(MediaStore.MediaColumns._ID,MediaStore.MediaColumns.DISPLAY_NAME,MediaStore.MediaColumns.DURATION)
        contentResolver.query(collection,projection,null,null,MediaStore.MediaColumns.DISPLAY_NAME+" COLLATE NOCASE ASC")?.use { c ->
            val idCol=c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol=c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val durCol=c.getColumnIndex(MediaStore.MediaColumns.DURATION)
            while(c.moveToNext()) {
                val id=c.getLong(idCol)
                target.add(MediaFile(Uri.withAppendedPath(collection,id.toString()),
                    c.getString(nameCol) ?: "Medya dosyası",
                    if(durCol>=0 && !c.isNull(durCol)) c.getLong(durCol) else 0L))
            }
        }
    }
    private fun showItems() {
        list.removeAllViews()
        val items=if(showingAudio) audioItems else videoItems
        audioPanel.visibility=if(showingAudio) View.VISIBLE else View.GONE
        playerView.visibility=if(showingAudio) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvMediaCount).text=if(showingAudio) "Müzikler: ${audioItems.size}" else "Videolar: ${videoItems.size}"
        if(items.isEmpty()) list.addView(TextView(this).apply { text="Bu kategoride medya dosyası bulunamadı."; textSize=16f; setPadding(20,24,20,24) })
        items.forEachIndexed { index,item ->
            list.addView(TextView(this).apply {
                text=(if(showingAudio) "🎵  " else "🎬  ")+item.name+(if(item.duration>0) "   •   ${formatTime(item.duration)}" else "")
                textSize=14f; setTextColor(0xFFEAF5FF.toInt()); setPadding(16,18,16,18); setBackgroundColor(0xFF14263B.toInt()); setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { if(showingAudio) playAudio(index) else playVideo(item) }
            })
            list.addView(View(this).apply { setBackgroundColor(0xFFE1E5EC.toInt()) },LinearLayout.LayoutParams(-1,1))
        }
    }
    private fun startMedia(item:MediaFile,isAudio:Boolean) {
        try {
            val exo=ensurePlayer()
            exo.stop(); exo.clearMediaItems(); exo.setMediaItem(ExoMediaItem.fromUri(item.uri))
            exo.prepare(); exo.play()
            titleView.text=(if(isAudio) "Çalıyor: " else "Video: ")+item.name
            playButton.text="⏸ Duraklat"
        } catch(e:Exception) {
            Toast.makeText(this,"Medya açılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}",Toast.LENGTH_LONG).show()
        }
    }
    private fun playAudio(index:Int) {
        if(index !in audioItems.indices) return
        currentAudio=index; showingAudio=true; audioPanel.visibility=View.VISIBLE; playerView.visibility=View.GONE
        startMedia(audioItems[index],true)
    }
    private fun playVideo(item:MediaFile) {
        showingAudio=false; audioPanel.visibility=View.GONE; playerView.visibility=View.VISIBLE
        startMedia(item,false)
    }
    private fun startEqualizerAnimation() {
        if (equalizerAnimators.isNotEmpty()) return
        equalizerBars.forEachIndexed { index, bar ->
            val animator = ValueAnimator.ofInt(10 + (index % 3) * 8, 45 + (index % 4) * 15, 16 + (index % 5) * 7).apply {
                duration = 260L + index * 47L
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { value ->
                    val height = (value.animatedValue as Int).coerceAtMost(112)
                    bar.layoutParams = bar.layoutParams.apply { this.height = (height * resources.displayMetrics.density).toInt() }
                }
            }
            equalizerAnimators.add(animator)
            animator.start()
        }
    }

    private fun stopEqualizerAnimation() {
        equalizerAnimators.forEach { it.cancel() }
        equalizerAnimators.clear()
    }

    private fun formatTime(ms:Long):String { val t=ms/1000; return String.format("%d:%02d",t/60,t%60) }
    override fun onDestroy() {
        progressHandler.removeCallbacks(progressUpdater)
        stopEqualizerAnimation()
        playerView.player=null; player?.release(); player=null
        super.onDestroy()
    }
}