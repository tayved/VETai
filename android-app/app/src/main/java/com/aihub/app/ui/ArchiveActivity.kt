package com.aihub.app.ui

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ArchiveActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var search: EditText
    private var filter = "Tümü"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "ARŞİV"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(14))
            setBackgroundColor(0xFFEAF3FA.toInt())
        }
        val heading = TextView(this).apply {
            text = "İŞLEM VE DOSYA ARŞİVİ"
            textSize = 19f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFF18324D.toInt())
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(12))
        }
        root.addView(heading)
        search = EditText(this).apply {
            hint = "Dosya adı veya işlem ara"
            setSingleLine(true)
            setTextColor(0xFF18324D.toInt())
            setBackgroundColor(android.graphics.Color.WHITE)
            setPadding(dp(12), 0, dp(12), 0)
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(48)))
        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        listOf("Tümü", "Yüklenen", "Alınan", "İşlemler").forEach { label ->
            val button = TextView(this).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(0xFF18324D.toInt())
                setPadding(dp(8), dp(10), dp(8), dp(10))
                setBackgroundColor(if (label == filter) 0xFFCDE3F5.toInt() else 0xFFFFFFFF.toInt())
                setOnClickListener { filter = label; render() }
            }
            val params = LinearLayout.LayoutParams(0, dp(42), 1f)
            params.setMargins(dp(2), 0, dp(2), 0)
            filters.addView(button, params)
        }
        root.addView(filters)
        val scroll = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val back = TextView(this).apply {
            text = "‹  SOHBETE DÖN"
            textSize = 15f
            gravity = Gravity.CENTER
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFF18324D.toInt())
            setBackgroundColor(0xFFCDE3F5.toInt())
            setPadding(0, dp(13), 0, dp(13))
            setOnClickListener { finish() }
        }
        val backParams = LinearLayout.LayoutParams(-1, dp(50))
        backParams.topMargin = dp(10)
        root.addView(back, backParams)
        setContentView(root)
        search.addTextChangedListener(SimpleTextWatcher { render() })
        render()
    }

    private fun render() {
        if (!::list.isInitialized) return
        list.removeAllViews()
        val query = search.text.toString().trim().lowercase(Locale.ROOT)
        val records = ArchiveStore.records(this)
        var shown = 0
        for (i in 0 until records.length()) {
            val item = records.optJSONObject(i) ?: continue
            val category = item.optString("category")
            if (filter == "Yüklenen" && category != "Yüklenen") continue
            if (filter == "Alınan" && category != "Alınan") continue
            if (filter == "İşlemler" && category != "İşlem" && category != "Hata") continue
            val name = item.optString("fileName")
            val action = item.optString("action")
            if (query.isNotBlank() && !name.lowercase(Locale.ROOT).contains(query) &&
                !action.lowercase(Locale.ROOT).contains(query)) continue
            list.addView(recordCard(item))
            shown++
        }
        if (shown == 0) {
            val empty = TextView(this).apply {
                text = if (records.length() == 0) "Henüz arşiv kaydı yok. ZIP seçtiğinizde ve derleme yaptığınızda kayıtlar burada tutulacak."
                    else "Aramanızla eşleşen kayıt bulunamadı."
                textSize = 14f
                setTextColor(0xFF526477.toInt())
                gravity = Gravity.CENTER
                setPadding(dp(20), dp(36), dp(20), dp(36))
            }
            list.addView(empty)
        }
    }

    private fun recordCard(item: JSONObject): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        val category = item.optString("category")
        val fileName = item.optString("fileName")
        val title = TextView(this).apply {
            text = (if (category == "Yüklenen") "📤  " else if (category == "Alınan") "📥  " else "📋  ") +
                (fileName.ifBlank { category })
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFF18324D.toInt())
        }
        val date = SimpleDateFormat("dd.MM.yyyy  HH:mm:ss", Locale.getDefault())
            .format(Date(item.optLong("time")))
        val details = TextView(this).apply {
            text = item.optString("action") + "\n" + date
            textSize = 12f
            setTextColor(0xFF526477.toInt())
            setPadding(0, dp(5), 0, dp(7))
        }
        card.addView(title)
        card.addView(details)
        val stored = item.optString("storedFile")
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (stored.isNotBlank() && ArchiveStore.file(this@ArchiveActivity, stored).exists()) {
            val share = actionText("DOSYAYI PAYLAŞ") {
                val file = ArchiveStore.file(this@ArchiveActivity, stored)
                val uri: Uri = FileProvider.getUriForFile(this@ArchiveActivity, "$packageName.fileprovider", file)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = if (file.name.endsWith(".apk")) "application/vnd.android.package-archive"
                        else if (file.name.endsWith(".zip")) "application/zip" else "*/*"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(intent, "Dosyayı paylaş"))
            }
            actions.addView(share, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        val delete = actionText("KAYDI SİL") {
            AlertDialog.Builder(this).setMessage("Bu arşiv kaydı ve arşivdeki kopyası silinsin mi?")
                .setNegativeButton("VAZGEÇ", null)
                .setPositiveButton("SİL") { _, _ -> ArchiveStore.delete(this, item.optString("id")); render() }
                .show()
        }
        val delParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        delParams.setMargins(dp(6), 0, 0, 0)
        actions.addView(delete, delParams)
        card.addView(actions)
        val outer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(8)) }
        outer.addView(card)
        return outer
    }

    private fun actionText(label: String, click: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 11f
        gravity = Gravity.CENTER
        setTypeface(null, Typeface.BOLD)
        setTextColor(0xFF18324D.toInt())
        setBackgroundColor(0xFFEAF3FA.toInt())
        setOnClickListener { click() }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
