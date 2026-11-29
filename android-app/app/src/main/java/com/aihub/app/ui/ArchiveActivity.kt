package com.aihub.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import com.aihub.app.archive.ArchiveStore
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class ArchiveActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var allFiles: List<File> = emptyList()
    private var selectedCategory = "Tümü"
    private lateinit var info: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Dosya Arşivi"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(android.graphics.Color.rgb(243, 246, 251))
        }
        search = EditText(this).apply {
            hint = "Dosyalarda ara"
            setSingleLine(true)
            setCompoundDrawablesWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2))
        val filters = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Tümü", "Belgeler", "PDF", "Görseller", "Ses", "Video", "Diğer").forEach { category ->
            val chip = TextView(this).apply {
                text = category; textSize = 12f
                setPadding(dp(14), dp(8), dp(14), dp(8))
                isClickable = true; isFocusable = true
                setOnClickListener { selectedCategory = category; render(search.text?.toString().orEmpty()) }
            }
            filterRow.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(6) })
        }
        filters.addView(filterRow)
        root.addView(filters, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        info = TextView(this).apply {
            text = "VT AI ile oluşturduğun veya düzenlediğin dosyalar burada saklanır."
            textSize = 12f; setTextColor(0xff667085.toInt()); setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(info)
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render(s?.toString().orEmpty()) }
            override fun afterTextChanged(s: Editable?) {}
        })
        refresh()
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        allFiles = ArchiveStore.files(this)
        render(search.text?.toString().orEmpty())
    }

    private fun render(query: String) {
        list.removeAllViews()
        val filtered = allFiles.filter { file -> file.name.contains(query, ignoreCase = true) && (selectedCategory == "Tümü" || category(file) == selectedCategory) }
        val totalBytes = allFiles.sumOf { it.length() }
        info.text = "${allFiles.size} dosya  •  ${android.text.format.Formatter.formatShortFileSize(this, totalBytes)} kullanılıyor"
        if (filtered.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (allFiles.isEmpty()) "Arşiv henüz boş. VT AI ile bir dosya oluşturduğunda veya düzenlediğinde burada görünecek." else "Bu kategori veya aramayla eşleşen dosya bulunamadı."
                textSize = 15f
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(36), dp(20), dp(36))
                setTextColor(0xff667085.toInt())
            }
            list.addView(empty)
            return
        }
        filtered.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.WHITE)
                    cornerRadius = dp(14).toFloat()
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { openFile(file) }
                setOnLongClickListener { confirmDelete(file); true }
            }
            val title = TextView(this).apply {
                text = "${icon(file.name)}  ${file.name}"
                textSize = 15f
                setTextColor(0xff263449.toInt())
            }
            val detail = TextView(this).apply {
                text = "${android.text.format.Formatter.formatShortFileSize(this@ArchiveActivity, file.length())}  •  ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale("tr", "TR")).format(Date(file.lastModified()))}\nAçmak için dokun • Silmek için basılı tut"
                textSize = 11f
                setTextColor(0xff778196.toInt())
                setPadding(0, dp(5), 0, 0)
            }
            row.addView(title)
            row.addView(detail)
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun openFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) {
            Toast.makeText(this, "Bu dosyayı açabilecek bir uygulama bulunamadı.", Toast.LENGTH_LONG).show()
        }
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this)
            .setTitle("Dosya silinsin mi?")
            .setMessage(file.name)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                if (file.delete()) Toast.makeText(this, "Dosya arşivden silindi.", Toast.LENGTH_SHORT).show()
                refresh()
            }.show()
    }

    private fun category(file: File): String = when (file.extension.lowercase(Locale.ROOT)) {
        "pdf" -> "PDF"
        "doc", "docx", "odt", "rtf", "xls", "xlsx", "csv", "ods", "ppt", "pptx", "odp", "txt", "md" -> "Belgeler"
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> "Görseller"
        "mp3", "wav", "m4a", "aac", "ogg", "flac" -> "Ses"
        "mp4", "mov", "webm", "avi", "mkv" -> "Video"
        else -> "Diğer"
    }

    private fun icon(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
        "pdf" -> "📕"
        "doc", "docx", "odt", "rtf" -> "📘"
        "xls", "xlsx", "csv", "ods" -> "📗"
        "ppt", "pptx", "odp" -> "📙"
        "jpg", "jpeg", "png", "gif", "webp", "bmp" -> "🖼️"
        "mp3", "wav", "m4a", "aac", "ogg", "flac" -> "🎵"
        "mp4", "mov", "webm", "avi", "mkv" -> "🎬"
        "zip", "rar", "7z" -> "🗜️"
        else -> "📄"
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
