package com.aihub.app.archive

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ArchiveStore {
    fun directory(context: Context): File = File(context.filesDir, "vt_ai_archive").apply { mkdirs() }

    fun save(context: Context, filename: String, bytes: ByteArray): File {
        val dir = directory(context)
        val clean = filename.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").ifBlank { "VT-AI-dosyasi" }
        var target = File(dir, clean)
        if (target.exists()) {
            val base = clean.substringBeforeLast('.', clean)
            val ext = clean.substringAfterLast('.', "").let { if (it == clean) "" else ".$it" }
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            target = File(dir, "${base}_${stamp}${ext}")
            var suffix = 2
            while (target.exists()) target = File(dir, "${base}_${stamp}_${suffix++}${ext}")
        }
        target.writeBytes(bytes)
        return target
    }

    fun files(context: Context): List<File> =
        directory(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
}
