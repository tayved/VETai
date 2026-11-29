package com.aihub.app.ui

import com.aihub.app.R

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MediaLibraryActivity : AppCompatActivity() {
    private data class MediaItem(val uri: Uri, val name: String, val duration: Long)
    private val audioItems = mutableListOf<MediaItem>()
    private val videoItems = mutableListOf<MediaItem>()
    private var player: MediaPlayer? = null
    private var currentAudio = -1
    private lateinit var list: LinearLayout
    private lateinit var videoView: VideoView
    private lateinit var audioPanel: LinearLayout
    private lateinit var playButton: Button
    private lateinit var titleView: TextView
    private lateinit var volume: SeekBar
    private var showingAudio = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_library)
        title = "Telefon Medya Oynatıcı"
        list = findViewById(R.id.mediaList)
        videoView = findViewById(R.id.videoView)
        audioPanel = findViewById(R.id.audioPanel)
        playButton = findViewById(R.id.btnPlayPause)
        titleView = findViewById(R.id.tvNowPlaying)
        volume = findViewById(R.id.seekVolume)
        findViewById<Button>(R.id.btnAudioTab).setOnClickListener { showingAudio = true; showItems() }
        findViewById<Button>(R.id.btnVideoTab).setOnClickListener { showingAudio = false; showItems() }
        playButton.setOnClickListener {
            val p = player
            if (p != null) {
                if (p.isPlaying) { p.pause(); playButton.text = "▶ Devam et" }
                else { p.start(); playButton.text = "⏸ Duraklat" }
            }
        }
        findViewById<Button>(R.id.btnPrevious).setOnClickListener { playAudio((currentAudio - 1).coerceAtLeast(0)) }
        findViewById<Button>(R.id.btnNext).setOnClickListener { playAudio((currentAudio + 1).coerceAtMost(audioItems.lastIndex)) }
        volume.progress = 100
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, value: Int, fromUser: Boolean) {
                val v = value.coerceIn(0,100) / 100f
                player?.setVolume(v, v)
                videoView.setOnPreparedListener { mp -> mp.setVolume(v, v) }
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        if (hasMediaPermission()) loadMedia() else requestMediaPermission()
    }

    private fun hasMediaPermission(): Boolean {
        val permissions = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        return permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun requestMediaPermission() {
        val permissions = if (Build.VERSION.SDK_INT >= 33)
            arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO)
        else arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        ActivityCompat.requestPermissions(this, permissions, 41)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 41 && hasMediaPermission()) loadMedia()
        else Toast.makeText(this, "Medya listesini göstermek için ses ve video erişim izni gerekli.", Toast.LENGTH_LONG).show()
    }

    private fun loadMedia() {
        audioItems.clear(); videoItems.clear()
        readItems(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, audioItems)
        readItems(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, videoItems)
        showItems()
    }

    private fun readItems(collection: Uri, target: MutableList<MediaItem>) {
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DURATION)
        contentResolver.query(collection, projection, null, null, MediaStore.MediaColumns.DISPLAY_NAME + " COLLATE NOCASE ASC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val durationCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = Uri.withAppendedPath(collection, id.toString())
                val name = cursor.getString(nameCol) ?: "Medya dosyası"
                val duration = if (durationCol >= 0 && !cursor.isNull(durationCol)) cursor.getLong(durationCol) else 0L
                target.add(MediaItem(uri, name, duration))
            }
        }
    }

    private fun showItems() {
        list.removeAllViews()
        val items = if (showingAudio) audioItems else videoItems
        audioPanel.visibility = if (showingAudio) View.VISIBLE else View.GONE
        videoView.visibility = if (showingAudio) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.tvMediaCount).text =
            if (showingAudio) "Müzikler: ${audioItems.size}" else "Videolar: ${videoItems.size}"
        if (items.isEmpty()) {
            val empty = TextView(this).apply { text = "Bu kategoride medya dosyası bulunamadı."; textSize = 16f; setPadding(20,24,20,24) }
            list.addView(empty)
        }
        items.forEachIndexed { index, item ->
            val row = TextView(this).apply {
                text = (if (showingAudio) "🎵  " else "🎬  ") + item.name + if (item.duration > 0) "   •   ${formatTime(item.duration)}" else ""
                textSize = 15f
                setPadding(16,18,16,18)
                setBackgroundResource(android.R.drawable.list_selector_background)
                setOnClickListener { if (showingAudio) playAudio(index) else playVideo(item) }
            }
            list.addView(row)
            val divider = View(this).apply { setBackgroundColor(0xFFE1E5EC.toInt()) }
            list.addView(divider, LinearLayout.LayoutParams(-1, 1))
        }
    }

    private fun playAudio(index: Int) {
        if (index !in audioItems.indices) return
        try {
            player?.release()
            currentAudio = index
            val item = audioItems[index]
            player = MediaPlayer().apply {
                setDataSource(this@MediaLibraryActivity, item.uri)
                setOnCompletionListener {
                    if (currentAudio < audioItems.lastIndex) playAudio(currentAudio + 1)
                    else playButton.text = "▶ Çal"
                }
                prepare()
                val v = volume.progress / 100f
                setVolume(v, v)
                start()
            }
            titleView.text = "Çalıyor: ${item.name}"
            playButton.text = "⏸ Duraklat"
        } catch (e: Exception) {
            Toast.makeText(this, "Müzik açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun playVideo(item: MediaItem) {
        try {
            player?.release(); player = null
            audioPanel.visibility = View.GONE
            videoView.visibility = View.VISIBLE
            videoView.setVideoURI(item.uri)
            videoView.setMediaController(MediaController(this).also { it.setAnchorView(videoView) })
            videoView.setOnPreparedListener { mp -> mp.setVolume(volume.progress / 100f, volume.progress / 100f) }
            videoView.start()
            titleView.text = "Video: ${item.name}"
        } catch (e: Exception) {
            Toast.makeText(this, "Video açılamadı: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun formatTime(ms: Long): String {
        val total = ms / 1000
        return String.format("%d:%02d", total / 60, total % 60)
    }

    override fun onDestroy() {
        player?.release(); player = null
        videoView.stopPlayback()
        super.onDestroy()
    }
}
