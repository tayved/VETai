package com.aihub.app

import com.aihub.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object ApiClient {
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(180, TimeUnit.SECONDS).writeTimeout(180, TimeUnit.SECONDS).build()
    private val baseUrl = BuildConfig.API_BASE_URL
    private val searchBaseUrl = BuildConfig.SEARCH_BASE_URL
    private val fileBaseUrl = BuildConfig.FILE_BASE_URL

    suspend fun post(path: String, jsonBody: JSONObject): JSONObject = postTo(baseUrl, path, jsonBody)
    private suspend fun postTo(root: String, path: String, jsonBody: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val body = jsonBody.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url("$root$path").post(body).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val result = try { JSONObject(raw) } catch (_: Exception) {
                val preview = raw.replace(Regex("\\s+"), " ").take(700)
                throw IOException("HTTP ${response.code} — Sunucu geçerli JSON döndürmedi. Yanıt: ${preview.ifBlank { "(boş yanıt)" }}")
            }
            if (!response.isSuccessful || !result.optBoolean("success", true)) {
                val detailValue = result.opt("details")
                val detail = detailValue?.toString()?.takeIf { it.isNotBlank() && it != "null" && it != "[]" }
                val message = result.optString("error").ifBlank { result.optString("message", "İstek başarısız.") }
                val status = "HTTP ${response.code}"
                throw IOException(if (detail != null) "$status — $message\nAyrıntı: $detail" else "$status — $message")
            }
            result
        }
    }

    suspend fun get(path: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty().replace(Regex("\\s+"), " ").take(500)
                throw IOException("HTTP ${response.code} — ${detail.ifBlank { "Sunucu isteği reddetti." }}")
            }
            response.body?.string() ?: ""
        }
    }
    suspend fun downloadBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val detail = response.body?.string().orEmpty().replace(Regex("\\s+"), " ").take(500)
                throw IOException("İndirme HTTP ${response.code} — ${detail.ifBlank { "Sunucu isteği reddetti." }}")
            }
            response.body?.bytes() ?: ByteArray(0)
        }
    }
    suspend fun processMediaAttachment(name: String, mimeType: String, encodedData: String, operation: String, options: JSONObject = JSONObject()): JSONObject = withContext(Dispatchers.IO) {
        val bytes = Base64.decode(encodedData, Base64.DEFAULT)
        val temp = File.createTempFile("vtai-upload-", ".bin")
        try {
            temp.writeBytes(bytes)
            val mediaType = (mimeType.ifBlank { "application/octet-stream" }).toMediaType()
            val multipart = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart("operation", operation)
                .addFormDataPart("options", options.toString())
                .addFormDataPart("file", name, temp.asRequestBody(mediaType))
                .build()
            val request = Request.Builder().url("$baseUrl/media/process").post(multipart).build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.bytes() ?: ByteArray(0)
                if (!response.isSuccessful) {
                    val rawError = body.toString(Charsets.UTF_8).trim()
                    val error = try {
                        val json = JSONObject(rawError)
                        val detail = json.optString("detail").ifBlank { json.optString("error") }
                        val extra = json.opt("details")?.toString()?.takeIf { it.isNotBlank() && it != "null" && it != "[]" }
                        buildString {
                            append(detail.ifBlank { "Medya işlemi başarısız (HTTP ${response.code})." })
                            if (extra != null) append("\nAyrıntı: ").append(extra)
                        }
                    } catch (_: Exception) {
                        rawError.replace(Regex("\\s+"), " ").take(700).ifBlank { "Medya işlemi başarısız (HTTP ${response.code})." }
                    }
                    throw IOException("HTTP ${response.code} — " + error)
                }
                val responseType = response.header("Content-Type")?.substringBefore(";").orEmpty()
                if (responseType == "application/json" || responseType.endsWith("+json")) {
                    val parsed = try { JSONObject(body.toString(Charsets.UTF_8)) } catch (_: Exception) {
                        throw IOException("Medya motorundan geçersiz JSON yanıtı geldi.")
                    }
                    val extracted = parsed.optString("result")
                    val answer = when (operation) {
                        "extract_pdf_text" -> "PDF metni çıkarıldı.\n\n" + extracted.take(18000) +
                            if (extracted.length > 18000) "\n\n[Metin 18.000 karakterde kısaltıldı.]" else ""
                        "ocr_image" -> "Görseldeki metin çıkarıldı.\n\n" + extracted.take(12000)
                        "probe_media" -> "Dosya bilgileri:\n" + parsed.optJSONObject("result")?.toString(2).orEmpty()
                        else -> extracted.ifBlank { "İşlem tamamlandı." }
                    }
                    return@use JSONObject().apply {
                        put("success", true)
                        put("answer", answer)
                        put("routing", "media-engine")
                    }
                }
                val disposition = response.header("Content-Disposition").orEmpty()
                val returnedName = Regex("""filename\*?=(?:UTF-8''|")?([^";]+)""", RegexOption.IGNORE_CASE).find(disposition)?.groupValues?.getOrNull(1)?.trim('"') ?: "VT-AI-duzenlenmis-dosya"
                val contentType = response.header("Content-Type")?.substringBefore(";") ?: "application/octet-stream"
                JSONObject().apply {
                    put("success", true)
                    put("answer", "Dosya medya motorunda işlendi.")
                    put("files", JSONArray().put(JSONObject().apply {
                        put("filename", java.net.URLDecoder.decode(returnedName, "UTF-8"))
                        put("mimeType", contentType)
                        put("data", Base64.encodeToString(body, Base64.NO_WRAP))
                    }))
                    put("routing", "media-engine")
                }
            }
        } finally {
            temp.delete()
        }
    }

    suspend fun waitForBuild(runId: Long, target: String): JSONObject {
        val expectedExt = if (target.equals("exe", true)) ".exe" else ".apk"
        repeat(600) {
            delay(3000)
            val status = JSONObject(get("/build/status/$runId"))
            if (status.optString("status") == "completed") {
                if (status.optString("conclusion") != "success") throw IOException("Derleme başarısız oldu. Ayrıntılar: ${status.optString("runUrl")}")
                val artifactId = status.optLong("artifactId", 0L)
                if (artifactId <= 0L) throw IOException("Derleme tamamlandı ancak çıktı dosyası bulunamadı.")
                val archive = downloadBytes("/build/download/$artifactId")
                if (archive.isEmpty()) throw IOException("Derleme çıktısı boş geldi.")
                ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val filename = entry.name.substringAfterLast('/')
                        if (!entry.isDirectory && filename.lowercase().endsWith(expectedExt)) {
                            val output = ByteArrayOutputStream()
                            zip.copyTo(output)
                            val bytes = output.toByteArray()
                            if (bytes.size > 60 * 1024 * 1024) throw IOException("Derlenen dosya 60 MB sınırını aşıyor.")
                            val mime = if (expectedExt == ".apk") "application/vnd.android.package-archive" else "application/vnd.microsoft.portable-executable"
                            return JSONObject().apply {
                                put("success", true); put("provider", "GitHub Actions"); put("routing", "project-build")
                                put("answer", "Derleme başarıyla tamamlandı. $filename dosyasını aşağıdan indirebilirsin.")
                                put("files", JSONArray().put(JSONObject().apply {
                                    put("filename", filename); put("mimeType", mime); put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                                }))
                            }
                        }
                        zip.closeEntry()
                    }
                }
                throw IOException("Derleme arşivinde $expectedExt dosyası bulunamadı.")
            }
        }
        throw IOException("Derleme 30 dakika içinde tamamlanmadı. GitHub Actions üzerinden durumunu kontrol edebilirsin.")
    }
    suspend fun buildProject(sourceUrl: String, target: String, projectPath: String = "", entryFile: String = ""): JSONObject =
        post("/build/dispatch", JSONObject().apply {
            put("sourceUrl", sourceUrl); put("target", target)
            if (projectPath.isNotBlank()) put("projectPath", projectPath)
            if (entryFile.isNotBlank()) put("entryFile", entryFile)
        })
    suspend fun chat(message: String, provider: String = "gemini", apiProfiles: JSONArray = JSONArray(), attachments: JSONArray = JSONArray()): JSONObject =
        post("/chat", JSONObject().apply { put("message", message); put("provider", provider); put("apiProfiles", apiProfiles); put("attachments", attachments) })
    suspend fun applyCodeFixes(attachments: JSONArray, fixPlan: JSONObject): JSONObject =
        post("/code/fix/apply", JSONObject().apply {
            put("attachments", attachments)
            put("changes", fixPlan.optJSONArray("changes") ?: JSONArray())
        })
    suspend fun chat(messages: JSONArray): String {
        val transcript = buildString {
            for (i in 0 until messages.length()) {
                val item = messages.optJSONObject(i) ?: continue
                val role = item.optString("role", "user"); val content = item.optString("content", "")
                if (content.isNotBlank()) append(if (role == "assistant") "VT AI: " else "Kullanıcı: ").append(content).append("\n")
            }
        }
        return chat(transcript, "gemini").optString("answer")
    }
    suspend fun generateImage(prompt: String, size: String = "1024x1024"): JSONObject =
        post("/media/image", JSONObject().apply { put("prompt", prompt); put("size", size) })
    suspend fun generateVideo(prompt: String, duration: String = "10s"): String =
        post("/media/video", JSONObject().apply { put("prompt", prompt); put("duration", duration) }).optString("videoUrl", "")
    suspend fun generateAudio(text: String, voice: String = "asteria"): String =
        post("/media/audio", JSONObject().apply { put("text", text); put("voice", voice) }).optString("key", "")
    fun getImageUrl(key: String): String = "$baseUrl/media/download/$key"
    suspend fun createExcel(filename: String, sheets: JSONArray): JSONObject =
        postTo(fileBaseUrl, "/excel", JSONObject().apply { put("filename", filename); put("sheets", sheets); put("format", "xml") })
    suspend fun createWord(filename: String, title: String, paragraphs: List<String>): JSONObject =
        postTo(fileBaseUrl, "/word", JSONObject().apply { put("filename", filename); put("title", title); put("paragraphs", JSONArray(paragraphs)) })
    suspend fun aiGenerateFile(filename: String, topic: String, fileType: String): JSONObject =
        postTo(fileBaseUrl, "/ai-generate", JSONObject().apply { put("filename", filename); put("topic", topic); put("fileType", fileType) })
    suspend fun listFiles(): JSONArray = JSONObject(get("/files/list")).optJSONArray("files") ?: JSONArray()
    fun getFileUrl(key: String): String = "$baseUrl/files/download/$key"
    suspend fun search(query: String, limit: Int = 5): JSONArray =
        postTo(searchBaseUrl, "/search", JSONObject().apply { put("query", query); put("limit", limit) }).optJSONArray("results") ?: JSONArray()
    suspend fun searchAndSummarize(query: String): JSONObject =
        postTo(searchBaseUrl, "/search-and-summarize", JSONObject().apply { put("query", query); put("limit", 6) })
    suspend fun translate(text: String, source: String, target: String, method: String = "llm"): String =
        post("/translate", JSONObject().apply { put("text", text); put("source", source); put("target", target); put("method", method) }).optString("translated", "")
    suspend fun ask(question: String, model: String? = null): String =
        post("/qa", JSONObject().apply { put("question", question); if (model != null) put("model", model) }).optString("answer", "")
    suspend fun summarize(text: String): String =
        post("/qa/summarize", JSONObject().apply { put("text", text) }).optString("summary", "")
}