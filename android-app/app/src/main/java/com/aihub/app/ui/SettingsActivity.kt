package com.aihub.app.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import com.aihub.app.ApiConfigStore
import com.aihub.app.ApiProfile
import com.aihub.app.R

class SettingsActivity : AppCompatActivity() {
    private lateinit var panel: LinearLayout
    private lateinit var actions: LinearLayout
    private lateinit var tabs: LinearLayout
    private var section = "API"
    private var selected: ApiProfile? = null
    private var nameField: EditText? = null
    private var apiName: EditText? = null
    private var endpoint: EditText? = null
    private var model: EditText? = null
    private var apiKey: EditText? = null
    private var limit: EditText? = null
    private var used: EditText? = null
    private var renewal: EditText? = null
    private var enabled: CheckBox? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "VETA AI ASISTAN • SETTINGS"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setBackgroundColor(Color.rgb(221, 243, 250))
        }
        val heading = TextView(this).apply {
            text = "VETA AI ASISTAN"
            textSize = 20f
            setTextColor(Color.rgb(30, 55, 90))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        }
        root.addView(heading)
        tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        root.addView(tabs)
        val scroll = ScrollView(this).apply { isFillViewport = true }
        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(10), dp(10), dp(10))
            setBackgroundColor(Color.rgb(247, 250, 255))
        }
        scroll.addView(panel)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(actions)
        val back = Button(this).apply { text = "GERİ"; setOnClickListener { finish() } }
        root.addView(back)
        setContentView(root)
        drawTabs()
        drawSection()
        drawActions()
    }

    private fun drawTabs() {
        tabs.removeAllViews()
        listOf("API", "ALARM", "ARŞİV", "AI NAME").forEach { name ->
            val b = Button(this).apply {
                text = name
                textSize = 10f
                setPadding(dp(3), 0, dp(3), 0)
                setBackgroundColor(if (name == section) Color.rgb(184, 213, 245) else Color.rgb(225, 234, 246))
                setOnClickListener { section = name; selected = null; drawTabs(); drawSection(); drawActions() }
            }
            tabs.addView(b, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                if (tabs.childCount > 0) marginStart = dp(3)
            })
        }
    }

    private fun label(value: String) {
        panel.addView(TextView(this).apply {
            text = value
            textSize = 13f
            setTextColor(Color.rgb(45, 68, 103))
            setPadding(0, dp(8), 0, dp(5))
        })
    }

    private fun field(hintText: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT): EditText {
        val edit = EditText(this).apply {
            hint = hintText
            setText(value)
            inputType = type
            isSingleLine = true
            textSize = 14f
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        panel.addView(edit, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
        return edit
    }

    private fun drawSection() {
        panel.removeAllViews()
        apiName = null; endpoint = null; model = null; apiKey = null
        limit = null; used = null; renewal = null; enabled = null; nameField = null
        when (section) {
            "API" -> {
                label("KAYITLI API SERVİSLERİ  •  Düzenlemek için bir kayıt seçin")
                ApiConfigStore.get(this).forEach { profile ->
                    val total = profile.tokenLimit
                    val spent = profile.tokensUsed.coerceAtLeast(0)
                    val remaining = if (total > 0) (total - spent).coerceAtLeast(0) else -1L
                    val percent = if (total > 0) ((spent.toDouble() / total) * 100).toInt().coerceIn(0, 100) else 0
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(10).toFloat() }
                        setOnClickListener { selected = profile; drawSection(); drawActions() }
                    }
                    card.addView(TextView(this).apply {
                        text = (if (profile.enabled) "● ETKİN  " else "○ PASİF  ") + profile.name + " • " + profile.model
                        textSize = 14f; setTextColor(0xff263449.toInt())
                    })
                    card.addView(TextView(this).apply {
                        text = "Token limiti: " + if (total > 0) total.toString() else "Belirtilmedi"
                        text = text.toString() + "\\nKullanılan: " + spent + "\\nKalan: " + if (remaining >= 0) remaining.toString() else "Belirtilmedi"
                        text = text.toString() + "\\nKullanım: " + if (total > 0) percent.toString() + "%" else "Limit girilmedi"
                        text = text.toString() + "\\nYenilenme: " + if (profile.renewalDate.isBlank()) "Belirtilmedi" else profile.renewalDate
                        textSize = 12f; setTextColor(0xff596579.toInt())
                    })
                    card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100; progress = percent; visibility = if (total > 0) View.VISIBLE else View.GONE
                    }, LinearLayout.LayoutParams(-1, dp(8)))
                    panel.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                }
                label(if (selected == null) "YENİ API PROFİLİ" else "API PROFİLİNİ DÜZENLE")
                val p = selected
                apiName = field("Servis adı", p?.name.orEmpty())
                endpoint = field("Tam API adresi", p?.endpoint ?: "https://api.openai.com/v1/chat/completions", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
                model = field("Model adı", p?.model.orEmpty())
                apiKey = field("API anahtarı (değiştirmeyeceksen boş bırak)", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
                limit = field("Toplam token limiti", p?.tokenLimit?.takeIf { it > 0 }?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
                used = field("Harcanan token", p?.tokensUsed?.toString() ?: "0", InputType.TYPE_CLASS_NUMBER)
                renewal = field("Yenilenme tarihi (YYYY-AA-GG)", p?.renewalDate.orEmpty())
                enabled = CheckBox(this).apply { text = "Bu API etkin"; isChecked = p?.enabled ?: true }
                panel.addView(enabled)
                label("Kalan token: " + (p?.let { if (it.tokenLimit > 0) (it.tokenLimit - it.tokensUsed).coerceAtLeast(0).toString() else "Belirtilmedi" } ?: "Yeni profil"))
                label("Token kullanımı ve yenilenme tarihi manuel takip edilir.")
            }
            "ALARM" -> {
                label("ALARM VE HATIRLATICILAR")
                label("Alarm ayarları bu görüntüleyicide doğrudan düzenlenir.")
                actionButton("MÜZİK SEÇ") { startActivity(Intent(this, ChatActivity::class.java).putExtra("open_alarm_settings", true)) }
                label("Kayıtlı hatırlatıcıları yönetmek ve ses seviyesini değiştirmek için üstteki müzik seçimi yerine mevcut alarm yönetim ekranı kullanılabilir.")
            }
            "ARŞİV" -> {
                val files = com.aihub.app.archive.ArchiveStore.files(this)
                val total = files.sumOf { it.length() }
                label("ARŞİV • " + files.size + " DOSYA • " + android.text.format.Formatter.formatShortFileSize(this, total))
                if (files.isEmpty()) label("Arşivde henüz dosya yok.")
                files.forEach { file ->
                    val item = TextView(this).apply {
                        text = "📄 " + file.name + "\\n" + android.text.format.Formatter.formatShortFileSize(this@SettingsActivity, file.length())
                        textSize = 14f; setTextColor(Color.rgb(45,68,103)); setPadding(dp(10),dp(10),dp(10),dp(10))
                        setOnClickListener {
                            startActivity(Intent(this@SettingsActivity, FileActivity::class.java).putExtra("file_path", file.absolutePath))
                        }
                    }
                    panel.addView(item, LinearLayout.LayoutParams(-1,-2).apply { bottomMargin = dp(5) })
                }
            }
            "AI NAME" -> {
                label("ASİSTANIN ADI")
                val current = getSharedPreferences("vt_ai_identity", MODE_PRIVATE).getString("assistant_name", "").orEmpty()
                nameField = field("Asistanın adı", current)
                label("Burada belirlediğin isim uygulamada ve sesli komutlarda kullanılabilir.")
            }
        }
    }

    private fun actionButton(textValue: String, action: () -> Unit) {
        val b = Button(this).apply { text = textValue; setOnClickListener { action() } }
        panel.addView(b, LinearLayout.LayoutParams(-1, -2))
    }

    private fun action(textValue: String, action: () -> Unit) {
        val b = Button(this).apply {
            text = textValue
            textSize = 10f
            setPadding(dp(3), 0, dp(3), 0)
            setOnClickListener { action() }
        }
        actions.addView(b, LinearLayout.LayoutParams(0, dp(46), 1f).apply {
            if (actions.childCount > 0) marginStart = dp(3)
        })
    }

    private fun drawActions() {
        actions.removeAllViews()
        when (section) {
            "API" -> {
                action("GÜNCELLE") { saveApi() }
                action("İPTAL") { selected = null; drawSection(); drawActions() }
                action("SİL") {
                    val p = selected
                    if (p == null) {
                        apiName?.setText(""); model?.setText(""); apiKey?.setText("")
                    } else {
                        ApiConfigStore.save(this, ApiConfigStore.get(this).filterNot { it.id == p.id })
                        selected = null; drawSection(); drawActions()
                    }
                }
                action("EKLE") { selected = null; drawSection(); drawActions() }
            }
            "AI NAME" -> {
                action("GÜNCELLE") {
                    getSharedPreferences("vt_ai_identity", MODE_PRIVATE).edit()
                        .putString("assistant_name", nameField?.text?.toString()?.trim().orEmpty()).apply()
                    Toast.makeText(this, "Asistan adı kaydedildi.", Toast.LENGTH_SHORT).show()
                }
                action("İPTAL") { nameField?.setText(getSharedPreferences("vt_ai_identity", MODE_PRIVATE).getString("assistant_name", "")) }
                action("SİL") {
                    getSharedPreferences("vt_ai_identity", MODE_PRIVATE).edit().remove("assistant_name").apply()
                    nameField?.setText("")
                }
                action("EKLE") { nameField?.setText("") }
            }
            else -> { /* ALARM ve ARŞİV içerikleri doğrudan görüntüleyicide gösterilir. */ }
        }
    }

    private fun saveApi() {
        val n = apiName?.text?.toString()?.trim().orEmpty()
        val url = endpoint?.text?.toString()?.trim().orEmpty()
        val m = model?.text?.toString()?.trim().orEmpty()
        val key = apiKey?.text?.toString()?.trim().orEmpty().ifBlank { selected?.apiKey.orEmpty() }
        val total = limit?.text?.toString()?.toLongOrNull() ?: 0L
        val spent = used?.text?.toString()?.toLongOrNull() ?: 0L
        if (n.isBlank() || m.isBlank() || key.isBlank() || !url.startsWith("https://") || !url.contains("/chat/completions") || total < 0 || spent < 0) {
            Toast.makeText(this, "API bilgilerini kontrol edin.", Toast.LENGTH_LONG).show()
            return
        }
        val id = selected?.id ?: java.util.UUID.randomUUID().toString()
        val all = ApiConfigStore.get(this).filterNot { it.id == id }.map {
            if (enabled?.isChecked == true) it.copy(enabled = false) else it
        }.toMutableList()
        all.add(ApiProfile(id, n, url, m, key, enabled?.isChecked ?: true, total, spent, renewal?.text?.toString().orEmpty()))
        ApiConfigStore.save(this, all)
        selected = null
        drawSection(); drawActions()
        Toast.makeText(this, "API profili kaydedildi.", Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
