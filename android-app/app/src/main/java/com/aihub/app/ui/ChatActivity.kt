package com.aihub.app.ui

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.aihub.app.ApiClient
import com.aihub.app.databinding.ActivityChatBinding
import kotlinx.coroutines.launch

class ChatActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChatBinding
    private val conversation = mutableListOf<Pair<String, String>>()
    private val chatHistory = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityChatBinding.inflate(layoutInflater)
        setContentView(binding.root)
        title = "VT AI"

        appendToChat("VT AI'ya hoş geldiniz!\nSize nasıl yardımcı olabilirim?\n\n")

        binding.btnSend.setOnClickListener {
            sendMessage()
        }

        binding.etMessage.setOnEditorActionListener { _, actionId, event ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEND ||
                (event?.keyCode == android.view.KeyEvent.KEYCODE_ENTER &&
                    event.action == android.view.KeyEvent.ACTION_UP)) {
                sendMessage()
                true
            } else {
                false
            }
        }
    }

    private fun sendMessage() {
        val userMessage = binding.etMessage.text?.toString()?.trim().orEmpty()
        if (userMessage.isEmpty() || binding.btnSend.isEnabled.not()) return

        appendToChat("Siz: $userMessage\n\n")
        binding.etMessage.text?.clear()
        binding.btnSend.isEnabled = false
        binding.progressBar.visibility = View.VISIBLE

        lifecycleScope.launch {
            try {
                val context = conversation.takeLast(8).joinToString("\n") { (role, text) ->
                    (if (role == "assistant") "VT AI" else "Kullanıcı") + ": " + text
                }
                val prompt = if (context.isBlank()) {
                    userMessage
                } else {
                    "Önceki konuşma:\n$context\n\nYeni kullanıcı mesajı: $userMessage"
                }

                val result = ApiClient.chat(prompt, "gemini")
                val answer = result.optString("answer").ifBlank {
                    "Yanıt alınamadı."
                }

                conversation.add("user" to userMessage)
                conversation.add("assistant" to answer)
                appendToChat("VT AI: $answer\n\n")
            } catch (e: Exception) {
                appendToChat("Bağlantı hatası: ${e.message ?: "Bilinmeyen hata"}\n\n")
            } finally {
                binding.btnSend.isEnabled = true
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun appendToChat(text: String) {
        chatHistory.append(text)
        binding.tvChat.text = chatHistory.toString()
        binding.scrollView.post {
            binding.scrollView.fullScroll(View.FOCUS_DOWN)
        }
    }
}
