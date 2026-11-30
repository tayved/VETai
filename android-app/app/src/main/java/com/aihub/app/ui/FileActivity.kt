package com.aihub.app.ui

import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.view.View
import android.widget.ArrayAdapter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.databinding.ActivityFileBinding
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

class FileActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFileBinding
    private var selectedMediaUri: Uri? = null
    private var selectedMediaName: String = "dosya"
    private var previewBitmap: Bitmap? = null
    private var mediaPlayer: MediaPlayer? = null
    private var videoMediaPlayer: MediaPlayer? = null
    private var mediaDurationMs: Long = 0L
    private var imageZoom = 1f

    private val mediaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            selectedMediaUri = uri
            selectedMediaName = queryDisplayName(uri) ?: "dosya"
            previewBitmap = null
            mediaDurationMs = 0L
            mediaPlayer?.release()
            mediaPlayer = null
            videoMediaPlayer = null
            imageZoom = 1f
            binding.imageMediaPreview.scaleX = 1f
            binding.imageMediaPreview.scaleY = 1f
            binding.cropSelectionOverlay.scaleX = 1f
            binding.cropSelectionOverlay.scaleY = 1f
            binding.cropSelectionOverlay.visibility = View.GONE
            binding.rangeTimeline.visibility = View.GONE
            binding.tvTimelineHelp.visibility = View.GONE
            binding.mediaPreviewFrame.visibility = View.GONE
            binding.tvSelectedMedia.text = "Seçilen dosya: $selectedMediaName"
            configureMediaOperations(selectedMediaName)
            binding.btnProcessMedia.isEnabled = visibleMediaOperationIndices.isNotEmpty()
        }
    }

    private val mediaOperations = listOf(
        "PDF metnini çıkar",
        "PDF sayfalarını sil",
        "PDF sayfalarını ayır",
        "PDF sayfalarını döndür",
        "Görsel boyutunu değiştir",
        "Görsel biçimini dönüştür",
        "Görseli döndür",
        "Görseldeki yazıyı çıkar (OCR)",
        "Ses / videoyu kes",
        "Ses düzeyini ayarla",
        "Videodan sesi çıkar",
        "Medya bilgilerini göster",
        "Ses / video biçimini dönüştür",
        "Office dosyasını PDF'ye dönüştür"
    )
    private var visibleMediaOperationIndices: List<Int> = mediaOperations.indices.toList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFileBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "Dosya Oluştur ve Düzenle"
        findViewById<View>(com.aihub.app.R.id.btnOpenExcelEditor).setOnClickListener { startActivity(Intent(this, DocumentEditorActivity::class.java).putExtra("mode", "excel")) }
        findViewById<View>(com.aihub.app.R.id.btnOpenWordEditor).setOnClickListener { startActivity(Intent(this, DocumentEditorActivity::class.java).putExtra("mode", "word")) }
        findViewById<View>(com.aihub.app.R.id.btnOpenPdfEditor).setOnClickListener { startActivity(Intent(this, DocumentEditorActivity::class.java).putExtra("mode", "pdf")) }
        findViewById<View>(com.aihub.app.R.id.btnBackFile).setOnClickListener { finish() }

        binding.spinnerMediaOperation.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, mediaOperations
        )
        binding.btnProcessMedia.isEnabled = false
        binding.tvMediaType.text = "Dosya türü: Henüz seçilmedi"
        binding.tvMediaHelp.text = "Dosya seçtiğinizde uygun düzenleme ve dönüştürme seçenekleri burada görünecek."
        binding.spinnerMediaOperation.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val operationIndex = visibleMediaOperationIndices.getOrNull(position) ?: return
                updateMediaOptionHints(operationIndex)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }

        binding.tabLayout.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) {
                binding.layoutExcel.visibility = if (tab.position == 0) View.VISIBLE else View.GONE
                binding.layoutWord.visibility = if (tab.position == 1) View.VISIBLE else View.GONE
                binding.layoutAi.visibility = if (tab.position == 2) View.VISIBLE else View.GONE
                binding.layoutMedia.visibility = if (tab.position == 3) View.VISIBLE else View.GONE
                binding.layoutPdf.visibility = if (tab.position == 4) View.VISIBLE else View.GONE
            }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) {}
        })

        binding.btnChooseMedia.setOnClickListener {
            mediaPicker.launch(arrayOf(
                "application/pdf", "image/*", "audio/*", "video/*",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                "application/msword", "application/vnd.ms-excel",
                "application/vnd.ms-powerpoint", "application/vnd.oasis.opendocument.text",
                "application/vnd.oasis.opendocument.spreadsheet", "*/*"
            ))
        }
        binding.btnProcessMedia.setOnClickListener { processSelectedMedia() }
        findViewById<View>(com.aihub.app.R.id.btnCopyPreview).setOnClickListener {
            val text = binding.tvDocumentPreview.text?.toString().orEmpty()
            if (text.isNotBlank()) {
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Dosya metni", text))
                android.widget.Toast.makeText(this, "Metin kopyalandı", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        binding.btnPreviewMedia.setOnClickListener { previewSelectedMedia() }
        binding.btnMediaRotate.setOnClickListener { rotatePreviewImage() }
        binding.btnMediaCrop.setOnClickListener { cropPreviewImage() }
        binding.btnMediaSave.setOnClickListener { savePreviewMedia() }
        binding.btnMediaPlayPause.setOnClickListener { toggleMediaPlayback() }
        binding.btnImageZoomIn.setOnClickListener { changeImageZoom(0.2f) }
        binding.btnImageZoomOut.setOnClickListener { changeImageZoom(-0.2f) }
        binding.seekMediaVolume.progress = 100
        binding.seekMediaVolume.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                val v = progress.coerceIn(0, 100) / 100f
                mediaPlayer?.setVolume(v, v)
                videoMediaPlayer?.setVolume(v, v)
            }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })
        binding.btnMediaCut.setOnClickListener {
            val cutPosition = visibleMediaOperationIndices.indexOf(8)
            if (cutPosition >= 0) {
                binding.spinnerMediaOperation.setSelection(cutPosition)
                processSelectedMedia()
            } else {
                binding.tvFileResult.text = "Önce ses veya video dosyası seçip önizlemeyi açın."
            }
        }
        // İç önizleme kaydırılırken dış sayfanın kaydırmasını engelle.
        binding.scrollDocumentPreview.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_MOVE ->
                    view.parent.requestDisallowInterceptTouchEvent(true)
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL ->
                    view.parent.requestDisallowInterceptTouchEvent(false)
            }
            false
        }

        binding.btnApplyDocumentCommand.setOnClickListener { applyDocumentCommand() }
        binding.btnCreatePdf.setOnClickListener { createPdfDocument() }

        binding.btnCreateExcel.setOnClickListener {
            val filename = binding.etExcelFilename.text.toString().trim().ifEmpty { "rapor" }
            val csvData = binding.etExcelData.text.toString().trim()
            if (csvData.isEmpty()) { binding.tvFileResult.text = "Lütfen veri girin"; return@setOnClickListener }
            binding.progressBarFile.visibility = View.VISIBLE
            lifecycleScope.launch {
                try {
                    val rows = csvData.split("\n").map { it.split(",").map { c -> c.trim() } }
                    val dataArray = JSONArray()
                    rows.forEach { row -> dataArray.put(JSONArray(row)) }
                    val sheets = JSONArray().put(JSONObject().put("name", "Sayfa1").put("data", dataArray))
                    val result = ApiClient.createExcel(filename, sheets)
                    saveGeneratedFile(result)
                    binding.tvFileResult.text = "✅ Excel dosyası oluşturuldu ve İndirilenler klasörüne kaydedildi: ${result.optString("filename")}"
                } catch (e: Exception) { binding.tvFileResult.text = "❌ Hata: ${e.message}" }
                finally { binding.progressBarFile.visibility = View.GONE }
            }
        }

        binding.btnCreateWord.setOnClickListener {
            val filename = binding.etWordFilename.text.toString().trim().ifEmpty { "belge" }
            val title = binding.etWordTitle.text.toString().trim().ifEmpty { "Başlık" }
            val content = binding.etWordContent.text.toString().trim()
            if (content.isEmpty()) { binding.tvFileResult.text = "Lütfen içerik girin"; return@setOnClickListener }
            binding.progressBarFile.visibility = View.VISIBLE
            lifecycleScope.launch {
                try {
                    val result = ApiClient.createWord(filename, title, content.split("\n"))
                    saveGeneratedFile(result)
                    binding.tvFileResult.text = "✅ Word belgesi oluşturuldu ve İndirilenler klasörüne kaydedildi: ${result.optString("filename")}"
                } catch (e: Exception) { binding.tvFileResult.text = "❌ Hata: ${e.message}" }
                finally { binding.progressBarFile.visibility = View.GONE }
            }
        }

        binding.btnAiGenerate.setOnClickListener {
            val filename = binding.etAiFilename.text.toString().trim().ifEmpty { "ai-dosya" }
            val topic = binding.etAiTopic.text.toString().trim()
            if (topic.isEmpty()) { binding.tvFileResult.text = "Lütfen konu girin"; return@setOnClickListener }
            val fileType = when (binding.spinnerFileType.selectedItem.toString()) {
                "Excel" -> "excel"; "Word" -> "word"; "CSV" -> "csv"; else -> "html"
            }
            binding.progressBarFile.visibility = View.VISIBLE
            lifecycleScope.launch {
                try {
                    val result = ApiClient.aiGenerateFile(filename, topic, fileType)
                    saveGeneratedFile(result)
                    binding.tvFileResult.text = "✅ AI dosyası oluşturuldu ve İndirilenler klasörüne kaydedildi: ${result.optString("filename")}"
                } catch (e: Exception) { binding.tvFileResult.text = "❌ Hata: ${e.message}" }
                finally { binding.progressBarFile.visibility = View.GONE }
            }
        }
    }


    private fun configureMediaOperations(filename: String) {
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val category: String
        val help: String
        visibleMediaOperationIndices = when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "tif", "tiff" -> {
                category = "Görsel"
                help = "Görseli boyutlandırabilir, döndürebilir, yazısını çıkarabilir veya PNG / JPG / WEBP biçimine dönüştürebilirsiniz."
                listOf(4, 5, 6, 7)
            }
            "mp3", "wav", "m4a", "aac", "ogg", "flac", "opus" -> {
                category = "Ses"
                help = "Sesi kesebilir, ses düzeyini ayarlayabilir veya MP3 / WAV gibi başka bir biçime dönüştürebilirsiniz."
                listOf(8, 9, 11, 12)
            }
            "mp4", "mkv", "mov", "avi", "webm", "3gp", "m4v" -> {
                category = "Video"
                help = "Videoyu kesebilir, ses düzeyini ayarlayabilir, sesini ayırabilir veya MP4 / WEBM biçimine dönüştürebilirsiniz."
                listOf(8, 9, 10, 11, 12)
            }
            "pdf" -> {
                category = "PDF"
                help = "PDF metnini çıkarabilir, sayfaları silebilir, ayırabilir veya döndürebilirsiniz."
                listOf(0, 1, 2, 3)
            }
            "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp" -> {
                category = "Office belgesi"
                help = "Word, Excel ve PowerPoint belgelerini PDF biçimine dönüştürebilirsiniz. Metin değiştirme alanları da aşağıda bulunur."
                listOf(13)
            }
            else -> {
                category = "Diğer dosya"
                help = "Bu dosya türü için kullanılabilir bir dönüştürme işlemi bulunamadı."
                emptyList()
            }
        }
        binding.tvMediaType.text = "Dosya türü: $category"
        binding.tvMediaHelp.text = help
        binding.spinnerMediaOperation.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item,
            visibleMediaOperationIndices.map { mediaOperations[it] }
        )
        binding.btnProcessMedia.isEnabled = visibleMediaOperationIndices.isNotEmpty()
        binding.btnProcessMedia.text = if (visibleMediaOperationIndices.isEmpty()) "Bu dosya türü desteklenmiyor" else "Uygula ve İndirilenlere Kaydet"
        if (visibleMediaOperationIndices.isNotEmpty()) updateMediaOptionHints(visibleMediaOperationIndices.first())
    }

    private fun updateMediaOptionHints(operationIndex: Int) {
        val firstHint: String
        val secondHint: String
        val needsFirst: Boolean
        val needsSecond: Boolean
        when (operationIndex) {
            0 -> { firstHint = ""; secondHint = ""; needsFirst = false; needsSecond = false }
            1, 2 -> { firstHint = "Sayfa numaraları (ör. 1,3)"; secondHint = ""; needsFirst = true; needsSecond = false }
            3 -> { firstHint = "Döndürme açısı: 90, 180 veya 270"; secondHint = "Sayfa numaraları (boş = tüm sayfalar)"; needsFirst = true; needsSecond = true }
            4 -> { firstHint = "Genişlik (piksel)"; secondHint = "Yükseklik (piksel)"; needsFirst = true; needsSecond = true }
            5, 12 -> { firstHint = if (operationIndex == 5) "Hedef biçim: PNG, JPG veya WEBP" else "Hedef biçim: MP3, WAV, MP4 veya WEBM"; secondHint = ""; needsFirst = true; needsSecond = false }
            6 -> { firstHint = "Döndürme açısı: 90, 180 veya 270"; secondHint = ""; needsFirst = true; needsSecond = false }
            8 -> { firstHint = ""; secondHint = ""; needsFirst = false; needsSecond = false }
            9 -> { firstHint = "Ses çarpanı (0–4; 1 = değişiklik yok)"; secondHint = ""; needsFirst = true; needsSecond = false }
            else -> { firstHint = ""; secondHint = ""; needsFirst = false; needsSecond = false }
        }
        binding.tilMediaOption1.visibility = if (needsFirst) View.VISIBLE else View.GONE
        binding.tilMediaOption2.visibility = if (needsSecond) View.VISIBLE else View.GONE
        binding.tilMediaOption1.hint = firstHint
        binding.tilMediaOption2.hint = secondHint
    }

    private fun createPdfDocument() {
        val filename = binding.etPdfFilename.text.toString().trim().ifEmpty { "belge" }
            .let { if (it.lowercase(Locale.ROOT).endsWith(".pdf")) it else "$it.pdf" }
        val heading = binding.etPdfTitle.text.toString().trim().ifEmpty { "Belge" }
        val content = binding.etPdfContent.text.toString().trim()
        if (content.isEmpty()) {
            binding.tvFileResult.text = "Lütfen PDF içeriğini girin."
            return
        }
        binding.progressBarFile.visibility = View.VISIBLE
        try {
            val document = android.graphics.pdf.PdfDocument()
            val pageWidth = 595
            val pageHeight = 842
            val margin = 48f
            val titlePaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 20f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
                color = android.graphics.Color.BLACK
            }
            val bodyPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 12f
                typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
                color = android.graphics.Color.BLACK
            }
            val maxWidth = pageWidth - margin * 2
            val lines = mutableListOf<String>()
            content.lines().forEach { paragraph ->
                if (paragraph.isBlank()) { lines.add(""); return@forEach }
                var line = ""
                paragraph.split(Regex("\\s+")).forEach { word ->
                    val candidate = if (line.isEmpty()) word else "$line $word"
                    if (bodyPaint.measureText(candidate) > maxWidth && line.isNotEmpty()) {
                        lines.add(line)
                        line = word
                    } else line = candidate
                }
                if (line.isNotEmpty()) lines.add(line)
            }
            var pageNumber = 1
            var page = document.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
            var canvas = page.canvas
            var y = 72f
            canvas.drawText(heading, margin, y, titlePaint)
            y += 34f
            lines.forEach { line ->
                if (y > pageHeight - 54f) {
                    document.finishPage(page)
                    pageNumber++
                    page = document.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create())
                    canvas = page.canvas
                    y = 60f
                }
                if (line.isNotEmpty()) canvas.drawText(line, margin, y, bodyPaint)
                y += 19f
            }
            document.finishPage(page)
            val output = java.io.ByteArrayOutputStream()
            document.writeTo(output)
            document.close()
            saveToDownloads(filename, "application/pdf", output.toByteArray())
            binding.tvFileResult.text = "✅ PDF oluşturuldu ve İndirilenler klasörüne kaydedildi: $filename"
        } catch (e: Exception) {
            binding.tvFileResult.text = "❌ PDF oluşturulamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}"
        } finally {
            binding.progressBarFile.visibility = View.GONE
        }
    }

    private fun saveGeneratedFile(result: JSONObject) {
        val filename = result.optString("filename").ifBlank { "VT-AI-olusturulan-dosya" }
        val mimeType = result.optString("contentType").ifBlank { "application/octet-stream" }
        val encoded = result.optString("content")
        if (encoded.isBlank()) throw IllegalStateException("Sunucu dosya içeriği döndürmedi.")
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        if (bytes.isEmpty()) throw IllegalStateException("Oluşturulan dosya boş.")
        saveToDownloads(filename, mimeType, bytes)
    }

    private fun previewSelectedMedia() {
        val uri = selectedMediaUri ?: run {
            binding.tvDocumentPreview.text = "Önce bir dosya seçin."
            return
        }
        val extension = selectedMediaName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val mime = contentResolver.getType(uri) ?: "application/octet-stream"
        binding.progressBarFile.visibility = View.VISIBLE
        binding.btnPreviewMedia.isEnabled = false
        binding.tvDocumentPreview.text = "Dosya içeriği okunuyor…"
        lifecycleScope.launch {
            try {
                if (mime.startsWith("image/") || mime.startsWith("audio/") || mime.startsWith("video/")) {
                    showMediaInsideApp(uri, mime)
                    binding.tvFileResult.text = "Medya VT AI içinde açıldı."
                    return@launch
                }
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Dosya okunamadı.")
                if (bytes.isEmpty()) throw IllegalStateException("Dosya boş.")
                if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("Dosya 15 MB sınırını aşıyor.")
                val preview = when (extension) {
                    "pdf" -> ApiClient.processMediaAttachment(
                        selectedMediaName, mime, Base64.encodeToString(bytes, Base64.NO_WRAP),
                        "extract_pdf_text", JSONObject()
                    ).optString("answer")
                    "docx" -> try {
                        ApiClient.processMediaAttachment(
                            selectedMediaName, mime, Base64.encodeToString(bytes, Base64.NO_WRAP),
                            "extract_office_text", JSONObject()
                        ).optString("answer")
                    } catch (serverError: Exception) {
                        // Sunucu/Render 502 verirse DOCX metnini telefonda ZIP/XML içinden çıkar.
                        extractDocxTextLocally(bytes)
                    }
                    "doc", "xls", "xlsx", "pptx" -> ApiClient.processMediaAttachment(
                        selectedMediaName, mime, Base64.encodeToString(bytes, Base64.NO_WRAP),
                        "extract_office_text", JSONObject()
                    ).optString("answer")
                    "txt", "csv", "html", "xml", "json", "md" -> bytes.toString(Charsets.UTF_8)
                    else -> throw IllegalArgumentException("Bu dosya türü için metin önizlemesi henüz desteklenmiyor. PDF, Word, Excel, PowerPoint, TXT ve CSV deneyin.")
                }
                binding.tvDocumentPreview.text = preview.ifBlank { "Dosyada görüntülenecek metin bulunamadı." }
                binding.tvFileResult.text = "İçerik görüntülendi. Düzenleme komutunu aşağıya yazabilirsiniz."
            } catch (e: Exception) {
                binding.tvDocumentPreview.text = "Önizleme açılamadı: " + (e.localizedMessage ?: "Bilinmeyen hata")
            } finally {
                binding.progressBarFile.visibility = View.GONE
                binding.btnPreviewMedia.isEnabled = true
            }
        }
    }

    private fun showMediaInsideApp(uri: Uri, mime: String) {
        binding.mediaPreviewFrame.visibility = View.VISIBLE
        binding.scrollDocumentPreview.visibility = View.GONE
        binding.imageMediaPreview.visibility = View.GONE
        binding.videoMediaPreview.visibility = View.GONE
        binding.audioPreviewLabel.visibility = View.GONE
        binding.mediaPlaybackControls.visibility = View.GONE
        binding.imageZoomControls.visibility = View.GONE
        videoMediaPlayer = null
        when {
            mime.startsWith("image/") -> {
                val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                    ?: throw IllegalStateException("Resim açılamadı.")
                previewBitmap = bitmap
                binding.imageMediaPreview.setImageBitmap(bitmap)
                binding.imageMediaPreview.scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                binding.imageMediaPreview.adjustViewBounds = false
                binding.imageMediaPreview.scaleX = 1f
                binding.imageMediaPreview.scaleY = 1f
                binding.cropSelectionOverlay.scaleX = 1f
                binding.cropSelectionOverlay.scaleY = 1f
                imageZoom = 1f
                binding.imageMediaPreview.visibility = View.VISIBLE
                binding.cropSelectionOverlay.setImageSize(bitmap.width, bitmap.height)
                binding.imageZoomControls.visibility = View.VISIBLE
                binding.cropSelectionOverlay.visibility = View.VISIBLE
                binding.rangeTimeline.visibility = View.GONE
                binding.tvTimelineHelp.visibility = View.GONE
                binding.btnMediaRotate.visibility = View.VISIBLE
                binding.btnMediaCrop.visibility = View.VISIBLE
                binding.btnMediaCut.visibility = View.GONE
            }
            mime.startsWith("video/") -> {
                binding.cropSelectionOverlay.visibility = View.GONE
                binding.videoMediaPreview.setVideoURI(uri)
                binding.videoMediaPreview.visibility = View.VISIBLE
                binding.mediaPlaybackControls.visibility = View.VISIBLE
                binding.btnMediaPlayPause.text = "Ⅱ Durdur"
                binding.videoMediaPreview.setOnPreparedListener { player ->
                    videoMediaPlayer = player
                    val v = binding.seekMediaVolume.progress.coerceIn(0, 100) / 100f
                    player.setVolume(v, v)
                    mediaDurationMs = player.duration.toLong().coerceAtLeast(1L)
                    binding.rangeTimeline.setDuration(mediaDurationMs)
                    binding.rangeTimeline.visibility = View.VISIBLE
                    binding.tvTimelineHelp.visibility = View.VISIBLE
                    binding.tvTimelineHelp.text = "Kesilecek başlangıç ve bitiş noktalarını zaman çizgisi üzerindeki tutamaçlardan seçin."
                    binding.videoMediaPreview.start()
                }
                binding.btnMediaRotate.visibility = View.GONE
                binding.btnMediaCrop.visibility = View.GONE
                binding.btnMediaCut.visibility = View.VISIBLE
            }
            else -> {
                binding.cropSelectionOverlay.visibility = View.GONE
                binding.audioPreviewLabel.text = "♫ Ses dosyası: " + selectedMediaName
                binding.audioPreviewLabel.visibility = View.VISIBLE
                binding.mediaPlaybackControls.visibility = View.VISIBLE
                binding.btnMediaPlayPause.text = "Ⅱ Durdur"
                binding.rangeTimeline.visibility = View.GONE
                mediaPlayer?.release()
                mediaPlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    val initialVolume = binding.seekMediaVolume.progress.coerceIn(0, 100) / 100f
                    setVolume(initialVolume, initialVolume)
                    setDataSource(this@FileActivity, uri)
                    setOnPreparedListener { player ->
                        mediaDurationMs = player.duration.toLong().coerceAtLeast(1L)
                        binding.rangeTimeline.setDuration(mediaDurationMs)
                        binding.rangeTimeline.visibility = View.VISIBLE
                        binding.tvTimelineHelp.visibility = View.VISIBLE
                        binding.tvTimelineHelp.text = "Kesilecek başlangıç ve bitiş noktalarını zaman çizgisi üzerindeki tutamaçlardan seçin."
                        start()
                        binding.btnMediaPlayPause.text = "Ⅱ Durdur"
                        binding.audioPreviewLabel.text = "♫ Çalıyor: " + selectedMediaName
                    }
                    setOnCompletionListener {
                        binding.audioPreviewLabel.text = "♫ Çalma tamamlandı: " + selectedMediaName
                    }
                    setOnErrorListener { _, what, extra ->
                        binding.audioPreviewLabel.text = "Ses çalınamadı (hata: $what/$extra)"
                        true
                    }
                    prepareAsync()
                }
                binding.btnMediaRotate.visibility = View.GONE
                binding.btnMediaCrop.visibility = View.GONE
                binding.btnMediaCut.visibility = View.VISIBLE
            }
        }
    }

    private fun toggleMediaPlayback() {
        if (binding.videoMediaPreview.visibility == View.VISIBLE) {
            if (binding.videoMediaPreview.isPlaying) {
                binding.videoMediaPreview.pause()
                binding.btnMediaPlayPause.text = "▶ Başlat"
            } else {
                binding.videoMediaPreview.start()
                binding.btnMediaPlayPause.text = "Ⅱ Durdur"
            }
            return
        }
        val player = mediaPlayer ?: return
        if (player.isPlaying) {
            player.pause()
            binding.btnMediaPlayPause.text = "▶ Başlat"
            binding.audioPreviewLabel.text = "♫ Duraklatıldı: " + selectedMediaName
        } else {
            if (player.currentPosition >= player.duration && player.duration > 0) player.seekTo(0)
            player.start()
            binding.btnMediaPlayPause.text = "Ⅱ Durdur"
            binding.audioPreviewLabel.text = "♫ Çalıyor: " + selectedMediaName
        }
    }

    private fun changeImageZoom(delta: Float) {
        if (previewBitmap == null) return
        imageZoom = (imageZoom + delta).coerceIn(1f, 3f)
        binding.imageMediaPreview.scaleX = imageZoom
        binding.imageMediaPreview.scaleY = imageZoom
        binding.cropSelectionOverlay.scaleX = imageZoom
        binding.cropSelectionOverlay.scaleY = imageZoom
        binding.tvFileResult.text = "Görüntü yakınlaştırma: %" + (imageZoom * 100).toInt()
    }

    private fun rotatePreviewImage() {
        val source = previewBitmap ?: return
        val matrix = Matrix().apply { postRotate(90f) }
        previewBitmap = Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        binding.imageMediaPreview.setImageBitmap(previewBitmap)
        binding.cropSelectionOverlay.setImageSize(previewBitmap!!.width, previewBitmap!!.height)
        binding.tvFileResult.text = "Resim 90 derece döndürüldü. Kaydet simgesine basın."
    }

    private fun cropPreviewImage() {
        val source = previewBitmap ?: run {
            binding.tvFileResult.text = "Önce bir resim açın."
            return
        }
        val rect = binding.cropSelectionOverlay.getBitmapCropRect() ?: run {
            binding.tvFileResult.text = "Kesme alanı henüz hazır değil."
            return
        }
        if (rect.width() < 2 || rect.height() < 2) {
            binding.tvFileResult.text = "Lütfen daha geniş bir kesme alanı seçin."
            return
        }
        previewBitmap = Bitmap.createBitmap(source, rect.left, rect.top, rect.width(), rect.height())
        binding.imageMediaPreview.setImageBitmap(previewBitmap)
        binding.cropSelectionOverlay.setImageSize(previewBitmap!!.width, previewBitmap!!.height)
        binding.tvFileResult.text = "Seçtiğiniz dikdörtgen alan kırpıldı. Sonucu kontrol edip Kaydet'e basın."
    }

    private fun savePreviewMedia() {
        val bitmap = previewBitmap
        if (bitmap != null) {
            val output = java.io.ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
            val base = selectedMediaName.substringBeforeLast('.', selectedMediaName)
            val outputName = uniqueDownloadName(base + "-duzenlendi.jpg")
            saveToDownloads(outputName, "image/jpeg", output.toByteArray())
            binding.tvFileResult.text = "Düzenlenmiş resim İndirilenler klasörüne kaydedildi: " + outputName
            return
        }
        val uri = selectedMediaUri ?: return
        try {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: throw IllegalStateException("Dosya okunamadı.")
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            saveToDownloads(uniqueDownloadName("kopya-" + selectedMediaName), mime, bytes)
            binding.tvFileResult.text = "Medya dosyasının kopyası İndirilenler klasörüne kaydedildi."
        } catch (e: Exception) {
            binding.tvFileResult.text = "Kaydetme başarısız: " + e.localizedMessage
        }
    }

    private fun openMediaPreview(uri: Uri, mime: String, filename: String) {
        val resolvedMime = when {
            mime.isNotBlank() && mime != "application/octet-stream" -> mime
            filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp") -> "image/*"
            filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("mp3", "wav", "m4a", "aac", "ogg", "flac") -> "audio/*"
            else -> "video/*"
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, resolvedMime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(intent)
        } catch (_: android.content.ActivityNotFoundException) {
            throw IllegalStateException("Bu medya türünü açabilecek bir uygulama telefonda bulunamadı.")
        }
    }

    private fun extractDocxTextLocally(bytes: ByteArray): String {
        val documentXml = java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            var xml: String? = null
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == "word/document.xml") {
                    xml = zip.readBytes().toString(Charsets.UTF_8)
                    break
                }
            }
            xml
        } ?: throw IllegalStateException("Word belgesinin içeriği okunamadı.")

        fun decodeXml(value: String): String = value
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'")
            .replace("&amp;", "&")
            .replace(Regex("&#(\\d+);")) { it.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: it.value }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: it.value }

        val paragraphs = Regex("<w:p(?:\\s[^>]*)?>(.*?)</w:p>", setOf(RegexOption.DOT_MATCHES_ALL))
            .findAll(documentXml)
            .map { paragraph ->
                val part = paragraph.groupValues[1]
                val text = Regex("<w:t(?:\\s[^>]*)?>(.*?)</w:t>", setOf(RegexOption.DOT_MATCHES_ALL))
                    .findAll(part).joinToString("") { decodeXml(it.groupValues[1]) }
                text
            }
            .filter { it.isNotBlank() }
            .toList()

        return paragraphs.joinToString("\\n").ifBlank {
            "Word belgesinde görüntülenecek metin bulunamadı."
        }
    }

    private fun applyDocumentCommand() {
        val uri = selectedMediaUri ?: run {
            binding.tvFileResult.text = "Önce düzenlenecek dosyayı seçin."
            return
        }
        val extension = selectedMediaName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (extension !in setOf("doc", "docx", "xls", "xlsx", "pptx")) {
            binding.tvFileResult.text = "Metin bul/değiştir işlemi Word ve Excel dosyalarında (DOC, DOCX, XLS, XLSX) ve PPTX'te desteklenir. PDF için sayfa işlemlerini kullanın."
            return
        }
        val oldText = binding.etDocumentFind.text.toString()
        val newText = binding.etDocumentReplace.text.toString()
        if (oldText.isBlank()) {
            binding.etDocumentFind.error = "Aranacak metni girin."
            binding.tvFileResult.text = "Lütfen Bul alanına değiştirmek istediğiniz metni yazın."
            return
        }
        binding.etDocumentFind.error = null
        binding.progressBarFile.visibility = View.VISIBLE
        binding.btnApplyDocumentCommand.isEnabled = false
        lifecycleScope.launch {
            try {
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Dosya okunamadı.")
                val options = JSONObject().put("find", oldText).put("replace", newText)
                val result = ApiClient.processMediaAttachment(
                    selectedMediaName, mime, Base64.encodeToString(bytes, Base64.NO_WRAP),
                    "replace_office_text", options
                )
                val files = result.optJSONArray("files")
                if (files == null || files.length() == 0) throw IllegalStateException(result.optString("answer", "Düzenlenmiş dosya alınamadı."))
                val file = files.optJSONObject(0) ?: throw IllegalStateException("Düzenlenmiş dosya bilgisi alınamadı.")
                val outputName = file.optString("filename", "VT-AI-duzenlenmis-" + selectedMediaName)
                val outputMime = file.optString("mimeType", mime)
                val outputBytes = Base64.decode(file.optString("data"), Base64.DEFAULT)
                if (outputBytes.isEmpty()) throw IllegalStateException("Düzenlenmiş dosya boş.")
                saveToDownloads(outputName, outputMime, outputBytes)
                binding.tvFileResult.text = "✅ Düzenleme tamamlandı. Orijinal dosya korunarak yeni dosya İndirilenler klasörüne kaydedildi: " + outputName
                val currentPreview = binding.tvDocumentPreview.text.toString()
                if (currentPreview.isNotBlank()) {
                    binding.tvDocumentPreview.text = currentPreview.replace(oldText, newText)
                }
                binding.etDocumentFind.text?.clear()
                binding.etDocumentReplace.text?.clear()
            } catch (e: Exception) {
                binding.tvFileResult.text = "❌ Düzenleme başarısız: " + (e.localizedMessage ?: "Bilinmeyen hata")
            } finally {
                binding.progressBarFile.visibility = View.GONE
                binding.btnApplyDocumentCommand.isEnabled = true
            }
        }
    }

    private fun processSelectedMedia() {
        val uri = selectedMediaUri ?: run {
            binding.tvFileResult.text = "Önce bir dosya seçin."
            return
        }
        val index = visibleMediaOperationIndices.getOrNull(binding.spinnerMediaOperation.selectedItemPosition) ?: -1
        if (index < 0) {
            binding.tvFileResult.text = "Bu dosya türü için uygun işlem bulunamadı."
            return
        }
        val options = JSONObject()
        val first = binding.etMediaOption1.text.toString().trim()
        val second = binding.etMediaOption2.text.toString().trim()
        val operation = when (index) {
            0 -> "extract_pdf_text"
            1, 2 -> {
                val pages = parsePages(first)
                if (pages.isEmpty()) { binding.tvFileResult.text = "Sayfa numaralarını virgülle ayırarak girin. Örnek: 1,3"; return }
                options.put("pages", JSONArray(pages))
                if (index == 1) "remove_pdf_pages" else "extract_pdf_pages"
            }
            3 -> {
                val degrees = first.toIntOrNull()?.takeIf { it in listOf(90, 180, 270) } ?: 90
                options.put("degrees", degrees)
                if (second.isNotBlank()) options.put("pages", JSONArray(parsePages(second)))
                "rotate_pdf"
            }
            4 -> {
                val width = first.toIntOrNull()?.takeIf { it in 1..10000 } ?: 1200
                val height = second.toIntOrNull()?.takeIf { it in 1..10000 } ?: 1200
                options.put("width", width); options.put("height", height)
                "resize_image"
            }
            5 -> {
                val format = first.uppercase(Locale.ROOT).ifBlank { "PNG" }
                if (format !in listOf("PNG", "JPG", "WEBP")) { binding.tvFileResult.text = "Biçim PNG, JPG veya WEBP olmalı."; return }
                options.put("format", format); "convert_image"
            }
            6 -> {
                val degrees = first.toIntOrNull()?.takeIf { it in listOf(90, 180, 270) } ?: 90
                options.put("degrees", degrees); "rotate_image"
            }
            7 -> "ocr_image"
            8 -> {
                val start = if (mediaDurationMs > 0L) binding.rangeTimeline.startMs / 1000.0 else first.replace(',', '.').toDoubleOrNull()
                val end = if (mediaDurationMs > 0L) binding.rangeTimeline.endMs / 1000.0 else null
                val duration = if (start != null && end != null) end - start else second.replace(',', '.').toDoubleOrNull()
                if (start == null || duration == null || start < 0 || duration <= 0) {
                    binding.tvFileResult.text = "Önizlemeyi açın ve zaman çizgisinde başlangıç ile bitiş noktalarını seçin."; return
                }
                options.put("start", start); options.put("duration", duration); "trim_media"
            }
            9 -> {
                val volume = first.replace(',', '.').toDoubleOrNull()
                if (volume == null || volume !in 0.0..4.0) { binding.tvFileResult.text = "Ses çarpanı 0 ile 4 arasında olmalı. Örnek: 1.5"; return }
                options.put("volume", volume); "adjust_volume"
            }
            10 -> "extract_audio"
            11 -> "probe_media"
            12 -> {
                val format = first.lowercase(Locale.ROOT)
                if (format !in listOf("mp3", "wav", "mp4", "webm")) { binding.tvFileResult.text = "Biçim mp3, wav, mp4 veya webm olmalı."; return }
                options.put("format", format); "convert_audio_video"
            }
            else -> "convert_office_pdf"
        }

        binding.progressBarFile.visibility = View.VISIBLE
        binding.btnProcessMedia.isEnabled = false
        binding.tvFileResult.text = "Dosya işleniyor…"
        lifecycleScope.launch {
            try {
                val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Dosya okunamadı.")
                if (bytes.isEmpty()) throw IllegalStateException("Seçilen dosya boş.")
                if (bytes.size > 15 * 1024 * 1024) throw IllegalStateException("Dosya boyutu 15 MB sınırını aşıyor.")
                val result = ApiClient.processMediaAttachment(
                    selectedMediaName, mime, Base64.encodeToString(bytes, Base64.NO_WRAP), operation, options
                )
                val files = result.optJSONArray("files")
                if (files != null && files.length() > 0) {
                    val file = files.optJSONObject(0) ?: throw IllegalStateException("İşlenmiş dosya bilgisi alınamadı.")
                    val outputName = file.optString("filename", "VT-AI-duzenlenmis-dosya")
                    val outputMime = file.optString("mimeType", "application/octet-stream")
                    val outputBytes = Base64.decode(file.optString("data"), Base64.DEFAULT)
                    saveToDownloads(outputName, outputMime, outputBytes)
                    binding.tvFileResult.text = "✅ İşlem tamamlandı. Dosya İndirilenler klasörüne kaydedildi: $outputName"
                } else {
                    binding.tvFileResult.text = "✅ " + result.optString("answer", "İşlem tamamlandı.")
                }
            } catch (e: Exception) {
                binding.tvFileResult.text = "❌ İşlem başarısız: ${e.localizedMessage ?: "Bilinmeyen hata"}"
            } finally {
                binding.progressBarFile.visibility = View.GONE
                binding.btnProcessMedia.isEnabled = true
            }
        }
    }

    private fun parsePages(value: String): List<Int> =
        Regex("\\d+").findAll(value).mapNotNull { it.value.toIntOrNull() }.filter { it > 0 }.distinct().toList()

    private fun queryDisplayName(uri: Uri): String? =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun uniqueDownloadName(requestedName: String, directory: File? = null): String {
        var cleanName = requestedName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "VT-AI-duzenlenmis-dosya" }

        // Eski/harici kaydetme katmanından "dosya.docx(1)" gelirse
        // uzantıdan önceki standart biçime dönüştür.
        val misplacedSuffix = Regex("^(.*?)(\\.[^.]+)\\((\\d+)\\)$").matchEntire(cleanName)
        if (misplacedSuffix != null) {
            cleanName = "${misplacedSuffix.groupValues[1]}(${misplacedSuffix.groupValues[3]})${misplacedSuffix.groupValues[2]}"
        }

        val dot = cleanName.lastIndexOf('.')
        val baseName = if (dot > 0) cleanName.substring(0, dot) else cleanName
        val extension = if (dot > 0) cleanName.substring(dot) else ""

        val existingNames = mutableSetOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.RELATIVE_PATH),
                null,
                null,
                null
            )?.use { cursor ->
                val nameColumn = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val pathColumn = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (cursor.moveToNext()) {
                    if (nameColumn >= 0 && pathColumn >= 0 &&
                        cursor.getString(pathColumn)?.trimEnd('/') == Environment.DIRECTORY_DOWNLOADS) {
                        existingNames.add(cursor.getString(nameColumn).lowercase(Locale.ROOT))
                    }
                }
            }
        } else {
            directory?.listFiles()?.forEach { existingNames.add(it.name.lowercase(Locale.ROOT)) }
        }

        var candidate = cleanName
        var index = 1
        while (candidate.lowercase(Locale.ROOT) in existingNames ||
            (directory != null && File(directory, candidate).exists())) {
            candidate = "$baseName($index)$extension"
            index++
        }
        return candidate
    }

    private fun saveToDownloads(filename: String, mimeType: String, bytes: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val safeName = uniqueDownloadName(filename)
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirme dosyası oluşturulamadı.")
            try {
                // MediaStore bazı cihazlarda çakışma numarasını uzantının sonuna
                // ekleyebiliyor (ornek.docx(1)). Kaydedilen gerçek adı kontrol et
                // ve numarayı uzantının önüne taşı.
                val actualName = contentResolver.query(
                    uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                if (!actualName.isNullOrBlank() && actualName != safeName) {
                    val misplaced = Regex("^(.*?)(\\.[^.]+)\\((\\d+)\\)$").matchEntire(actualName)
                    val correctedName = if (misplaced != null) {
                        "${misplaced.groupValues[1]}(${misplaced.groupValues[3]})${misplaced.groupValues[2]}"
                    } else safeName
                    if (correctedName != actualName) {
                        val renamed = contentResolver.update(
                            uri,
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, correctedName)
                            },
                            null,
                            null
                        )
                        if (renamed <= 0) {
                            throw IllegalStateException("Dosya adı uzantı korunarak düzeltilemedi.")
                        }
                    }
                }

                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("İşlenmiş dosya kaydedilemedi.")
                contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null)

                // Bazı Android MediaStore sağlayıcıları (1) ekini IS_PENDING=0
                // aşamasında uzantının arkasına taşıyabiliyor. Son adı yayımlandıktan
                // sonra tekrar kontrol et ve numarayı uzantının önüne al.
                val publishedName = contentResolver.query(
                    uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
                if (!publishedName.isNullOrBlank()) {
                    val misplaced = Regex("^(.*?)(\\.[^.]+)\\((\\d+)\\)$").matchEntire(publishedName)
                    if (misplaced != null) {
                        val base = misplaced.groupValues[1]
                        val extension = misplaced.groupValues[2]
                        var suffix = misplaced.groupValues[3].toIntOrNull() ?: 1
                        val allNames = mutableSetOf<String>()
                        contentResolver.query(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
                            null, null, null
                        )?.use { cursor ->
                            while (cursor.moveToNext()) {
                                val name = cursor.getString(0)
                                if (!name.isNullOrBlank() && !name.equals(publishedName, ignoreCase = true)) {
                                    allNames.add(name.lowercase(Locale.ROOT))
                                }
                            }
                        }
                        var correctedName = "$base($suffix)$extension"
                        while (correctedName.lowercase(Locale.ROOT) in allNames) {
                            suffix++
                            correctedName = "$base($suffix)$extension"
                        }
                        val renamed = contentResolver.update(
                            uri,
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, correctedName)
                            },
                            null, null
                        )
                        if (renamed <= 0) {
                            throw IllegalStateException("Dosya adı uzantı korunarak düzeltilemedi.")
                        }
                    }
                }
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        } else {
            val directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("İndirme klasörüne erişilemedi.")
            if (!directory.exists()) directory.mkdirs()
            val safeName = uniqueDownloadName(filename, directory)
            val target = File(directory, safeName)
            FileOutputStream(target).use { it.write(bytes) }
        }
    }
}