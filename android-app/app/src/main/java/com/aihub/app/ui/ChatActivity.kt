package com.aihub.app.ui

import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.databinding.ActivityChatBinding
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ChatActivity : AppCompatActivity() {
    private lateinit var binding: ActivityChatBinding
    private var zipBytes: ByteArray? = null
    private var zipName: String = ""

    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadZip(uri)
    }

    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) createZipFromFolder(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "VETA APK BUILDER"
        addMessage("VETA APK BUILDER'a hoş geldiniz. Android projenizin ZIP dosyasını seçip GitHub'da derleyebilir veya telefondaki bir klasörü ZIP dosyasına dönüştürüp İndirilenler'e kaydedebilirsiniz.", false)
        binding.btnAttach.setOnClickListener {
            zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
        }
        binding.btnSend.setOnClickListener { startBuild() }
        binding.btnZipFolder.setOnClickListener {
            folderPicker.launch(null)
        }
        binding.btnProject.setOnClickListener {
            startActivity(Intent(this, ProjectActivity::class.java))
        }
        binding.btnArchive.setOnClickListener {
            startActivity(Intent(this, ArchiveActivity::class.java))
        }
    }

    private fun createZipFromFolder(treeUri: Uri) {
        binding.btnZipFolder.isEnabled = false
        binding.btnAttach.isEnabled = false
        binding.btnSend.isEnabled = false
        binding.progressBar.visibility = View.VISIBLE
        addMessage("Klasör sıkıştırılıyor. İşlem bitince ZIP dosyası telefonun İndirilenler klasörüne kaydedilecek; GitHub'a otomatik gönderilmeyecek.", false)

        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val rootId = DocumentsContract.getTreeDocumentId(treeUri)
                    val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
                    val rootName = queryDisplayName(rootUri) ?: "Klasor"
                    val safeName = rootName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "Klasor" }
                    val filename = "$safeName.zip"
                    val outputUri = createDownloadUri(filename)
                    try {
                        val output = openDownloadOutput(outputUri)
                        output.use { raw ->
                            ZipOutputStream(raw.buffered()).use { zip ->
                                addFolderToZip(treeUri, rootId, "", zip)
                            }
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            contentResolver.update(outputUri, ContentValues().apply {
                                put(MediaStore.Downloads.IS_PENDING, 0)
                            }, null, null)
                        }
                        filename
                    } catch (e: Exception) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) contentResolver.delete(outputUri, null, null)
                        throw e
                    }
                }
                ArchiveStore.add(this@ChatActivity, "İşlem", "Klasör ZIP olarak oluşturuldu ve İndirilenler'e kaydedildi", result)
                addMessage("ZIP dosyası başarıyla oluşturuldu ve İndirilenler klasörüne kaydedildi: $result\nDosya GitHub'a gönderilmedi. İstersen daha sonra ZIP SEÇ düğmesiyle seçip derlemeye gönderebilirsin.", false)
            } catch (e: Exception) {
                addMessage("Klasör ZIP yapılamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}", false)
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.btnZipFolder.isEnabled = true
                binding.btnAttach.isEnabled = true
                binding.btnSend.isEnabled = zipBytes != null
            }
        }
    }

    private fun addFolderToZip(treeUri: Uri, parentId: String, relativePath: String, zip: ZipOutputStream) {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val childId = cursor.getString(idIndex)
                val childName = cursor.getString(nameIndex) ?: "dosya"
                val mime = cursor.getString(mimeIndex)
                val safeChild = childName.replace("/", "_").ifBlank { "dosya" }
                val childPath = if (relativePath.isEmpty()) safeChild else "$relativePath/$safeChild"
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    addFolderToZip(treeUri, childId, childPath, zip)
                } else {
                    val documentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    contentResolver.openInputStream(documentUri)?.use { input ->
                        zip.putNextEntry(ZipEntry(childPath))
                        input.copyTo(zip)
                        zip.closeEntry()
                    } ?: throw IllegalStateException("$childName okunamadı.")
                }
            }
        } ?: throw IllegalStateException("Klasör içeriği okunamadı.")
    }

    private fun queryDisplayName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0)
        }
        return null
    }

    private fun createDownloadUri(filename: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            return contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirilenler dosyası oluşturulamadı.")
        }
        val directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw IllegalStateException("Telefon depolama alanına erişilemiyor.")
        if (!directory.exists()) directory.mkdirs()
        val file = directory.resolve(filename)
        if (file.exists()) file.delete()
        return Uri.fromFile(file)
    }

    private fun openDownloadOutput(uri: Uri): java.io.OutputStream {
        val stream = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            contentResolver.openOutputStream(uri, "w")
        } else {
            java.io.FileOutputStream(uri.path!!)
        } ?: throw IllegalStateException("ZIP dosyası kaydedilemedi.")
        return stream
    }

    private fun loadZip(uri: Uri) {
        binding.btnAttach.isEnabled = false
        lifecycleScope.launch {
            try {
                val name = withContext(Dispatchers.IO) {
                    contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                        if (it.moveToFirst()) it.getString(0) else null
                    } ?: uri.lastPathSegment ?: "proje.zip"
                }
                if (!name.lowercase(Locale.ROOT).endsWith(".zip")) {
                    throw IllegalArgumentException("Yalnızca .zip proje dosyaları kabul edilir.")
                }
                val bytes = withContext(Dispatchers.IO) {
                    contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("ZIP dosyası okunamadı.")
                }
                if (bytes.isEmpty()) throw IllegalArgumentException("ZIP dosyası boş.")
                if (bytes.size > 25 * 1024 * 1024) {
                    throw IllegalArgumentException("ZIP dosyası en fazla 25 MB olabilir.")
                }
                zipName = name
                zipBytes = bytes
                withContext(Dispatchers.IO) {
                    ArchiveStore.saveFile(this@ChatActivity, "Yüklenen", name, bytes, "Projeye yüklenen ZIP dosyası")
                }
                binding.tvAttachments.text = "🗜  $name  •  " + String.format(Locale.getDefault(), "%.1f MB", bytes.size / 1024.0 / 1024.0)
                addMessage("Proje ZIP dosyası eklendi: $name\nDerlemeyi başlatmaya hazırsınız.", true)
                binding.btnSend.isEnabled = true
            } catch (e: Exception) {
                addMessage("ZIP eklenemedi: ${e.localizedMessage ?: "Dosya okunamadı."}", false)
            } finally {
                binding.btnAttach.isEnabled = true
            }
        }
    }

    private fun startBuild() {
        val bytes = zipBytes ?: run {
            addMessage("Önce bir Android proje ZIP dosyası seçin.", false)
            return
        }
        binding.btnSend.isEnabled = false
        binding.btnAttach.isEnabled = false
        binding.btnZipFolder.isEnabled = false
        binding.progressBar.visibility = View.VISIBLE
        ArchiveStore.add(this, "İşlem", "GitHub derlemesi başlatıldı", zipName)
        addMessage("Derleme isteği gönderildi: $zipName", true)
        addMessage("ZIP GitHub'a aktarılıyor. Derleme başlatıldığında sonucu burada takip edeceğim…", false)

        lifecycleScope.launch {
            try {
                val started = ApiClient.startApkBuild(zipName, bytes)
                if (!started.optBoolean("success", true)) {
                    throw IllegalStateException(started.optString("error").ifBlank { started.optString("answer", "GitHub derlemesi başlatılamadı.") })
                }
                val runId = started.optLong("buildRunId", 0L)
                if (started.optString("routing") != "project-build" || runId <= 0L) {
                    throw IllegalStateException(started.optString("answer").ifBlank { "GitHub derleme numarası alınamadı." })
                }
                addMessage("GitHub Actions derlemeyi başlattı. Derleme tamamlanana kadar bu ekranı açık tutabilirsiniz.", false)
                val completed = ApiClient.waitForApk(runId)
                val filename = completed.optString("filename").ifBlank { "VETA-proje.apk" }
                val data = completed.optString("data")
                if (!filename.endsWith(".apk", true) || data.isBlank()) {
                    throw IllegalStateException("GitHub çıktısında indirilebilir APK bulunamadı.")
                }
                val apkBytes = Base64.decode(data, Base64.DEFAULT)
                withContext(Dispatchers.IO) {
                    ArchiveStore.saveFile(this@ChatActivity, "Alınan", filename, apkBytes, "GitHub derlemesi başarılı; APK arşive kaydedildi")
                }
                ArchiveStore.add(this@ChatActivity, "İşlem", "Derleme başarıyla tamamlandı", filename)
                addMessage(completed.optString("answer").ifBlank { "Derleme tamamlandı." }, false)
                addApkDownload(filename, data)
                zipBytes = null
                zipName = ""
                binding.tvAttachments.text = "Henüz ZIP dosyası seçilmedi"
            } catch (e: Exception) {
                ArchiveStore.add(this@ChatActivity, "Hata", "Derleme başarısız: ${e.localizedMessage ?: "Bilinmeyen hata"}", zipName)
                addMessage("Derleme tamamlanamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}", false)
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.btnAttach.isEnabled = true
                binding.btnZipFolder.isEnabled = true
                binding.btnSend.isEnabled = zipBytes != null
            }
        }
    }

    private fun addApkDownload(filename: String, encoded: String) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(android.graphics.Color.rgb(235, 247, 235))
        }
        val title = TextView(this).apply {
            text = "✓  DERLEME BAŞARILI\n$filename"
            textSize = 15f
            setTextColor(android.graphics.Color.rgb(35, 92, 54))
        }
        card.addView(title)
        val download = MaterialButton(this).apply {
            text = "⬇  APK'YI İNDİR"
            isAllCaps = false
            setOnClickListener {
                isEnabled = false
                lifecycleScope.launch {
                    try {
                        val bytes = Base64.decode(encoded, Base64.DEFAULT)
                        val savedLocation = withContext(Dispatchers.IO) { saveApk(filename, bytes) }
                        ArchiveStore.add(this@ChatActivity, "İşlem", "APK indirilenler klasörüne kaydedildi", filename)
                        addMessage("APK kaydı doğrulandı. Konum: $savedLocation\nDosya boyutu: ${bytes.size} bayt", false)
                    } catch (e: Exception) {
                        addMessage("APK kaydedilemedi: ${e.localizedMessage ?: "Bilinmeyen hata"}", false)
                    } finally {
                        isEnabled = true
                    }
                }
            }
        }
        card.addView(download)
        addBubble(card, false)
    }

    private fun saveApk(filename: String, bytes: ByteArray): String {
        if (bytes.isEmpty()) throw IllegalStateException("APK dosyası boş.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirilenler alanında dosya kaydı açılamadı.")
            try {
                contentResolver.openOutputStream(uri, "w")?.use { output ->
                    output.write(bytes)
                    output.flush()
                } ?: throw IllegalStateException("APK verisi dosyaya yazılamadı.")
                val updated = contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null)
                if (updated <= 0) throw IllegalStateException("APK kaydı tamamlanamadı; dosya yayımlanamadı.")

                val projection = arrayOf(
                    MediaStore.MediaColumns.DISPLAY_NAME,
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    MediaStore.MediaColumns.SIZE
                )
                val verified = contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                    if (!cursor.moveToFirst()) null else {
                        val name = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME))
                        val path = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH))
                        val size = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE))
                        if (size != bytes.size.toLong()) null else "$path$name"
                    }
                }
                verified ?: throw IllegalStateException("Dosya İndirilenler'e yazıldı olarak doğrulanamadı. Lütfen yeniden deneyin.")
                return verified
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        } else {
            val directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("İndirme klasörüne erişilemiyor.")
            if (!directory.exists() && !directory.mkdirs()) {
                throw IllegalStateException("İndirme klasörü oluşturulamadı.")
            }
            val file = directory.resolve(filename)
            file.writeBytes(bytes)
            if (!file.exists() || file.length() != bytes.size.toLong()) {
                throw IllegalStateException("APK dosyasının kaydı doğrulanamadı.")
            }
            return file.absolutePath
        }
    }

    private fun addMessage(message: String, isUser: Boolean) {
        val view = TextView(this).apply {
            text = message
            textSize = 15f
            setTextColor(android.graphics.Color.rgb(35, 48, 67))
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setBackgroundColor(if (isUser) android.graphics.Color.rgb(225, 237, 255) else android.graphics.Color.WHITE)
            maxWidth = (resources.displayMetrics.widthPixels * 0.86f).toInt()
        }
        addBubble(view, isUser)
    }

    private fun addBubble(view: View, isUser: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(dp(3), dp(5), dp(3), dp(5))
        }
        row.addView(view)
        binding.chatContainer.addView(row)
        binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
