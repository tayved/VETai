package com.aihub.app

import android.util.Base64
import com.aihub.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

object ApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build()
    private val baseUrl = BuildConfig.API_BASE_URL

    private suspend fun post(path: String, json: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val body = json.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val request = Request.Builder().url("$baseUrl$path").post(body).build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val result = try { JSONObject(raw) } catch (_: Exception) {
                throw IOException("HTTP ${response.code}: Sunucu geçerli yanıt döndürmedi.")
            }
            if (!response.isSuccessful || !result.optBoolean("success", true)) {
                val detail = result.optString("details")
                val message = result.optString("error").ifBlank { "Derleme isteği başarısız." }
                throw IOException("HTTP ${response.code}: $message" + if (detail.isNotBlank()) "\n$detail" else "")
            }
            result
        }
    }

    suspend fun startApkBuild(filename: String, bytes: ByteArray): JSONObject {
        val attachments = JSONArray().put(JSONObject().apply {
            put("name", filename)
            put("mimeType", "application/zip")
            put("size", bytes.size)
            put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
        })
        return post("/chat", JSONObject().apply {
            put("message", "APK olarak derle")
            put("provider", "auto")
            put("apiProfiles", JSONArray())
            put("attachments", attachments)
        })
    }

    suspend fun waitForApk(runId: Long): JSONObject {
        repeat(600) {
            delay(3000)
            val status = getJson("/build/status/$runId")
            if (status.optString("status") == "completed") {
                if (status.optString("conclusion") != "success") {
                    throw IOException("Derleme başarısız oldu. Ayrıntılar: ${status.optString("runUrl")}")
                }
                val artifactId = status.optLong("artifactId", 0L)
                if (artifactId <= 0L) throw IOException("Derleme tamamlandı ancak APK çıktısı bulunamadı.")
                val archive = downloadBytes("/build/download/$artifactId")
                if (archive.isEmpty()) throw IOException("GitHub derleme arşivi boş geldi.")
                ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val filename = entry.name.substringAfterLast('/')
                        if (!entry.isDirectory && filename.endsWith(".apk", true)) {
                            val output = ByteArrayOutputStream()
                            zip.copyTo(output)
                            val apk = output.toByteArray()
                            if (apk.size > 150 * 1024 * 1024) throw IOException("APK dosyası 150 MB sınırını aşıyor.")
                            return JSONObject().apply {
                                put("filename", filename)
                                put("data", Base64.encodeToString(apk, Base64.NO_WRAP))
                                put("answer", "Derleme başarıyla tamamlandı. APK dosyası hazır.")
                            }
                        }
                        zip.closeEntry()
                    }
                }
                throw IOException("GitHub arşivinde APK dosyası bulunamadı.")
            }
        }
        throw IOException("Derleme 30 dakika içinde tamamlanmadı. Daha sonra tekrar kontrol edin.")
    }

    private suspend fun getJson(path: String): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException("Derleme durumu alınamadı (HTTP ${response.code}): ${raw.take(500)}")
            JSONObject(raw)
        }
    }

    private suspend fun downloadBytes(path: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("$baseUrl$path").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("APK indirme isteği başarısız (HTTP ${response.code}).")
            response.body?.bytes() ?: ByteArray(0)
        }
    }
}
