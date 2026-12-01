package com.aihub.app.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class ProjectActivity : AppCompatActivity() {

    private data class Node(
        val name: String,
        val description: String = "",
        val children: List<Node> = emptyList(),
        val required: Boolean = true
    )

    private val projectTree = Node("MyAndroidApp/", "Android uygulamasının proje kök dizini", listOf(
        Node(".github/", "GitHub Actions gibi otomatik derleme iş akışları", listOf(
            Node("workflows/", "CI/CD iş akışları", listOf(
                Node("android.yml", "Projeyi GitHub üzerinde derleyen YAML iş akışı")
            ))
        ), false),
        Node("gradle/", "Gradle derleme sistemi dosyaları", listOf(
            Node("wrapper/", "Projeyi aynı Gradle sürümüyle derlemek için", listOf(
                Node("gradle-wrapper.jar", "Gradle Wrapper çalıştırıcısı"),
                Node("gradle-wrapper.properties", "Kullanılacak Gradle sürümü ve indirme adresi")
            ))
        )),
        Node("app/", "Uygulamanın ana modülü", listOf(
            Node("src/", "Kaynak kodları ve uygulama kaynakları", listOf(
                Node("main/", "Telefona kurulacak uygulamanın ana kaynakları", listOf(
                    Node("AndroidManifest.xml", "Uygulama adı, ana ekran, izinler ve bileşen tanımları"),
                    Node("java/ veya kotlin/", "Kotlin/Java uygulama kodları", listOf(
                        Node("com/example/myapp/", "Paket dizini", listOf(
                            Node("MainActivity.kt", "Uygulamanın açılış ekranı ve ana giriş noktası")
                        ))
                    )),
                    Node("res/", "Ekran tasarımları, görseller, simgeler ve metin kaynakları", listOf(
                        Node("drawable/", "Şekiller ve arayüz görselleri"),
                        Node("mipmap-*/", "Uygulama başlatıcı simgeleri"),
                        Node("layout/", "XML ekran tasarımları"),
                        Node("values/", "strings.xml, colors.xml, themes.xml gibi ortak değerler"),
                        Node("xml/", "Yedekleme, dosya sağlayıcı ve diğer XML yapılandırmaları"),
                        Node("font/ ve raw/", "İsteğe bağlı yazı tipleri ve ham kaynak dosyaları", required = false)
                    )),
                    Node("assets/", "Uygulama içinde dosya yolu ile okunacak ham varlıklar", required = false),
                    Node("jniLibs/", "Gerekirse yerel .so kütüphaneleri", required = false)
                )),
                Node("test/", "Yerel JVM birim testleri", listOf(
                    Node("java/ veya kotlin/", "Test sınıfları")
                ), false),
                Node("androidTest/", "Gerçek cihaz veya emülatör testleri", listOf(
                    Node("java/ veya kotlin/", "Enstrümantasyon test sınıfları")
                ), false)
            )),
            Node("build.gradle.kts", "Uygulama modülünün SDK, sürüm ve bağımlılık ayarları"),
            Node("proguard-rules.pro", "R8/ProGuard küçültme ve koruma kuralları", required = false)
        )),
        Node("build.gradle.kts", "Proje genelindeki Gradle eklentileri"),
        Node("settings.gradle.kts", "Proje adı ve dahil edilen modüller (ör. :app)"),
        Node("gradle.properties", "Gradle ve Android derleme seçenekleri"),
        Node("gradlew", "Linux/macOS için Gradle Wrapper komutu"),
        Node("gradlew.bat", "Windows için Gradle Wrapper komutu"),
        Node(".gitignore", "Derleme çıktıları ve yerel dosyaları Git dışında tutar"),
        Node("README.md", "Proje açıklaması ve derleme talimatları"),
        Node("local.properties", "Yerel Android SDK yolu; kişisel bilgisayarda oluşur, genellikle Git'e eklenmez", required = false)
    ))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "PROJE DİZİNİ"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(16))
            setBackgroundColor(0xFFEAF3FA.toInt())
        }
        val heading = TextView(this).apply {
            text = "ÖRNEK ANDROID UYGULAMA PROJESİ"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(0xFF18324D.toInt())
            setPadding(dp(4), dp(8), dp(4), dp(8))
        }
        root.addView(heading)
        val info = TextView(this).apply {
            text = "Klasörlere dokunarak içeriğini açıp kapatabilirsiniz. ✓ temel yapı için gerekli   • önerilen/isteğe bağlı"
            textSize = 13f
            setTextColor(0xFF43566B.toInt())
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        root.addView(info)
        val scroll = ScrollView(this)
        val treeContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(12))
            setBackgroundColor(android.graphics.Color.WHITE)
        }
        scroll.addView(treeContainer)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val back = TextView(this).apply {
            text = "‹  SOHBETE DÖN"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(0xFF18324D.toInt())
            setBackgroundColor(0xFFCDE3F5.toInt())
            setPadding(dp(12), dp(14), dp(12), dp(14))
            setOnClickListener { finish() }
        }
        val backParams = LinearLayout.LayoutParams(-1, dp(50))
        backParams.topMargin = dp(10)
        root.addView(back, backParams)
        setContentView(root)
        renderNode(treeContainer, projectTree, 0, true)
    }

    private fun renderNode(parent: LinearLayout, node: Node, depth: Int, expanded: Boolean) {
        val isFolder = node.children.isNotEmpty() || node.name.endsWith("/")
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4 + depth * 13), dp(7), dp(4), dp(7))
            setBackgroundColor(if (depth == 0) 0xFFEAF3FA.toInt() else android.graphics.Color.WHITE)
        }
        val title = TextView(this).apply {
            text = (if (isFolder) "📁  " else "📄  ") + node.name +
                if (node.required) "   ✓" else "   •"
            textSize = 14f
            setTextColor(if (node.required) 0xFF18324D.toInt() else 0xFF657789.toInt())
            if (depth == 0 || isFolder) setTypeface(null, Typeface.BOLD)
        }
        row.addView(title)
        if (node.description.isNotBlank()) {
            val description = TextView(this).apply {
                text = node.description
                textSize = 11f
                setTextColor(0xFF718096.toInt())
                setPadding(dp(28), dp(2), dp(4), 0)
            }
            row.addView(description)
        }
        parent.addView(row)
        if (node.children.isNotEmpty()) {
            val children = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            parent.addView(children)
            node.children.forEach { child -> renderNode(children, child, depth + 1, true) }
            title.text = "📂  " + node.name + if (node.required) "   ✓" else "   •"
            title.setOnClickListener {
                val show = children.visibility != View.VISIBLE
                children.visibility = if (show) View.VISIBLE else View.GONE
                title.text = (if (show) "📂  " else "📁  ") + node.name +
                    if (node.required) "   ✓" else "   •"
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
