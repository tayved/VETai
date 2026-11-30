package com.aihub.app.ui

import android.Manifest
import android.content.Intent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.MotionEvent
import android.widget.TextView
import android.widget.ImageView
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import android.content.pm.PackageManager
import android.os.Bundle
import android.net.Uri
import android.util.Base64
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.CheckBox
import android.text.InputType
import androidx.appcompat.app.AlertDialog
import com.aihub.app.ApiConfigStore
import com.aihub.app.ApiProfile
import com.aihub.app.TokenBudget
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager as AndroidPackageManager
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.reminders.ReminderStore
import com.aihub.app.archive.ArchiveStore
import com.aihub.app.ui.ArchiveActivity
import android.Manifest.permission.POST_NOTIFICATIONS
import com.aihub.app.databinding.ActivityChatBinding
import kotlinx.coroutines.launch
import java.util.Locale

class ChatActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var binding: ActivityChatBinding
    private val conversation = mutableListOf<Pair<String, String>>()
    private val chatHistory = StringBuilder()
    private var textToSpeech: TextToSpeech? = null
    private var speechActive = false
    private var lastAnswer = ""
    private var selectedAttachments = JSONArray()
    private val attachmentNames = mutableListOf<String>()
    private val alarmMusicPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                } ?: "alarm_muzigi"
                val mime = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()
                val originalExtension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                val extension = originalExtension.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
                    ?: when (mime) {
                        "audio/mpeg" -> "mp3"
                        "audio/mp4", "audio/x-m4a" -> "m4a"
                        "audio/aac" -> "aac"
                        "audio/wav", "audio/x-wav" -> "wav"
                        "audio/ogg" -> "ogg"
                        "audio/flac" -> "flac"
                        else -> throw IllegalStateException("Ses dosyasının biçimi belirlenemedi. MP3, M4A, WAV veya OGG seç.")
                    }
                val target = File(filesDir, "vt_ai_alarm_music.$extension")
                val input = contentResolver.openInputStream(uri)
                    ?: throw IllegalStateException("Müzik dosyası okunamadı.")
                input.use { source ->
                    FileOutputStream(target).use { output -> source.copyTo(output) }
                }
                if (!target.exists() || target.length() < 128L) {
                    target.delete()
                    throw IllegalStateException("Müzik dosyası eksik veya boş kopyalandı.")
                }
                filesDir.listFiles()?.filter { it.name.startsWith("vt_ai_alarm_music.") && it != target }?.forEach { it.delete() }
                ReminderStore.setMusicUri(this, Uri.fromFile(target).toString())
                appendToChat("🎵 Alarm müziği kaydedildi: $name\\nDosya uygulama içine kopyalandı (.$extension). Alarm artık bu yerel kopyayı kullanacak.\\n\\n")
            } catch (e: Exception) {
                appendToChat("Müzik kaydedilemedi: ${e.localizedMessage ?: "Dosyaya erişilemiyor"}\\n\\n")
            }
        }
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) attachFiles(uris) }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        requestInitialMicrophonePermission()
        if (!granted) appendToChat("Bildirim izni verilmedi. Hatırlatıcı bildirimleri için Android ayarlarından izin verebilirsin.\\n\\n")
    }
    private val initialMicPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) appendToChat("Mikrofon izni verilmedi. Sesli komut özelliğini kullanmak istersen daha sonra mikrofon düğmesine dokunabilirsin.\\n\\n")
    }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceInput() else appendToChat("Mikrofon izni verilmedi.\n\n")
    }
    private val speechInputLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        binding.btnVoice.text = "🎙 Konuş"
        if (result.resultCode == RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull().orEmpty()
            if (spoken.isNotBlank()) { binding.etMessage.setText(spoken); sendMessage() }
            else appendToChat("Konuşmanız anlaşılamadı. Lütfen tekrar deneyin.\n\n")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "VETA AI ASISTAN"
        textToSpeech = TextToSpeech(this, this)
        ReminderStore.restore(this)
        appendToChat("VETA AI ASISTAN'a hoş geldiniz!\nSorunuzu yazabilir veya mikrofonla söyleyebilirsiniz. Asistanın adını Ayarlar bölümünden istediğiniz zaman belirleyebilirsiniz. İnternet araması için 'İnternette ara: ...' deyin.\n\n")
        binding.btnSend.setOnClickListener { sendMessage() }
        binding.btnApiSettings.setOnClickListener { showSettingsMenu() }
        binding.btnAttach.setOnClickListener { filePicker.launch(arrayOf("*/*")) }
        findViewById<View>(com.aihub.app.R.id.btnFileTools).setOnClickListener {
            startActivity(Intent(this, FileActivity::class.java))
        }
        findViewById<View>(com.aihub.app.R.id.btnMediaLibrary).setOnClickListener {
            startActivity(Intent(this, MediaLibraryActivity::class.java))
        }
        findViewById<View>(com.aihub.app.R.id.btnAlarmMusic).setOnClickListener { showAlarmSettings() }
        findViewById<View>(com.aihub.app.R.id.btnArchive).setOnClickListener { startActivity(Intent(this, ArchiveActivity::class.java)) }
        findViewById<View>(com.aihub.app.R.id.btnExit).setOnClickListener { finish() }
        binding.btnVoice.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceInput()
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        binding.btnSpeak.setOnClickListener {
            if (speechActive || textToSpeech?.isSpeaking == true) {
                textToSpeech?.stop()
                speechActive = false
                binding.btnSpeak.text = "🔊 Mesajı sesli oku"
            } else if (lastAnswer.isNotBlank()) {
                speechActive = true
                binding.btnSpeak.text = "⏹ Sesli okumayı durdur"
                val result = textToSpeech?.speak(lastAnswer, TextToSpeech.QUEUE_FLUSH, null, "vt-ai-answer")
                if (result == TextToSpeech.ERROR) {
                    speechActive = false
                    binding.btnSpeak.text = "🔊 Mesajı sesli oku"
                    appendToChat("Sesli okuma başlatılamadı.\n\n")
                }
            } else {
                appendToChat("Henüz dinlenecek bir yanıt yok.\n\n")
            }
        }
        requestInitialPermissions()
        if (intent.getBooleanExtra("open_alarm_settings", false)) binding.root.post { showAlarmSettings() }
        binding.etMessage.setOnEditorActionListener { _, actionId, event ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_UP)) {
                sendMessage(); true
            } else false
        }
    }

    private fun requestInitialPermissions() {
        val prefs = getSharedPreferences("vt_ai_setup", MODE_PRIVATE)
        if (prefs.getBoolean("initial_permissions_requested", false)) return
        prefs.edit().putBoolean("initial_permissions_requested", true).apply()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(POST_NOTIFICATIONS)
        } else {
            requestInitialMicrophonePermission()
        }
    }

    private fun requestInitialMicrophonePermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            initialMicPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            textToSpeech?.language = Locale("tr", "TR")
            textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    runOnUiThread {
                        speechActive = true
                        binding.btnSpeak.text = "⏹ Sesli okumayı durdur"
                    }
                }
                override fun onDone(utteranceId: String?) {
                    runOnUiThread {
                        speechActive = false
                        binding.btnSpeak.text = "🔊 Mesajı sesli oku"
                    }
                }
                override fun onError(utteranceId: String?) {
                    runOnUiThread {
                        speechActive = false
                        binding.btnSpeak.text = "🔊 Mesajı sesli oku"
                    }
                }
            })
        }
    }

    private fun startVoiceInput() {
        try {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
                val assistantName = getAssistantName()
                putExtra(RecognizerIntent.EXTRA_PROMPT, if (assistantName.isBlank()) "VETA AI ASISTAN asistanına söyleyin" else assistantName + " asistanına söyleyin")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            binding.btnVoice.text = "Dinleme açılıyor…"
            speechInputLauncher.launch(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            binding.btnVoice.text = "🎙 Konuş"
            appendToChat("Bu cihazda konuşma tanıma uygulaması bulunamadı. Google uygulamasını veya Speech Services by Google uygulamasını yükleyip güncelleyin.\n\n")
        } catch (e: Exception) {
            binding.btnVoice.text = "🎙 Konuş"
            appendToChat("Sesli komut başlatılamadı: " + (e.localizedMessage ?: "Bilinmeyen hata") + ". Mikrofon iznini kontrol edin.\n\n")
        }
    }

    private fun sendMessage() {
        val rawMessage = binding.etMessage.text?.toString()?.trim().orEmpty()
        val assistantName = getAssistantName()
        val addressedMessage = if (assistantName.isNotBlank()) {
            val prefix = Regex("^\\s*(?:hey\\s+)?" + Regex.escape(assistantName) + "(?:[,.:!?]\\s*|\\s+)", RegexOption.IGNORE_CASE)
            rawMessage.replaceFirst(prefix, "").trim()
        } else rawMessage
        if (assistantName.isNotBlank() && rawMessage.equals(assistantName, ignoreCase = true)) {
            binding.etMessage.text?.clear()
            addChatBubble(rawMessage, true)
            val greeting = assistantName + " burada, nasıl yardımcı olabilirim?"
            addChatBubble(greeting, false)
            lastAnswer = greeting
            return
        }
        val userMessage = addressedMessage.ifBlank { rawMessage }
        if ((userMessage.isEmpty() && selectedAttachments.length() == 0) || !binding.btnSend.isEnabled) return
        val outgoingAttachments = JSONArray(selectedAttachments.toString())
        val attachmentLabel = if (attachmentNames.isEmpty()) "" else "\nEklenen dosyalar:\n" + attachmentNames.joinToString("\n") { fileTypeIcon(it) + "  " + it }
        addChatBubble(userMessage + attachmentLabel, true)
        selectedAttachments = JSONArray()
        attachmentNames.clear()
        binding.tvAttachments.text = "Dosya seçilmedi"
        binding.etMessage.text?.clear()
        if (outgoingAttachments.length() == 0 && handleReminderCommand(userMessage)) {
            conversation.add("user" to userMessage)
            return
        }
        binding.btnSend.isEnabled = false
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val context = conversation.takeLast(8).joinToString("\n") { (role, text) ->
                    (if (role == "assistant") "VT AI" else "Kullanıcı") + ": " + text
                }
                val prompt = if (context.isBlank()) userMessage else "Önceki konuşma:\n$context\n\nYeni kullanıcı mesajı: $userMessage"
                val webQuery = extractWebQuery(userMessage)
                val buildTarget = when {
                    Regex("(?i)\\\\b(apk)\\\\b").containsMatchIn(userMessage) && Regex("(?i)(derle|oluştur|build)").containsMatchIn(userMessage) -> "apk"
                    Regex("(?i)\\\\b(exe)\\\\b").containsMatchIn(userMessage) && Regex("(?i)(derle|oluştur|build)").containsMatchIn(userMessage) -> "exe"
                    else -> null
                }
                val buildUrl = Regex("https://[^\\\\s]+?\\\\.zip(?:\\\\?[^\\\\s]*)?", RegexOption.IGNORE_CASE).find(userMessage)?.value
                val mediaEdit = detectMediaEdit(userMessage, outgoingAttachments)
                val imageRequest = detectImageRequest(userMessage, outgoingAttachments)
                var result = if (buildTarget != null && buildUrl != null && outgoingAttachments.length() == 0)
                    ApiClient.buildProject(buildUrl, buildTarget)
                    else if (buildTarget != null && outgoingAttachments.length() > 0)
                    ApiClient.chat(prompt, "auto", ApiConfigStore.toJson(this@ChatActivity), outgoingAttachments)
                    else if (webQuery != null) ApiClient.searchAndSummarize(webQuery)
                    else if (imageRequest != null) ApiClient.generateImage(imageRequest)
                    else if (mediaEdit != null) {
                        val item = outgoingAttachments.optJSONObject(0)!!
                        ApiClient.processMediaAttachment(
                            item.optString("name"), item.optString("mimeType"), item.optString("data"),
                            mediaEdit.first, mediaEdit.second
                        )
                    } else ApiClient.chat(prompt, "auto", ApiConfigStore.toJson(this@ChatActivity), outgoingAttachments)
                if (result.optString("routing") == "project-build") {
                    val runId = result.optLong("buildRunId", 0L)
                    if (runId > 0L) {
                        addChatBubble("VT AI — DERLEME BAŞLATILDI\nProjen GitHub üzerinde derleniyor. İşlem tamamlandığında APK/EXE dosyasını otomatik olarak buraya ekleyeceğim.", false)
                        result = ApiClient.waitForBuild(runId, buildTarget ?: "apk")
                    }
                }
                val answer = result.optString("answer").ifBlank { "Yanıt alınamadı." }
                val outputFiles = result.optJSONArray("files")
                lastAnswer = answer
                val provider = when { webQuery != null -> "İNTERNET ARAMASI"; imageRequest != null -> "GÖRSEL ÜRETİMİ"; else -> result.optString("provider", "otomatik") }
                val usage = result.optJSONObject("usage")
                if (usage != null && usage.optBoolean("measured", false)) {
                    ApiConfigStore.addUsage(
                        this@ChatActivity,
                        if (provider.equals("claude", true)) "openrouter" else provider,
                        usage.optLong("promptTokens", 0L),
                        usage.optLong("completionTokens", 0L),
                        usage.optLong("totalTokens", 0L)
                    )
                }
                val model = result.optString("model", "")
                val reason = result.optString("routingReason", "")
                conversation.add("user" to userMessage); conversation.add("assistant" to answer)
                val info = buildString {
                    append("VT AI — "); append(provider.uppercase())
                    if (model.isNotBlank()) append(" / ").append(model)
                    if (reason.isNotBlank()) append("\nSeçim nedeni: ").append(reason)
                }
                if (outputFiles != null && outputFiles.length() > 0) {
                    addChatBubble(if (imageRequest != null) "VT AI — GÖRSEL OLUŞTURULDU\n$answer" else "VT AI — DOSYA İŞLEMİ TAMAMLANDI\n$answer", false)
                    var downloadableCount = 0
                    for (i in 0 until outputFiles.length()) {
                        val item = outputFiles.optJSONObject(i) ?: continue
                        val filename = item.optString("filename").ifBlank { item.optString("name", "VT-AI-dosyasi") }
                        val mimeType = item.optString("mimeType").ifBlank { "application/octet-stream" }
                        val encoded = item.optString("data").ifBlank {
                            item.optString("base64").ifBlank { item.optString("content") }
                        }
                        if (encoded.isNotBlank()) {
                            if (mimeType.startsWith("image/")) appendGeneratedImage(filename, mimeType, encoded)
                            else appendDownloadCard(filename, mimeType, encoded)
                            downloadableCount++
                        } else {
                            val responseFields = item.keys().asSequence().joinToString(", ").ifBlank { "(alan yok)" }
                            val dataDiagnostics = listOf("data", "base64", "content", "fileData", "base64Data").joinToString(" | ") { key ->
                                val value = item.opt(key)
                                "$key=" + when (value) {
                                    is String -> "metin(${value.length} karakter)"
                                    null, JSONObject.NULL -> "yok"
                                    else -> value.javaClass.simpleName
                                }
                            }
                            addChatBubble(
                                "Dosya verisi alınamadı: $filename\n" +
                                "Sunucu alanları: $responseFields\n" +
                                "Veri alanları: $dataDiagnostics\n" +
                                "Yönlendirme: ${result.optString("routing", "bilinmiyor")}",
                                false
                            )
                        }
                    }
                    if (downloadableCount == 0) addChatBubble("İndirme bağlantısı oluşturulamadı; dosya verisi eksik.", false)
                    appendToChat("\n")
                } else {
                    addChatBubble("$info\n$answer", false)
                    if (result.optString("routing") == "code-fix-preview") {
                        val fixPlan = result.optJSONObject("fixPlan")
                        if (fixPlan != null && (fixPlan.optJSONArray("changes")?.length() ?: 0) > 0) {
                            showCodeFixApproval(outgoingAttachments, fixPlan)
                        }
                    }
                    val sources = result.optJSONArray("sources")
                    if (sources != null && sources.length() > 0) {
                        appendToChat("\nKaynaklar:\n")
                        for (i in 0 until sources.length()) {
                            val item = sources.optJSONObject(i) ?: continue
                            appendToChat("• ${item.optString("title")} — ${item.optString("url")}\n")
                        }
                    }
                    appendToChat("\n")
                }
            } catch (e: Exception) {
                appendToChat("Bağlantı/arama hatası: ${e.message ?: "Bilinmeyen hata"}\n\n")
            } finally {
                binding.btnSend.isEnabled = true
                binding.progressBar.visibility = View.GONE
            }
        }
    }




    private fun showCodeFixApproval(attachments: JSONArray, fixPlan: JSONObject) {
        val changes = fixPlan.optJSONArray("changes") ?: JSONArray()
        val summary = buildString {
            append(fixPlan.optString("summary", "Kod düzeltmeleri hazırlandı."))
            append("\\n\\nDeğiştirilecek dosyalar:")
            for (i in 0 until changes.length()) {
                val item = changes.optJSONObject(i) ?: continue
                append("\\n• ").append(item.optString("path"))
                val reason = item.optString("reason")
                if (reason.isNotBlank()) append(" — ").append(reason)
            }
            append("\\n\\nOrijinal dosyalar korunacak. Onay verirsen düzeltilmiş proje ayrı bir ZIP olarak oluşturulacak.")
        }
        AlertDialog.Builder(this)
            .setTitle("Düzeltmeleri uygulayalım mı?")
            .setMessage(summary)
            .setNegativeButton("İptal", null)
            .setPositiveButton("Onayla ve ZIP oluştur") { _, _ ->
                binding.btnSend.isEnabled = false
                binding.progressBar.visibility = View.VISIBLE
                lifecycleScope.launch {
                    try {
                        val result = ApiClient.applyCodeFixes(attachments, fixPlan)
                        addChatBubble("VT AI — DÜZELTİLMİŞ PROJE HAZIR\\n" + result.optString("answer"), false)
                        val files = result.optJSONArray("files") ?: JSONArray()
                        for (i in 0 until files.length()) {
                            val file = files.optJSONObject(i) ?: continue
                            val filename = file.optString("filename", "VT-AI-duzeltilmis-proje.zip")
                            val mime = file.optString("mimeType", "application/zip")
                            val data = file.optString("data")
                            if (data.isNotBlank()) appendDownloadCard(filename, mime, data)
                        }
                    } catch (e: Exception) {
                        appendToChat("Kod düzeltmeleri uygulanamadı: ${e.localizedMessage ?: "Bilinmeyen hata"}\\n\\n")
                    } finally {
                        binding.btnSend.isEnabled = true
                        binding.progressBar.visibility = View.GONE
                    }
                }
            }
            .show()
    }

    fun openAlarmSettingsFromSettings() { showAlarmSettings() }

    private fun showAlarmSettings() {
        val options = arrayOf("Müzik seç", "Alarm ses seviyesini ayarla", "Hatırlatmaları yönet")
        AlertDialog.Builder(this)
            .setTitle("Alarm ayarları")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> alarmMusicPicker.launch(arrayOf("audio/*"))
                    1 -> showAlarmVolumeDialog()
                    2 -> showRemindersDialog()
                }
            }
            .show()
    }

    private fun showRemindersDialog() {
        val items = ReminderStore.getAll(this)
        if (items.length() == 0) {
            appendToChat("Şu anda kayıtlı bir hatırlatma yok. Yeni bir hatırlatma kurmak için örneğin '30 dakika sonra ilacımı hatırlat' yazabilirsin.\\n\\n")
            return
        }
        val formatter = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))
        val labels = Array(items.length()) { index ->
            val item = items.optJSONObject(index) ?: JSONObject()
            val at = item.optLong("at")
            val whenText = if (at > 0L) formatter.format(java.util.Date(at)) else "Tarih bilinmiyor"
            "${index + 1}. $whenText\\n${item.optString("message", "Hatırlatma")}"
        }
        AlertDialog.Builder(this)
            .setTitle("Kayıtlı hatırlatmalar")
            .setItems(labels) { _, which ->
                val selected = items.optJSONObject(which) ?: return@setItems
                val id = selected.optInt("id")
                val message = selected.optString("message", "Hatırlatma")
                AlertDialog.Builder(this)
                    .setTitle("Hatırlatmayı sil")
                    .setMessage("“$message” hatırlatması iptal edilsin mi?")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("İptal et") { _, _ ->
                        ReminderStore.remove(this, id)
                        appendToChat("Hatırlatma iptal edildi: $message\\n\\n")
                    }
                    .show()
            }
            .setPositiveButton("Tümünü iptal et") { _, _ ->
                val count = ReminderStore.removeAll(this)
                appendToChat("$count hatırlatma iptal edildi.\\n\\n")
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun showAlarmVolumeDialog() {
        val pad = (20 * resources.displayMetrics.density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val label = TextView(this).apply {
            textSize = 16f
            gravity = Gravity.CENTER
        }
        val slider = android.widget.SeekBar(this).apply {
            max = 100
            progress = ReminderStore.getVolume(this@ChatActivity)
        }
        fun updateLabel(value: Int) { label.text = "Ses seviyesi: %$value" }
        updateLabel(slider.progress)
        slider.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) { updateLabel(progress) }
            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
        })
        layout.addView(label)
        layout.addView(slider)
        AlertDialog.Builder(this)
            .setTitle("Alarm ses seviyesi")
            .setView(layout)
            .setPositiveButton("Kaydet") { _, _ ->
                ReminderStore.setVolume(this, slider.progress)
                appendToChat("Alarm ses seviyesi %${slider.progress} olarak kaydedildi.\\n\\n")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun handleReminderCommand(message: String): Boolean {
        val normalized = message.lowercase(Locale("tr", "TR"))
        if (listOf("hatırlatmalarımı göster", "hatırlatıcılarımı göster", "hatırlatma listesi", "hatırlatmalarım").any { normalized.contains(it) }) {
            showRemindersDialog()
            return true
        }
        if (listOf("tüm hatırlatmaları iptal et", "bütün hatırlatmaları sil", "hatırlatmaları temizle", "tüm alarmları iptal et").any { normalized.contains(it) }) {
            val count = ReminderStore.removeAll(this)
            appendToChat("$count hatırlatma iptal edildi.\\n\\n")
            return true
        }
        // Alarm/hatırlatma komutlarını Gemini'ye göndermeden önce yerel olarak yakala.
        val hasReminderIntent = normalized.contains("hatırlat") ||
            normalized.contains("hatırlatıcı") ||
            normalized.contains("uyar") ||
            (normalized.contains("alarm") && listOf("kur", "başlat", "çal", "çaldır", "oluştur", "ayarla").any { normalized.contains(it) })
        if (!hasReminderIntent) return false

        val now = System.currentTimeMillis()
        val numberWords = mapOf("bir" to 1L, "iki" to 2L, "üç" to 3L, "uc" to 3L, "dört" to 4L, "dort" to 4L, "beş" to 5L, "bes" to 5L, "altı" to 6L, "alti" to 6L, "yedi" to 7L, "sekiz" to 8L, "dokuz" to 9L, "on" to 10L, "yarım" to 30L, "yarim" to 30L)
        val relative = Regex("""(\d+|bir|iki|üç|uc|dört|dort|beş|bes|altı|alti|yedi|sekiz|dokuz|on|yarım|yarim)\s*(dakika|dk|saat)\s+sonra""").find(normalized)
        val triggerAt = if (relative != null) {
            val amount = relative.groupValues[1].toLongOrNull() ?: numberWords[relative.groupValues[1]] ?: return false
            val multiplier = if (relative.groupValues[2] == "saat") 60L * 60L * 1000L else 60L * 1000L
            now + amount * multiplier
        } else {
            val clock = Regex("""(?:saat\s*)?(\d{1,2})[:.](\d{2})""").find(normalized)
                ?: Regex("""saat\s+(\d{1,2})(?!\d)""").find(normalized)
                ?: return false
            val hour = clock.groupValues[1].toIntOrNull() ?: return false
            val minute = clock.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
            if (hour !in 0..23 || minute !in 0..59) return false
            val calendar = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, hour)
                set(java.util.Calendar.MINUTE, minute)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
                if (normalized.contains("yarın")) add(java.util.Calendar.DAY_OF_YEAR, 1)
                else if (timeInMillis <= now) add(java.util.Calendar.DAY_OF_YEAR, 1)
            }
            calendar.timeInMillis
        }
        if (triggerAt <= now) return false

        var reminderText = message
            .replace(Regex("""(?i)(?:\d+|bir|iki|üç|uc|dört|dort|beş|bes|altı|alti|yedi|sekiz|dokuz|on|yarım|yarim)\s*(dakika|dk|saat)\s+sonra"""), "")
            .replace(Regex("""(?i)(?:yarın|bugün)?\s*(?:saat\s*)?\d{1,2}(?:[:.]\d{2})?"""), "")
            .replace(Regex("""(?i)(bana|beni|lütfen|sesli|alarm\w*|kur|başlat\w*|çalar|çal|çaldır\w*|hatırlat\w*|uyar\w*|et|eder misin|eder misiniz)"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '.', ',', '!', '?')
        if (reminderText.isBlank()) reminderText = "Hatırlatma zamanı."
        ReminderStore.add(this, triggerAt, reminderText)
        val time = java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR")).format(java.util.Date(triggerAt))
        addChatBubble("⏰ Hatırlatma kuruldu.\n$time\n$reminderText", false)
        return true
    }

    private fun detectImageRequest(message: String, attachments: JSONArray): String? {
        if (attachments.length() > 0) return null
        val m = message.trim().lowercase(Locale("tr", "TR"))
        val intent = Regex("""(?:resm\w*|görsel\w*|fotoğraf\w*|illüstrasyon|çizim).{0,35}(?:oluştur|üret|hazırla|çiz|yap)|(?:oluştur|üret|hazırla|çiz|yap).{0,35}(?:resm\w*|görsel\w*|fotoğraf\w*|illüstrasyon|çizim)|^çiz\s+""")
        if (!intent.containsMatchIn(m)) return null
        return message.trim()
    }

    private fun appendGeneratedImage(filename: String, mimeType: String, base64: String) {
        try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("Görsel önizlemesi açılamadı.")
            val image = ImageView(this).apply {
                setImageBitmap(bitmap)
                adjustViewBounds = true
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(6), dp(6), dp(6), dp(6))
                background = bubbleBackground(false)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.START
                setPadding(dp(3), dp(5), dp(3), dp(5))
                addView(image, LinearLayout.LayoutParams(
                    (resources.displayMetrics.widthPixels * 0.82f).toInt(),
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            }
            binding.chatContainer.addView(row)
            chatHistory.append("VT AI: [Oluşturulan görsel: ").append(filename).append("]\n")
            appendDownloadCard(filename, mimeType, base64)
        } catch (e: Exception) {
            appendToChat("Görsel önizlemesi gösterilemedi: ${e.localizedMessage ?: "Bilinmeyen hata"}")
            appendDownloadCard(filename, mimeType, base64)
        }
        binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun attachFiles(uris: List<Uri>) {
        lifecycleScope.launch {
            try {
                var totalBytes = 0L
                for (uri in uris) {
                    if (attachmentNames.size >= 10) throw IllegalStateException("En fazla 10 dosya ekleyebilirsiniz.")
                    val name = queryFileName(uri) ?: "dosya"
                    val mime = contentResolver.getType(uri) ?: "application/octet-stream"
                    val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("$name okunamadı.")
                    totalBytes += bytes.size
                    if (bytes.size > 15 * 1024 * 1024 || totalBytes > 30 * 1024 * 1024)
                        throw IllegalStateException("Dosya sınırı aşıldı. Her dosya en fazla 15 MB, toplam 30 MB olabilir.")
                    selectedAttachments.put(JSONObject().apply {
                        put("name", name); put("mimeType", mime); put("size", bytes.size)
                        put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                    })
                    attachmentNames.add(name)
                }
                binding.tvAttachments.text = "Eklenen dosyalar (${attachmentNames.size}):\n" + attachmentNames.joinToString("\n") { fileTypeIcon(it) + "  " + it }
            } catch (e: Exception) {
                appendToChat("Dosya eklenemedi: ${e.message}\n\n")
            }
        }
    }

    private fun fileTypeIcon(filename: String): String {
        val ext = filename.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "pdf" -> "📕"
            "doc", "docx", "odt", "rtf" -> "📘"
            "xls", "xlsx", "ods" -> "📗"
            "ppt", "pptx", "odp" -> "📙"
            "txt", "md", "log" -> "📄"
            "jpg", "jpeg", "png", "gif", "webp", "bmp", "tif", "tiff", "svg", "heic" -> "🖼️"
            "mp3", "wav", "m4a", "aac", "ogg", "flac", "wma" -> "🎵"
            "mp4", "mov", "webm", "avi", "mkv", "mpeg", "mpg", "3gp" -> "🎬"
            "zip", "rar", "7z", "tar", "gz" -> "🗜️"
            "apk", "aab", "exe", "msi", "dmg" -> "📦"
            "kt", "java", "py", "js", "ts", "html", "css", "json", "xml", "sql", "sh" -> "💻"
            "csv" -> "📊"
            else -> "📎"
        }
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return uri.lastPathSegment
    }

    private fun showApiManager() {
        lifecycleScope.launch {
            val profiles = ApiConfigStore.get(this@ChatActivity)
            var serverProviders = emptyList<String>()
            var serverError: String? = null
            try {
                val health = JSONObject(ApiClient.get("/health"))
                val configured = health.optJSONArray("configuredProviders")
                if (configured != null) serverProviders = (0 until configured.length()).map { configured.optString(it) }
            } catch (e: Exception) { serverError = e.localizedMessage ?: "Sunucu durumu alınamadı" }

            val budgets = ApiConfigStore.getBudgets(this@ChatActivity)
            val labels = mutableListOf<String>()
            if (serverProviders.isNotEmpty()) {
                labels += serverProviders.map { provider ->
                    val budget = budgets.firstOrNull { it.provider.equals(provider, true) }
                    val remaining = budget?.let { (it.tokenLimit - it.tokensUsed).coerceAtLeast(0L) }
                    "✓ " + provider.uppercase() + if (budget != null && budget.tokenLimit > 0L)
                        "\\nKalan: ${remaining} / ${budget.tokenLimit} • Harcanan: ${budget.tokensUsed}"
                    else "\\nToken bütçesini görüntüle / tanımla"
                }
            } else if (serverError != null) labels += "Sunucu durumu alınamadı: " + serverError
            else labels += "Sunucuda kayıtlı API bulunamadı."
            if (profiles.isNotEmpty()) {
                labels += "— BU CİHAZDAKİ ÖZEL API PROFİLLERİ —"
                labels += profiles.map { val remaining = if (it.tokenLimit > 0L) (it.tokenLimit - it.tokensUsed).coerceAtLeast(0L) else -1L; (if (it.enabled) "● " else "○ ") + it.name + " — " + it.model + if (it.tokenLimit > 0L) "\\nKalan: ${remaining} / ${it.tokenLimit} token" else "\\nToken limiti tanımlanmadı" }
            } else labels += "Bu cihazda özel API profili yok."

            val serverCount = if (serverProviders.isNotEmpty()) serverProviders.size else 1
            AlertDialog.Builder(this@ChatActivity)
                .setTitle("API Yönetimi • Token bütçeleri")
                .setItems(labels.toTypedArray()) { _, which ->
                    if (which in serverProviders.indices) {
                        editServerTokenBudget(serverProviders[which])
                    } else {
                        val localIndex = which - serverCount - 1
                        if (profiles.isNotEmpty() && localIndex in profiles.indices) showApiDetails(profiles[localIndex])
                    }
                }
                .setPositiveButton("＋ Yeni API ekle") { _, _ -> editApiProfile(null) }
                .setNeutralButton("Asistanın Adı") { _, _ -> editAssistantName() }
                .setNegativeButton("Kapat", null)
                .show()
        }
    }

    private fun showSettingsMenu() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun getAssistantName(): String =
        getSharedPreferences("vt_ai_identity", MODE_PRIVATE).getString("assistant_name", "").orEmpty().trim()

    private fun editAssistantName() {
        val input = EditText(this).apply {
            hint = "Örnek: Veta"
            setText(getAssistantName())
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        AlertDialog.Builder(this)
            .setTitle("Asistanın Adı")
            .setMessage("Asistana istediğin adı verebilirsin. Daha sonra bu bölümden değiştirebilir veya silebilirsin.")
            .setView(input)
            .setPositiveButton("Kaydet") { _, _ ->
                val name = input.text.toString().trim().take(40)
                getSharedPreferences("vt_ai_identity", MODE_PRIVATE).edit().putString("assistant_name", name).apply()
                appendToChat(if (name.isBlank()) "Asistan adı temizlendi.\\n\\n" else "Asistanın adı " + name + " olarak kaydedildi. Mikrofonla konuşurken adını söyleyerek seslenebilirsin.\\n\\n")
            }
            .setNeutralButton("Adı sil") { _, _ ->
                getSharedPreferences("vt_ai_identity", MODE_PRIVATE).edit().remove("assistant_name").apply()
                appendToChat("Asistan adı silindi.\\n\\n")
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun editServerTokenBudget(provider: String) {
        val existing = ApiConfigStore.getBudgets(this).firstOrNull { it.provider.equals(provider, true) }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        fun field(hint: String, value: String, type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            val edit = EditText(this).apply { this.hint = hint; setText(value); inputType = type; isSingleLine = true }
            form.addView(edit, LinearLayout.LayoutParams(-1, -2))
            return edit
        }
        val limit = field("Toplam token bütçesi", existing?.tokenLimit?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val used = field("Harcanan token", existing?.tokensUsed?.toString() ?: "0", InputType.TYPE_CLASS_NUMBER)
        val renewal = field("Yenilenme tarihi (YYYY-AA-GG)", existing?.renewalDate.orEmpty())
        val remaining = (existing?.tokenLimit ?: 0L) - (existing?.tokensUsed ?: 0L)
        val note = TextView(this).apply {
            text = "Mevcut kalan: ${if ((existing?.tokenLimit ?: 0L) > 0L) remaining.coerceAtLeast(0L).toString() else "—"} token\\nBu bilgiler manuel kaydedilir; sağlayıcı hesabından otomatik kota sorgulanmaz."
            setPadding(0, dp(8), 0, 0)
            textSize = 13f
        }
        form.addView(note)
        AlertDialog.Builder(this)
            .setTitle("${provider.uppercase()} token bütçesi")
            .setView(form)
            .setPositiveButton("Kaydet") { _, _ ->
                val total = limit.text.toString().trim().toLongOrNull() ?: 0L
                val spent = used.text.toString().trim().toLongOrNull() ?: 0L
                if (total < 0L || spent < 0L) {
                    appendToChat("Token değerleri negatif olamaz.\\n\\n")
                    return@setPositiveButton
                }
                val all = ApiConfigStore.getBudgets(this).filterNot { it.provider.equals(provider, true) }.toMutableList()
                all.add(TokenBudget(provider, total, spent, renewal.text.toString().trim()))
                ApiConfigStore.saveBudgets(this, all)
                appendToChat("${provider.uppercase()} token bütçesi kaydedildi. Kalan: ${if (total > 0L) (total - spent).coerceAtLeast(0L) else "—"} token.\\n\\n")
                showApiManager()
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showApiDetails(profile: ApiProfile) {
        val status = if (profile.enabled) "Etkin" else "Devre dışı"
        val message = "Servis adı: ${profile.name}\n" +
            "Model: ${profile.model}\n" +
            "API adresi: ${profile.endpoint}\n" +
            "Durum: $status\n" +
            "API anahtarı: •••••••• (şifreli saklanır)\\n" +
            "Token limiti: ${if (profile.tokenLimit > 0L) profile.tokenLimit.toString() else "Tanımlanmadı"}\\n" +
            "Harcanan token: ${profile.tokensUsed}\\n" +
            "Kalan token: ${if (profile.tokenLimit > 0L) (profile.tokenLimit - profile.tokensUsed).coerceAtLeast(0L).toString() else "—"}\\n" +
            "Yenilenme tarihi: ${profile.renewalDate.ifBlank { "Belirtilmedi" }}\\n" +
            "(Kullanım ve yenilenme bilgileri manuel takip edilir; sağlayıcıdan otomatik bakiye sorgusu değildir.)"
        AlertDialog.Builder(this)
            .setTitle(profile.name)
            .setMessage(message)
            .setNeutralButton("Düzenle") { _, _ -> editApiProfile(profile) }
            .setNegativeButton(if (profile.enabled) "Devre dışı bırak" else "Etkinleştir") { _, _ ->
                val updated = ApiConfigStore.get(this).map {
                    if (it.id == profile.id) it.copy(enabled = !profile.enabled)
                    else if (!profile.enabled) it.copy(enabled = false)
                    else it
                }
                ApiConfigStore.save(this, updated)
                appendToChat("API durumu güncellendi: ${profile.name} — ${if (profile.enabled) "devre dışı" else "etkin"}\n\n")
                showApiManager()
            }
            .setPositiveButton("Sil") { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle("API silinsin mi?")
                    .setMessage("${profile.name} kaydı bu cihazdan silinecek. Bu işlem geri alınamaz.")
                    .setNegativeButton("Vazgeç", null)
                    .setPositiveButton("Sil") { _, _ ->
                        ApiConfigStore.save(this, ApiConfigStore.get(this).filterNot { it.id == profile.id })
                        appendToChat("API profili silindi: ${profile.name}\n\n")
                        showApiManager()
                    }
                    .show()
            }
            .show()
    }

    private fun editApiProfile(existing: ApiProfile?) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun field(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText {
            val edit = EditText(this).apply { this.hint = hint; setText(value); inputType = type; isSingleLine = true }
            form.addView(edit, LinearLayout.LayoutParams(-1, -2))
            return edit
        }
        val name = field("Servis adı (ör. Yeni AI)", existing?.name.orEmpty())
        val endpoint = field("API adresi (tam chat/completions URL)", existing?.endpoint ?: "https://api.openai.com/v1/chat/completions", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        val model = field("Model adı (ör. gpt-4o-mini)", existing?.model.orEmpty())
        val key = field(if (existing == null) "API anahtarı" else "Yeni API anahtarı (değiştirmeyeceksen boş bırak)", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        val tokenLimit = field("Toplam token limiti (örn. 100000)", existing?.tokenLimit?.takeIf { it > 0L }?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val tokensUsed = field("Harcanan token (örn. 12500)", existing?.tokensUsed?.toString() ?: "0", InputType.TYPE_CLASS_NUMBER)
        val renewalDate = field("Token yenilenme tarihi (YYYY-AA-GG)", existing?.renewalDate.orEmpty())
        val enabled = CheckBox(this).apply { text = "Bu servisi etkin kullan"; isChecked = existing?.enabled ?: true }
        form.addView(enabled)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Yeni API ekle" else "API düzenle")
            .setView(form)
            .setPositiveButton("Kaydet", null)
            .setNegativeButton("İptal", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                val url = endpoint.text.toString().trim()
                val m = model.text.toString().trim()
                val enteredKey = key.text.toString().trim()
                val finalKey = enteredKey.ifBlank { existing?.apiKey.orEmpty() }
                if (n.isBlank() || m.isBlank() || finalKey.isBlank() || !url.startsWith("https://") || !url.contains("/chat/completions")) {
                    appendToChat("API kaydedilemedi: Ad, model, API anahtarı ve https:// ile başlayan tam /chat/completions adresi gerekli.\n\n")
                    return@setOnClickListener
                }
                val old = ApiConfigStore.get(this).toMutableList()
                val id = existing?.id ?: java.util.UUID.randomUUID().toString()
                val limitValue = tokenLimit.text.toString().trim().toLongOrNull() ?: 0L
                val usedValue = tokensUsed.text.toString().trim().toLongOrNull() ?: 0L
                if (limitValue < 0L || usedValue < 0L) { appendToChat("Token değerleri negatif olamaz.\\n\\n"); return@setOnClickListener }
                val updated = ApiProfile(id, n, url, m, finalKey, enabled.isChecked, limitValue, usedValue, renewalDate.text.toString().trim())
                val merged = old.filterNot { it.id == id }
                    .map { it.copy(enabled = if (enabled.isChecked) false else it.enabled) }
                    .toMutableList()
                merged.add(updated)
                ApiConfigStore.save(this, merged)
                dialog.dismiss()
                appendToChat("API profili kaydedildi: $n. API anahtarı bu cihazda şifreli saklanır.\n\n")
            }
        }
        dialog.show()
    }

    private fun detectMediaEdit(message: String, files: JSONArray): Pair<String, JSONObject>? {
        if (files.length() != 1) return null
        val item = files.optJSONObject(0) ?: return null
        val name = item.optString("name").lowercase(Locale.ROOT)
        val mime = item.optString("mimeType").lowercase(Locale.ROOT)
        val isImage = mime.startsWith("image/") || name.matches(Regex(".*\\.(png|jpe?g|webp|bmp|tiff?)$"))
        val isAudioVideo = mime.startsWith("audio/") || mime.startsWith("video/") ||
            name.matches(Regex(".*\\.(mp3|wav|m4a|aac|ogg|flac|mp4|mov|webm|avi|mkv|mpeg|mpg)$"))
        val isPdf = mime == "application/pdf" || name.endsWith(".pdf")
        val isOffice = name.matches(Regex(".*\\.(docx|xlsx|pptx)$"))
        if (!isImage && !isAudioVideo && !isPdf && !isOffice) return null
        val m = message.lowercase(Locale("tr", "TR"))
        val options = JSONObject()

        if (isPdf) {
            val pageText = Regex("""sayfa(?:ları|larını|lar|sı|yı)?\s*[:#]?\s*([0-9][0-9,\sve-]*)""")
                .find(m)?.groupValues?.getOrNull(1).orEmpty()
            val pages = Regex("""\d+""").findAll(pageText).mapNotNull { it.value.toIntOrNull() }
                .filter { it > 0 }.distinct().toList()
            when {
                listOf("metnini çıkar", "metni çıkar", "metnini oku", "içeriğini oku", "pdf'yi oku", "pdf yi oku").any { m.contains(it) } ->
                    return "extract_pdf_text" to options
                m.contains("döndür") || m.contains("çevir") -> {
                    val angle = Regex("""(90|180|270)""").find(m)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 90
                    options.put("degrees", angle)
                    if (pages.isNotEmpty()) options.put("pages", JSONArray(pages))
                    return "rotate_pdf" to options
                }
                m.contains("sayfa") && (m.contains("sil") || m.contains("kaldır")) -> {
                    if (pages.isEmpty()) return null
                    options.put("pages", JSONArray(pages))
                    return "remove_pdf_pages" to options
                }
                m.contains("sayfa") && (m.contains("ayır") || m.contains("çıkar") || m.contains("ayıkla")) -> {
                    if (pages.isEmpty()) return null
                    options.put("pages", JSONArray(pages))
                    return "extract_pdf_pages" to options
                }
            }
            return null
        }

        if (isOffice) {
            if (listOf("pdf yap", "pdf'ye dönüştür", "pdf ye dönüştür", "pdf olarak kaydet").any { m.contains(it) }) {
                return "convert_office_pdf" to options
            }
            val replacement = Regex("""["“](.+?)["”]\s*(?:metnini\s*)?["“](.*?)["”]\s*ile\s*değiştir""")
                .find(message)
            if (replacement != null) {
                options.put("find", replacement.groupValues[1])
                options.put("replace", replacement.groupValues[2])
                return "replace_office_text" to options
            }
            return null
        }
        if (isImage) {
            if (listOf("boyutlandır", "boyutunu değiştir", "küçült", "yeniden boyutlandır").any { m.contains(it) }) {
                val dims = Regex("(\\d{2,5})\\s*[x×]\\s*(\\d{2,5})").find(m)
                if (dims != null) {
                    options.put("width", dims.groupValues[1].toInt())
                    options.put("height", dims.groupValues[2].toInt())
                } else {
                    options.put("width", 1200); options.put("height", 1200)
                }
                return "resize_image" to options
            }
            if (listOf("formatını", "formatını değiştir", "png yap", "jpg yap", "jpeg yap", "webp yap", "dönüştür").any { m.contains(it) }) {
                val format = when {
                    m.contains("webp") -> "WEBP"
                    m.contains("png") -> "PNG"
                    m.contains("jpg") || m.contains("jpeg") -> "JPG"
                    else -> return null
                }
                options.put("format", format)
                return "convert_image" to options
            }
            if (m.contains("döndür") || m.contains("çevir")) {
                val angle = Regex("(90|180|270)").find(m)?.value?.toInt() ?: 90
                options.put("degrees", angle)
                return "rotate_image" to options
            }
            if (m.contains("yazıyı oku") || m.contains("metni çıkar") || m.contains("ocr")) return "ocr_image" to options
            return null
        }
        if (m.contains("videodan ses") || m.contains("sesini çıkar") || m.contains("sesi çıkar")) return "extract_audio" to options
        if (m.contains("bilgilerini göster") || m.contains("özelliklerini göster") || m.contains("dosya bilgisi")) return "probe_media" to options

        // Ses/video ses düzeyini değiştir.
        if (listOf("sesini artır", "sesini yükselt", "sesi artır", "sesi yükselt", "ses seviyesini artır", "ses seviyesini yükselt",
                "sesini azalt", "sesini kıs", "sesi azalt", "sesi kıs", "ses seviyesini azalt", "ses seviyesini düşür",
                "ses seviyesini", "ses düzeyini").any { m.contains(it) }) {
            val percent = Regex("%\\s*(\\d{1,3})").find(m)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
            val volume = when {
                percent != null && (m.contains("yap") || m.contains("ayarla") || m.contains("olarak")) -> percent / 100.0
                percent != null && (m.contains("artır") || m.contains("yükselt")) -> 1.0 + percent / 100.0
                percent != null && (m.contains("azalt") || m.contains("kıs") || m.contains("düşür")) -> 1.0 - percent / 100.0
                m.contains("artır") || m.contains("yükselt") -> 1.25
                m.contains("azalt") || m.contains("kıs") || m.contains("düşür") -> 0.75
                else -> return null
            }.coerceIn(0.0, 4.0)
            options.put("volume", volume)
            return "adjust_volume" to options
        }

        // Ses/video kırpma: zaman damgalarını (00:01:20) veya saniye ifadelerini anla.
        if (listOf("kırp", "kes", "parçasını al", "böl", "trim").any { m.contains(it) }) {
            fun toSeconds(raw: String): Double {
                val parts = raw.replace(',', '.').split(":")
                return when (parts.size) {
                    3 -> parts[0].toDouble() * 3600 + parts[1].toDouble() * 60 + parts[2].toDouble()
                    2 -> parts[0].toDouble() * 60 + parts[1].toDouble()
                    else -> raw.replace(',', '.').toDouble()
                }
            }
            val timestamps = Regex("""(?<!\d)(?:\d{1,2}:)?\d{1,2}:\d{2}(?:[.,]\d+)?(?!\d)""")
                .findAll(m).map { it.value }.toList()
            // "ilk 15 saniyesini kes" gibi Türkçe çekimli ifadeleri doğrudan yakala.
            // Unicode kelime sınırına bağlı kalmamak için saniye\w* kullanılır.
            val firstDuration = Regex("""(?:ilk|başından|başlangıcından)\s*(\d+(?:[.,]\d+)?)\s*saniye\w*""")
                .find(m)?.groupValues?.getOrNull(1)?.replace(',', '.')?.toDoubleOrNull()
            val seconds = Regex("""(\d+(?:[.,]\d+)?)\s*(?:saniye\w*|sn\b|s\b)""")
                .findAll(m).map { it.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 0.0 }.toList()
            val start: Double
            val duration: Double
            when {
                firstDuration != null -> {
                    start = 0.0
                    duration = firstDuration
                }
                timestamps.size >= 2 -> {
                    start = toSeconds(timestamps[0])
                    duration = toSeconds(timestamps[1]) - start
                }
                seconds.size >= 2 -> {
                    start = seconds[0]
                    duration = seconds[1]
                }
                seconds.size == 1 && listOf("ilk", "başından", "başlangıcından").any { m.contains(it) } -> {
                    start = 0.0
                    duration = seconds[0]
                }
                else -> return null
            }
            if (start < 0 || duration <= 0) return null
            options.put("start", start)
            options.put("duration", duration)
            return "trim_media" to options
        }

        if (m.contains("dönüştür") || m.contains("formatını değiştir") || m.contains("mp3 yap") || m.contains("mp4 yap")) {
            val format = when {
                m.contains("mp3") -> "mp3"
                m.contains("wav") -> "wav"
                m.contains("mp4") -> "mp4"
                m.contains("webm") -> "webm"
                else -> return null
            }
            options.put("format", format)
            return "convert_audio_video" to options
        }
        return null
    }

    private fun extractWebQuery(message: String): String? {
        // Türkçe büyük/küçük I farkını gider; komutun farklı yazımlarını da tanı.
        val normalized = message.trim().lowercase(Locale("tr", "TR")).replace('ı', 'i')
        val command = Regex(
            """(?:internette|internetten|internet'te|internet'ten|webde|web'de|google'da|googleda)\s+(?:(?:canlı|canli|güncel|guncel)\s+)?(?:arama\s+yap|arastirma\s+yap|arastir|ara|bul)""",
            RegexOption.IGNORE_CASE
        )
        val leading = Regex(
            """^\s*(?:vt\s*ai[, :]\s*)?(?:internette|internetten|internet'te|internet'ten|webde|web'de|google'da|googleda)\s+(?:(?:canlı|canli|güncel|guncel)\s+)?(?:arama\s+yap|arastirma\s+yap|arastir|ara|bul)\s*[:：-]?\s*(.+?)\s*[.!?]*$""",
            RegexOption.IGNORE_CASE
        )
        val leadingMatch = leading.find(normalized)
        if (leadingMatch != null) {
            return leadingMatch.groupValues[1].trim().takeIf { it.isNotBlank() }
        }

        // "Ankara'daki su kesintisini internetten ara" gibi cümle sonundaki komutlar.
        val trailing = Regex(
            """^(.+?)\s+(?:internette|internetten|internet'te|internet'ten|webde|web'de|google'da|googleda)\s+(?:(?:canlı|canli|güncel|guncel)\s+)?(?:arama\s+yap|arastirma\s+yap|arastir|ara|bul)\s*[?.!]*$""",
            RegexOption.IGNORE_CASE
        )
        val trailingMatch = trailing.find(normalized)
        if (trailingMatch != null) {
            return trailingMatch.groupValues[1].trim().takeIf { it.isNotBlank() }
        }

        // "İnternetten Ankara su kesintisi hakkında bilgi bul" biçimi.
        val topicAfterInternet = Regex(
            """^(?:internette|internetten|internet'te|internet'ten|webde|web'de|google'da|googleda)\s+(.+?)\s+(?:ara|arastir|bul)\s*[?.!]*$""",
            RegexOption.IGNORE_CASE
        )
        val topicMatch = topicAfterInternet.find(normalized)
        if (topicMatch != null) {
            return topicMatch.groupValues[1].trim().takeIf { it.isNotBlank() }
        }

        // Komut ifadesi cümlenin ortasında da geçebilir.
        val commandMatch = command.find(normalized)
        if (commandMatch != null) {
            val query = normalized.substring(commandMatch.range.last + 1)
                .trim().trimStart(':', '：', '-', ' ')
            if (query.isNotBlank()) return query.trimEnd('.', '!', '?')
        }
        return null
    }

    private fun appendDownloadCard(filename: String, mimeType: String, base64: String) {
        val safeName = filename.replace("/", "_").replace("\\", "_")
        try { ArchiveStore.save(this, safeName, Base64.decode(base64, Base64.DEFAULT)) }
        catch (e: Exception) { appendToChat("Arşive kaydedilemedi: ${e.localizedMessage ?: "Bilinmeyen hata"}") }
        chatHistory.append("VT AI: 📄 ").append(filename).append(" — İndirmek için dokunun\n")
        val card = TextView(this).apply {
            text = "📄  $filename\n⬇  İndirmek için dokunun"
            textSize = 14f
            setTextColor(Color.rgb(38, 83, 151))
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = bubbleBackground(false)
            isClickable = true
            setOnClickListener {
                lifecycleScope.launch {
                    try {
                        val bytes = Base64.decode(base64, Base64.DEFAULT)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val values = ContentValues().apply {
                                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                                put(MediaStore.Downloads.IS_PENDING, 1)
                            }
                            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                ?: throw IllegalStateException("İndirme dosyası oluşturulamadı.")
                            contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                ?: throw IllegalStateException("Dosya kaydedilemedi.")
                            contentResolver.update(uri, ContentValues().apply {
                                put(MediaStore.Downloads.IS_PENDING, 0)
                            }, null, null)
                        } else {
                            val target = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), safeName)
                            FileOutputStream(target).use { it.write(bytes) }
                        }
                        appendToChat("Dosya telefona kaydedildi: İndirilenler/$safeName")
                    } catch (e: Exception) {
                        appendToChat("Dosya indirilemedi: ${e.localizedMessage ?: "Bilinmeyen hata"}")
                    }
                }
            }
        }
        addBubbleView(card, false)
        binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun bubbleBackground(isUser: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(if (isUser) Color.rgb(226, 235, 255) else Color.rgb(255, 255, 255))
        cornerRadii = if (isUser) floatArrayOf(dp(18).toFloat(), dp(18).toFloat(), dp(5).toFloat(), dp(5).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat()) else floatArrayOf(dp(5).toFloat(), dp(5).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat(), dp(18).toFloat())
    }

    private fun addBubbleView(message: View, isUser: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        row.addView(message)
        binding.chatContainer.addView(row)
    }

    private fun addChatBubble(text: String, isUser: Boolean) {
        val clean = text.trim()
        if (clean.isBlank()) return
        chatHistory.append(if (isUser) "Siz: " else "VT AI: ").append(clean).append("\\n\\n")
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(3), dp(8), dp(8))
            background = bubbleBackground(isUser)
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        val copy = TextView(this).apply {
            this.text = "⧉"; textSize = 18f; gravity = Gravity.CENTER
            setTextColor(Color.rgb(74, 105, 150)); setPadding(dp(8), dp(2), dp(8), dp(2))
            contentDescription = "Bu mesajı kopyala"
            setOnClickListener {
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("VETA AI mesajı", clean))
                android.widget.Toast.makeText(this@ChatActivity, "Mesaj kopyalandı", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        header.addView(copy)
        card.addView(header)
        val message = TextView(this).apply {
            this.text = clean; textSize = 15f
            setTextColor(if (isUser) Color.rgb(34, 54, 91) else Color.rgb(43, 52, 68))
            setLineSpacing(dp(3).toFloat(), 1f); setPadding(dp(6), dp(4), dp(6), dp(4))
            setTextIsSelectable(true)
        }
        card.addView(message)
        message.maxWidth = (resources.displayMetrics.widthPixels * 0.84f).toInt()
        addBubbleView(card, isUser)
        binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
    }
    private fun appendToChat(text: String) {
        addChatBubble(text, false)
    }

    override fun onDestroy() {
        textToSpeech?.stop(); textToSpeech?.shutdown()
        super.onDestroy()
    }
}