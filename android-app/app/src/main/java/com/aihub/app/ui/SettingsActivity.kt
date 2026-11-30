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
import com.aihub.app.TokenBudget
import com.aihub.app.ApiClient
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.json.JSONObject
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
    private val alarmMusicPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val target = java.io.File(filesDir, "veta_alarm_music.mp3")
                contentResolver.openInputStream(uri)?.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                com.aihub.app.reminders.ReminderStore.setMusicUri(this, android.net.Uri.fromFile(target).toString())
                Toast.makeText(this, "Alarm müziği kaydedildi.", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Müzik kaydedilemedi: " + e.message, Toast.LENGTH_LONG).show()
            }
        }
    }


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


    private fun loadServerApiCards() {
        lifecycleScope.launch {
            try {
                val health = JSONObject(ApiClient.get("/health"))
                val providers = health.optJSONArray("configuredProviders") ?: org.json.JSONArray()
                panel.addView(TextView(this@SettingsActivity).apply {
                    text = "SUNUCUDA YÜKLÜ API SERVİSLERİ"
                    textSize = 13f
                    setTextColor(Color.rgb(45, 68, 103))
                    setPadding(0, dp(12), 0, dp(6))
                }, 0)
                for (i in 0 until providers.length()) {
                    val provider = providers.optString(i).trim()
                    if (provider.isBlank()) continue
                    val budget = ApiConfigStore.getBudgets(this@SettingsActivity).firstOrNull { it.provider.equals(provider, true) }
                    val total = budget?.tokenLimit ?: 0L
                    val measured = ApiConfigStore.getUsage(this@SettingsActivity).firstOrNull { it.provider.equals(provider, true) }
                    val spent = measured?.totalTokens ?: (budget?.tokensUsed ?: 0L)
                    val remaining = if (total > 0L) (total - spent).coerceAtLeast(0L) else -1L
                    val percent = if (total > 0L) ((spent.toDouble() / total) * 100).toInt().coerceIn(0, 100) else 0
                    val card = LinearLayout(this@SettingsActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(10), dp(8), dp(10), dp(8))
                        background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(10).toFloat() }
                        setOnClickListener { editServerBudget(provider) }
                    }
                    card.addView(TextView(this@SettingsActivity).apply {
                        text = "● ANAHTARI DOĞRULANDI  " + (if (provider.equals("openrouter", true)) "OPENROUTER" else provider.uppercase())
                        textSize = 14f
                        setTextColor(0xff263449.toInt())
                    })
                    card.addView(TextView(this@SettingsActivity).apply {
                        text = "Token limiti: " + (if (total > 0L) total.toString() else "Tanımlanmadı") +
                            "\nKullanılan: " + spent +
                            "\nKalan: " + (if (remaining >= 0L) remaining.toString() else "Tanımlanmadı") +
                            "\nKullanım: " + (if (total > 0L) "$percent%" else "Limit girilmedi") +
                            "\nYenilenme: " + (budget?.renewalDate?.ifBlank { "Belirtilmedi" } ?: "Belirtilmedi") +
                            "\nToken bilgilerini düzenlemek için dokun"
                        textSize = 12f
                        setTextColor(0xff596579.toInt())
                    })
                    if (total > 0L) card.addView(ProgressBar(this@SettingsActivity, null, android.R.attr.progressBarStyleHorizontal).apply {
                        max = 100
                        progress = percent
                    }, LinearLayout.LayoutParams(-1, dp(8)))
                    panel.addView(card, 0, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                }
                if (providers.length() == 0) panel.addView(TextView(this@SettingsActivity).apply {
                    text = "Sunucuda anahtarı doğrulanmış API bulunamadı. Kayıtlı özel API profilleriniz aşağıda görünür."
                    setTextColor(Color.DKGRAY)
                }, 0)
            } catch (e: Exception) {
                panel.addView(TextView(this@SettingsActivity).apply {
                    text = "Sunucu API listesi alınamadı: " + (e.localizedMessage ?: "Bağlantı hatası")
                    setTextColor(Color.RED)
                }, 0)
            }
        }
    }

    private fun editServerBudget(provider: String) {
        val old = ApiConfigStore.getBudgets(this).firstOrNull { it.provider.equals(provider, true) }
        val form = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0) }
        fun input(hintText: String, value: String, type: Int): EditText {
            val edit = EditText(this).apply { hint = hintText; setText(value); inputType = type; isSingleLine = true }
            form.addView(edit)
            return edit
        }
        val total = input("Toplam token limiti", old?.tokenLimit?.toString().orEmpty(), InputType.TYPE_CLASS_NUMBER)
        val spent = input("Kullanılan token", old?.tokensUsed?.toString() ?: "0", InputType.TYPE_CLASS_NUMBER)
        val date = input("Yenilenme tarihi (YYYY-AA-GG)", old?.renewalDate.orEmpty(), InputType.TYPE_CLASS_TEXT)
        android.app.AlertDialog.Builder(this)
            .setTitle(provider.uppercase() + " • Token bilgileri")
            .setView(form)
            .setPositiveButton("Kaydet") { _, _ ->
                val limitValue = total.text.toString().toLongOrNull() ?: 0L
                val usedValue = spent.text.toString().toLongOrNull() ?: 0L
                if (limitValue < 0L || usedValue < 0L) {
                    Toast.makeText(this, "Token değerleri negatif olamaz.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val budgets = ApiConfigStore.getBudgets(this).filterNot { it.provider.equals(provider, true) }.toMutableList()
                budgets.add(TokenBudget(provider, limitValue, usedValue, date.text.toString().trim()))
                ApiConfigStore.saveBudgets(this, budgets)
                drawSection()
                Toast.makeText(this, "Token bilgileri kaydedildi.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("İptal", null)
            .show()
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
                label("Otomatik ölçüm yalnızca VETA AI üzerinden yapılan ve sağlayıcının token kullanım bilgisi döndürdüğü istekleri kapsar. Sağlayıcı hesabındaki toplam fatura/kredi bilgisi ve yenilenme tarihi için sağlayıcı paneli esas alınır.")
                loadServerApiCards()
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
                panel.addView(Button(this).apply { text = "MÜZİK DOSYASI SEÇ"; setOnClickListener { alarmMusicPicker.launch(arrayOf("audio/*")) } })
                label("ALARM SES SEVİYESİ")
                val volumeLabel = TextView(this).apply { text = "Ses seviyesi: %" + com.aihub.app.reminders.ReminderStore.getVolume(this@SettingsActivity) }
                val volume = SeekBar(this).apply { max = 100; progress = com.aihub.app.reminders.ReminderStore.getVolume(this@SettingsActivity) }
                volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { volumeLabel.text = "Ses seviyesi: %" + progress }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) {}
                })
                panel.addView(volumeLabel); panel.addView(volume)
                panel.addView(Button(this).apply { text = "SES SEVİYESİNİ KAYDET"; setOnClickListener {
                    com.aihub.app.reminders.ReminderStore.setVolume(this@SettingsActivity, volume.progress)
                    Toast.makeText(this@SettingsActivity, "Ses seviyesi kaydedildi.", Toast.LENGTH_SHORT).show()
                }})
                val reminders = com.aihub.app.reminders.ReminderStore.getAll(this)
                label("KAYITLI HATIRLATICILAR: " + reminders.length())
                for (i in 0 until reminders.length()) {
                    val item = reminders.optJSONObject(i) ?: continue
                    val id = item.optInt("id")
                    val msg = item.optString("message", "Hatırlatma")
                    val at = item.optLong("at")
                    val date = if (at > 0L) java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale("tr","TR")).format(java.util.Date(at)) else "Tarih bilinmiyor"
                    panel.addView(TextView(this).apply {
                        text = "⏰ " + date + "\\n" + msg + "   ✕"
                        textSize = 13f; setTextColor(Color.rgb(45,68,103)); setPadding(dp(8),dp(9),dp(8),dp(9))
                        setOnClickListener {
                            com.aihub.app.reminders.ReminderStore.remove(this@SettingsActivity, id)
                            drawSection()
                        }
                    })
                }
                panel.addView(Button(this).apply { text = "TÜM HATIRLATICILARI SİL"; setOnClickListener {
                    com.aihub.app.reminders.ReminderStore.removeAll(this@SettingsActivity); drawSection()
                }})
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

// API usage dashboard build verification
