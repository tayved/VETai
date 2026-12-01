package com.aihub.app.ui

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class ChatActivity : AppCompatActivity() {
    private lateinit var binding: ActivityChatBinding
    private var zipBytes: ByteArray? = null
    private var zipName: String = ""

    private val zipPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) loadZip(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "VETA APK BUILDER"
        addMessage("VETA APK BUILDER'a hoş geldiniz. Android projenizin ZIP dosyasını seçin ve derlemeyi başlatın. Derleme tamamlandığında APK burada indirilebilir olarak görünecek.", false)
        binding.btnAttach.setOnClickListener {
            zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
        }
        binding.btnSend.setOnClickListener { startBuild() }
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
        binding.progressBar.visibility = View.VISIBLE
        addMessage("Derleme isteği gönderildi: $zipName", true)
        addMessage("ZIP GitHub'a aktarılıyor. Derleme başlatıldığında sonucu burada takip edeceğim…", false)

        lifecycleScope.launch {
            try {
                val attachments = JSONArray().put(JSONObject().apply {
                    put("name", zipName)
                    put("mimeType", "application/zip")
                    put("size", bytes.size)
                    put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                })
                val started = ApiClient.chat("APK olarak derle", "auto", JSONArray(), attachments)
                if (!started.optBoolean("success", true)) {
                    throw IllegalStateException(started.optString("error").ifBlank { started.optString("answer", "GitHub derlemesi başlatılamadı.") })
                }
                val runId = started.optLong("buildRunId", 0L)
                if (started.optString("routing") != "project-build" || runId <= 0L) {
                    throw IllegalStateException(started.optString("answer").ifBlank { "GitHub derleme numarası alınamadı." })
                }
                addMessage("GitHub Actions derlemeyi başlattı. Derleme tamamlanana kadar bu ekranı açık tutabilirsiniz.", false)
                val completed = ApiClient.waitForBuild(runId, "apk")
                addMessage(completed.optString("answer").ifBlank { "Derleme tamamlandı." }, false)
                val files = completed.optJSONArray("files")
                    ?: throw IllegalStateException("Derleme başarılı görünüyor ancak APK dosyası alınamadı.")
                var apkShown = false
                for (i in 0 until files.length()) {
                    val item = files.optJSONObject(i) ?: continue
                    val filename = item.optString("filename").ifBlank { "VETA-proje.apk" }
                    val data = item.optString("data")
                    if (filename.lowercase(Locale.ROOT).endsWith(".apk") && data.isNotBlank()) {
                        addApkDownload(filename, data)
                        apkShown = true
                    }
                }
                if (!apkShown) throw IllegalStateException("GitHub çıktısında indirilebilir APK bulunamadı.")
                zipBytes = null
                zipName = ""
                binding.tvAttachments.text = "Henüz ZIP dosyası seçilmedi"
            } catch (e: Exception) {
                addMessage("Derleme tamamlanamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}", false)
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.btnAttach.isEnabled = true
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
                        withContext(Dispatchers.IO) { saveApk(filename, bytes) }
                        addMessage("APK telefonunuzun İndirilenler klasörüne kaydedildi: $filename", false)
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

    private fun saveApk(filename: String, bytes: ByteArray) {
        if (bytes.isEmpty()) throw IllegalStateException("APK dosyası boş.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("İndirme dosyası oluşturulamadı.")
            try {
                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: throw IllegalStateException("APK kaydedilemedi.")
                contentResolver.update(uri, ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }, null, null)
            } catch (e: Exception) {
                contentResolver.delete(uri, null, null)
                throw e
            }
        } else {
            val directory = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                ?: throw IllegalStateException("İndirme klasörüne erişilemiyor.")
            if (!directory.exists()) directory.mkdirs()
            directory.resolve(filename).writeBytes(bytes)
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
