package com.aihub.app

import com.aihub.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val baseUrl = BuildConfig.API_BASE_URL

    suspend fun post(path: String, jsonBody: JSONObject): JSONObject =
        withContext(Dispatchers.IO) {
            val body = jsonBody.toString()
                .toRequestBody("application/json; charset=utf-8".toMediaType())
            val request = Request.Builder()
                .url("$baseUrl$path")
                .post(body)
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val result = try {
                    JSONObject(raw)
                } catch (_: Exception) {
                    throw IOException("Sunucudan geçersiz yanıt alındı (HTTP ${response.code}).")
                }

                if (!response.isSuccessful || !result.optBoolean("success", true)) {
                    val detail = result.optString("geminiDetails")
                        .takeIf { it.isNotBlank() && it != "null" }
                        ?: result.optString("details")
                    val message = result.optString("error", "İstek başarısız.")
                    throw IOException(if (detail.isNotBlank()) "$message\n$detail" else message)
                }

                result
            }
        }

    suspend fun get(path: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Sunucu hatası: HTTP ${response.code}")
            response.body?.string() ?: ""
        }
    }

    suspend fun downloadBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("İndirme başarısız: HTTP ${response.code}")
            response.body?.bytes() ?: ByteArray(0)
        }
    }

    // VT AI sohbeti: çalışan Cloudflare /chat endpoint'i
    suspend fun chat(message: String, provider: String = "gemini"): JSONObject {
        val body = JSONObject().apply {
            put("message", message)
            put("provider", provider)
        }
        return post("/chat", body)
    }

    // Eski ekranlarla geriye dönük uyumluluk
    suspend fun chat(messages: JSONArray): String {
        val transcript = buildString {
            for (i in 0 until messages.length()) {
                val item = messages.optJSONObject(i) ?: continue
                val role = item.optString("role", "user")
                val content = item.optString("content", "")
                if (content.isNotBlank()) append(if (role == "assistant") "VT AI: " else "Kullanıcı: ")
                    .append(content).append("\n")
            }
        }
        return chat(transcript, "gemini").optString("answer")
    }

    // Aşağıdaki eski çoklu-worker fonksiyonları ilgili servisler bağlandığında kullanılabilir.
    suspend fun generateImage(prompt: String, width: Int = 1024, height: Int = 1024): String {
        val body = JSONObject().apply { put("prompt", prompt); put("width", width); put("height", height) }
        return post("/media/image", body).optString("key", "")
    }

    suspend fun generateVideo(prompt: String, duration: String = "10s"): String {
        val body = JSONObject().apply { put("prompt", prompt); put("duration", duration) }
        return post("/media/video", body).optString("videoUrl", "")
    }

    suspend fun generateAudio(text: String, voice: String = "asteria"): String {
        val body = JSONObject().apply { put("text", text); put("voice", voice) }
        return post("/media/audio", body).optString("key", "")
    }

    fun getImageUrl(key: String): String = "$baseUrl/media/download/$key"

    suspend fun createExcel(filename: String, sheets: JSONArray): String {
        val body = JSONObject().apply { put("filename", filename); put("sheets", sheets); put("format", "csv") }
        return post("/files/excel", body).optString("key", "")
    }

    suspend fun createWord(filename: String, title: String, paragraphs: List<String>): String {
        val body = JSONObject().apply { put("filename", filename); put("title", title); put("paragraphs", JSONArray(paragraphs)) }
        return post("/files/word", body).optString("key", "")
    }

    suspend fun aiGenerateFile(filename: String, topic: String, fileType: String): String {
        val body = JSONObject().apply { put("filename", filename); put("topic", topic); put("fileType", fileType) }
        return post("/files/ai-generate", body).optString("key", "")
    }

    suspend fun listFiles(): JSONArray =
        JSONObject(get("/files/list")).optJSONArray("files") ?: JSONArray()

    fun getFileUrl(key: String): String = "$baseUrl/files/download/$key"

    suspend fun search(query: String, limit: Int = 5): JSONArray {
        val body = JSONObject().apply { put("query", query); put("limit", limit) }
        return post("/search", body).optJSONArray("results") ?: JSONArray()
    }

    suspend fun searchAndSummarize(query: String): JSONObject {
        val body = JSONObject().apply { put("query", query); put("limit", 5) }
        return post("/search/search-and-summarize", body)
    }

    suspend fun translate(text: String, source: String, target: String, method: String = "llm"): String {
        val body = JSONObject().apply { put("text", text); put("source", source); put("target", target); put("method", method) }
        return post("/translate", body).optString("translated", "")
    }

    suspend fun ask(question: String, model: String? = null): String {
        val body = JSONObject().apply { put("question", question); if (model != null) put("model", model) }
        return post("/qa", body).optString("answer", "")
    }

    suspend fun summarize(text: String): String {
        val body = JSONObject().apply { put("text", text) }
        return post("/qa/summarize", body).optString("summary", "")
    }
}
