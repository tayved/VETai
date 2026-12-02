package com.aihub.app.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object ArchiveStore {
    private const val PREFS = "veta_archive"
    private const val KEY = "records"

    fun add(context: Context, category: String, action: String, fileName: String = "", storedFile: String = "") {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = JSONArray(prefs.getString(KEY, "[]") ?: "[]")
        val item = JSONObject().apply {
            put("id", System.currentTimeMillis().toString() + old.length())
            put("time", System.currentTimeMillis())
            put("category", category)
            put("action", action)
            put("fileName", fileName)
            put("storedFile", storedFile)
        }
        val updated = JSONArray().apply {
            put(item)
            for (i in 0 until old.length()) put(old.getJSONObject(i))
        }
        prefs.edit().putString(KEY, updated.toString()).apply()
    }

    fun saveFile(context: Context, category: String, fileName: String, bytes: ByteArray, action: String): String {
        require(bytes.isNotEmpty()) { "Arşive boş dosya kaydedilemez." }
        val directory = File(context.filesDir, "veta_archive").apply { if (!exists()) mkdirs() }
        val safeName = fileName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val stored = File(directory, "${System.currentTimeMillis()}_$safeName")
        stored.writeBytes(bytes)
        if (!stored.exists() || stored.length() != bytes.size.toLong()) {
            stored.delete()
            throw IllegalStateException("Arşiv dosyası doğrulanamadı.")
        }
        add(context, category, action, fileName, stored.name)
        return stored.name
    }

    fun records(context: Context): JSONArray {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    fun file(context: Context, storedName: String): File = File(File(context.filesDir, "veta_archive"), storedName)

    fun delete(context: Context, id: String) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val old = records(context)
        val updated = JSONArray()
        for (i in 0 until old.length()) {
            val item = old.getJSONObject(i)
            if (item.optString("id") == id) {
                val stored = item.optString("storedFile")
                if (stored.isNotBlank()) file(context, stored).delete()
            } else updated.put(item)
        }
        prefs.edit().putString(KEY, updated.toString()).apply()
    }
}
