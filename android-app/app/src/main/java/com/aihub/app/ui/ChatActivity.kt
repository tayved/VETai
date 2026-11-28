package com.aihub.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.View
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
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            appendToChat("Bu cihazda konuşma tanıma hizmeti bulunamadı.\n\n"); return
        }
        speechRecognizer?.destroy()
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this).apply {
            setRecognitionListener(object : android.speech.RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) { binding.btnVoice.text = "Dinliyorum…" }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() { binding.btnVoice.text = "🎙 Konuş" }
                override fun onError(error: Int) { binding.btnVoice.text = "🎙 Konuş"; appendToChat("Ses algılanamadı. Tekrar deneyebilirsiniz. (Kod: $error)\n\n") }
                override fun onResults(results: Bundle?) {
                    binding.btnVoice.text = "🎙 Konuş"
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) { binding.etMessage.setText(spoken); sendMessage() }
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "VT AI'ya söyleyin")
        }
        speechRecognizer?.startListening(intent)
    }

    private fun sendMessage() {
        val userMessage = binding.etMessage.text?.toString()?.trim().orEmpty()
        if (userMessage.isEmpty() || !binding.btnSend.isEnabled) return
        appendToChat("Siz: $userMessage\n\n")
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
                val result = if (webQuery != null) ApiClient.searchAndSummarize(webQuery) else ApiClient.chat(prompt, "auto")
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