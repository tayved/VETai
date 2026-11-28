package com.aihub.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.net.Uri
import android.util.Base64
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.CheckBox
import android.text.InputType
import androidx.appcompat.app.AlertDialog
import com.aihub.app.ApiConfigStore
import com.aihub.app.ApiProfile
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.databinding.ActivityChatBinding
import kotlinx.coroutines.launch
import java.util.Locale

class ChatActivity : AppCompatActivity(), TextToSpeech.OnInitListener {
    private lateinit var binding: ActivityChatBinding
    private val conversation = mutableListOf<Pair<String, String>>()
    private val chatHistory = StringBuilder()
    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var lastAnswer = ""
    private val selectedAttachments = JSONArray()
    private val attachmentNames = mutableListOf<String>()
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) attachFiles(uris) }
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) startVoiceInput() else appendToChat("Mikrofon izni verilmedi.\n\n")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "VT AI"
        textToSpeech = TextToSpeech(this, this)
        appendToChat("VT AI'ya hoş geldiniz!\nSorunuzu yazabilir veya mikrofonla söyleyebilirsiniz. İnternet araması için 'İnternette ara: ...' deyin.\n\n")
        binding.btnSend.setOnClickListener { sendMessage() }
        binding.btnApiSettings.setOnClickListener { showApiManager() }
        binding.btnAttach.setOnClickListener { filePicker.launch(arrayOf("*/*")) }
        binding.btnVoice.setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoiceInput()
            else micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        binding.btnSpeak.setOnClickListener {
            if (lastAnswer.isNotBlank()) textToSpeech?.speak(lastAnswer, TextToSpeech.QUEUE_FLUSH, null, "vt-ai-answer")
            else appendToChat("Henüz dinlenecek bir VT AI yanıtı yok.\n\n")
        }
        binding.etMessage.setOnEditorActionListener { _, actionId, event ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_UP)) {
                sendMessage(); true
            } else false
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) textToSpeech?.language = Locale("tr", "TR")
    }

    private fun startVoiceInput() {
        try {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                appendToChat("Bu cihazda konuşma tanıma hizmeti bulunamadı. Google uygulamasını veya Speech Services by Google uygulamasını güncelleyin.\\n\\n")
                return
            }
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { if (!isFinishing && !isDestroyed) binding.btnVoice.text = "Dinliyorum…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { if (!isFinishing && !isDestroyed) binding.btnVoice.text = "🎙 Konuş" }
                override fun onError(error: Int) {
                    if (isFinishing || isDestroyed) return
                    binding.btnVoice.text = "🎙 Konuş"
                    appendToChat("Sesli komut alınamadı: ${speechErrorMessage(error)} (Kod: $error)\\n\\n")
                }
                override fun onResults(results: Bundle?) {
                    if (isFinishing || isDestroyed) return
                    binding.btnVoice.text = "🎙 Konuş"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) { binding.etMessage.setText(spoken); sendMessage() }
                    else appendToChat("Konuşmanız anlaşılamadı. Lütfen tekrar deneyin.\\n\\n")
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "VT AI'ya söyleyin")
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            }
            speechRecognizer?.startListening(intent)
        } catch (e: Exception) {
            binding.btnVoice.text = "🎙 Konuş"
            appendToChat("Mikrofon başlatılamadı: ${e.localizedMessage ?: "Konuşma tanıma servisi yanıt vermedi"}. Cihazın mikrofon iznini ve Google konuşma hizmetini kontrol edin.\\n\\n")
            try { speechRecognizer?.destroy() } catch (_: Exception) {}
            speechRecognizer = null
        }
    }

    private fun speechErrorMessage(error: Int): String = when (error) {
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "İnternet bağlantısı zaman aşımına uğradı"
        SpeechRecognizer.ERROR_NETWORK -> "Konuşma tanıma için internet bağlantısı gerekli"
        SpeechRecognizer.ERROR_AUDIO -> "Mikrofon sesine erişilemedi"
        SpeechRecognizer.ERROR_SERVER -> "Konuşma tanıma sunucusu geçici hata verdi"
        SpeechRecognizer.ERROR_CLIENT -> "Konuşma tanıma işlemi iptal edildi veya başlatılamadı"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Konuşma duyulmadı"
        SpeechRecognizer.ERROR_NO_MATCH -> "Söyledikleriniz anlaşılamadı"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Konuşma tanıma servisi meşgul; birkaç saniye sonra deneyin"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Mikrofon izni verilmemiş"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "Çok sık deneme yapıldı; biraz bekleyin"
        SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "Konuşma tanıma sunucusunun bağlantısı kesildi"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "Türkçe konuşma tanıma desteklenmiyor"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "Türkçe dil paketi kullanılamıyor; Google konuşma hizmetini güncelleyin"
        else -> "Bilinmeyen konuşma tanıma hatası"
    }

    private fun sendMessage() {
        val userMessage = binding.etMessage.text?.toString()?.trim().orEmpty()
        if ((userMessage.isEmpty() && selectedAttachments.length() == 0) || !binding.btnSend.isEnabled) return
        val outgoingAttachments = JSONArray(selectedAttachments.toString())
        val attachmentLabel = if (attachmentNames.isEmpty()) "" else "\nEklenen dosyalar:\n" + attachmentNames.joinToString("\n") { "• " + it }
        appendToChat("Siz: $userMessage$attachmentLabel\n\n")
        selectedAttachments.clear()
        attachmentNames.clear()
        binding.tvAttachments.text = "Dosya seçilmedi"
        binding.etMessage.text?.clear()
        binding.btnSend.isEnabled = false
        binding.progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                val context = conversation.takeLast(8).joinToString("\n") { (role, text) ->
                    (if (role == "assistant") "VT AI" else "Kullanıcı") + ": " + text
                }
                val prompt = if (context.isBlank()) userMessage else "Önceki konuşma:\n$context\n\nYeni kullanıcı mesajı: $userMessage"
                val webQuery = extractWebQuery(userMessage)
                val result = if (webQuery != null) ApiClient.searchAndSummarize(webQuery) else ApiClient.chat(prompt, "auto", ApiConfigStore.toJson(this@ChatActivity), outgoingAttachments)
                val answer = result.optString("answer").ifBlank { "Yanıt alınamadı." }
                lastAnswer = answer
                val provider = if (webQuery != null) "İNTERNET ARAMASI" else result.optString("provider", "otomatik")
                val model = result.optString("model", "")
                val reason = result.optString("routingReason", "")
                conversation.add("user" to userMessage); conversation.add("assistant" to answer)
                val info = buildString {
                    append("VT AI — "); append(provider.uppercase())
                    if (model.isNotBlank()) append(" / ").append(model)
                    if (reason.isNotBlank()) append("\nSeçim nedeni: ").append(reason)
                }
                appendToChat("$info\n$answer\n")
                val sources = result.optJSONArray("sources")
                if (sources != null && sources.length() > 0) {
                    appendToChat("\nKaynaklar:\n")
                    for (i in 0 until sources.length()) {
                        val item = sources.optJSONObject(i) ?: continue
                        appendToChat("• ${item.optString("title")} — ${item.optString("url")}\n")
                    }
                }
                appendToChat("\n")
            } catch (e: Exception) {
                appendToChat("Bağlantı/arama hatası: ${e.message ?: "Bilinmeyen hata"}\n\n")
            } finally {
                binding.btnSend.isEnabled = true
                binding.progressBar.visibility = View.GONE
            }
        }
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
                binding.tvAttachments.text = "Eklenen dosyalar (${attachmentNames.size}):\n" + attachmentNames.joinToString("\n") { "• " + it }
            } catch (e: Exception) {
                appendToChat("Dosya eklenemedi: ${e.message}\n\n")
            }
        }
    }

    private fun queryFileName(uri: Uri): String? {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return uri.lastPathSegment
    }

    private fun showApiManager() {
        val profiles = ApiConfigStore.get(this)
        if (profiles.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("API Yönetimi")
                .setMessage("Henüz kayıtlı API yok. Yeni bir servis ekleyerek başlayabilirsin.")
                .setPositiveButton("＋ Yeni API ekle") { _, _ -> editApiProfile(null) }
                .setNegativeButton("Kapat", null)
                .show()
            return
        }

        val labels = profiles.map {
            (if (it.enabled) "● " else "○ ") + it.name + "\n" + it.model + "  ·  " +
                (android.net.Uri.parse(it.endpoint).host ?: it.endpoint)
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("API Yönetimi (${profiles.size})")
            .setItems(labels) { _, which -> showApiDetails(profiles[which]) }
            .setNeutralButton("＋ Yeni API ekle") { _, _ -> editApiProfile(null) }
            .setPositiveButton("Kapat", null)
            .show()
    }

    private fun showApiDetails(profile: ApiProfile) {
        val status = if (profile.enabled) "Etkin" else "Devre dışı"
        val message = "Servis adı: ${profile.name}\n" +
            "Model: ${profile.model}\n" +
            "API adresi: ${profile.endpoint}\n" +
            "Durum: $status\n" +
            "API anahtarı: •••••••• (şifreli saklanır)"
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
                val updated = ApiProfile(id, n, url, m, finalKey, enabled.isChecked)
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

    private fun extractWebQuery(message: String): String? {
        val patterns = listOf(
            Regex("(?i)^\\s*internette\\s+ara\\s*[:：-]?\\s*(.+)$"),
            Regex("(?i)^\\s*web(?:'de|de)?\\s+ara\\s*[:：-]?\\s*(.+)$"),
            Regex("(?i)^\\s*google(?:'da|da)?\\s+ara\\s*[:：-]?\\s*(.+)$")
        )
        return patterns.firstNotNullOfOrNull { it.find(message)?.groupValues?.getOrNull(1)?.trim() }?.takeIf { it.isNotBlank() }
    }

    private fun appendToChat(text: String) {
        chatHistory.append(text); binding.tvChat.text = chatHistory.toString()
        binding.scrollView.post { binding.scrollView.fullScroll(View.FOCUS_DOWN) }
    }

    override fun onDestroy() {
        speechRecognizer?.destroy()
        textToSpeech?.stop(); textToSpeech?.shutdown()
        super.onDestroy()
    }
}