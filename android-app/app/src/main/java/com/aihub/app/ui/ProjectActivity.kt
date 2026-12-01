package com.aihub.app.ui

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
                Node("android.yml", "Projeyi GitHub üzerinde derleyen YAML iş akışı", required = false)
            ), false)
        ), false),
        Node("gradle/", "Gradle derleme sistemi dosyaları", listOf(
            Node("wrapper/", "Sabit Gradle sürümüyle derleme (önerilir)", listOf(
                Node("gradle-wrapper.jar", "Gradle Wrapper çalıştırıcısı", required = false),
                Node("gradle-wrapper.properties", "Kullanılacak Gradle sürümü", required = false)
            ), false)
        ), false),
        Node("app/", "Uygulamanın ana modülü", listOf(
            Node("src/", "Kaynak kodları", listOf(
                Node("main/", "Telefona kurulacak uygulamanın kaynakları", listOf(
                    Node("AndroidManifest.xml", "Uygulama kimliği, ana ekran ve izinler"),
                    Node("java/ veya kotlin/", "Kotlin/Java uygulama kodları", listOf(
                        Node("com/example/myapp/", "Uygulamanın paket dizini", listOf(
                            Node("MainActivity.kt", "Uygulamanın açılış ekranı ve ana giriş noktası")
                        ))
                    )),
                    Node("res/", "Arayüz, görsel ve metin kaynakları", listOf(
                        Node("layout/", "XML ekran tasarımları", listOf(
                            Node("activity_main.xml", "Örnek ana ekran tasarımı")
                        )),
                        Node("values/", "Metin, renk ve tema kaynakları", listOf(
                            Node("strings.xml", "Uygulama metinleri"),
                            Node("colors.xml", "Renk tanımları"),
                            Node("themes.xml", "Uygulama teması")
                        )),
                        Node("drawable/", "Şekiller ve arayüz görselleri", required = false),
                        Node("mipmap-*/", "Uygulama başlatıcı simgeleri", required = false),
                        Node("xml/", "Yedekleme ve diğer XML yapılandırmaları", required = false),
                        Node("font/ ve raw/", "Yazı tipleri ve ham kaynak dosyaları", required = false)
                    ), false),
                    Node("assets/", "Dosya yolu ile okunacak ham varlıklar", required = false),
                    Node("jniLibs/", "Yerel .so kütüphaneleri", required = false)
                )),
                Node("test/", "Yerel JVM birim testleri", required = false),
                Node("androidTest/", "Cihaz/emülatör testleri", required = false)
            )),
            Node("build.gradle.kts", "Uygulama modülünün SDK, sürüm ve bağımlılık ayarları"),
            Node("proguard-rules.pro", "R8/ProGuard küçültme kuralları", required = false)
        )),
        Node("build.gradle.kts", "Proje genelindeki Gradle eklentileri"),
        Node("settings.gradle.kts", "Proje adı ve dahil edilen modüller"),
        Node("gradle.properties", "Gradle derleme seçenekleri", required = false),
        Node("gradlew", "Linux/macOS Gradle Wrapper komutu", required = false),
        Node("gradlew.bat", "Windows Gradle Wrapper komutu", required = false),
        Node(".gitignore", "Git dışında tutulacak dosyalar", required = false),
        Node("README.md", "Proje açıklaması", required = false),
        Node("local.properties", "Yerel Android SDK yolu; Git'e eklenmez", required = false)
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
            text = "Klasöre dokun: aç/kapat   •   Dosyaya dokun: örnek kodu gör"
            textSize = 13f
            setTextColor(0xFF43566B.toInt())
            setPadding(dp(4), 0, dp(4), dp(8))
        }
        root.addView(info)
        val legend = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(10))
        }
        val requiredLegend = TextView(this).apply {
            text = "  ● ZORUNLU  "
            textSize = 12f
            setTextColor(0xFF167443.toInt())
            setTypeface(null, Typeface.BOLD)
        }
        val optionalLegend = TextView(this).apply {
            text = "  ● İSTEĞE BAĞLI / DURUMA GÖRE"
            textSize = 12f
            setTextColor(0xFF718096.toInt())
            setTypeface(null, Typeface.BOLD)
        }
        legend.addView(requiredLegend)
        legend.addView(optionalLegend)
        root.addView(legend)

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
        renderNode(treeContainer, projectTree, 0)
    }

    private fun renderNode(parent: LinearLayout, node: Node, depth: Int) {
        val isFolder = node.children.isNotEmpty() || node.name.endsWith("/")
        val requiredColor = 0xFFE5F5EA.toInt()
        val optionalColor = 0xFFF0F3F6.toInt()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(7 + depth * 13), dp(8), dp(6), dp(8))
            setBackgroundColor(if (node.required) requiredColor else optionalColor)
        }
        val title = TextView(this).apply {
            text = (if (isFolder) "📁  " else "📄  ") + node.name +
                if (node.required) "   ZORUNLU" else "   İSTEĞE BAĞLI"
            textSize = 14f
            setTextColor(if (node.required) 0xFF176B3A.toInt() else 0xFF64748B.toInt())
            if (depth == 0 || isFolder) setTypeface(null, Typeface.BOLD)
        }
        row.addView(title)
        if (node.description.isNotBlank()) {
            val description = TextView(this).apply {
                text = node.description
                textSize = 11f
                setTextColor(0xFF526477.toInt())
                setPadding(dp(28), dp(3), dp(4), 0)
            }
            row.addView(description)
        }
        parent.addView(row)
        val children = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (node.children.isNotEmpty()) {
            parent.addView(children)
            node.children.forEach { child -> renderNode(children, child, depth + 1) }
            children.visibility = View.GONE
            title.text = "📁  " + node.name + if (node.required) "   ZORUNLU" else "   İSTEĞE BAĞLI"
            title.setOnClickListener {
                val show = children.visibility != View.VISIBLE
                children.visibility = if (show) View.VISIBLE else View.GONE
                title.text = (if (show) "📂  " else "📁  ") + node.name +
                    if (node.required) "   ZORUNLU" else "   İSTEĞE BAĞLI"
            }
        } else {
            row.setOnClickListener { showExample(node) }
            row.isClickable = true
            row.isFocusable = true
        }
    }

    private fun showExample(node: Node) {
        val sample = sampleCode(node.name)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        val description = TextView(this).apply {
            text = node.name + "\n" + node.description
            textSize = 14f
            setTextColor(0xFF18324D.toInt())
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        }
        val codeView = TextView(this).apply {
            text = sample.second
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextColor(0xFFE8EEF5.toInt())
            setBackgroundColor(0xFF172536.toInt())
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this)
        scroll.addView(codeView)
        content.addView(description)
        content.addView(scroll, LinearLayout.LayoutParams(-1, dp(390)))
        AlertDialog.Builder(this)
            .setTitle(sample.first)
            .setView(content)
            .setPositiveButton("KAPAT", null)
            .show()
    }

    private fun sampleCode(fileName: String): Pair<String, String> {
        return when (fileName) {
            "MainActivity.kt" -> "Kotlin – MainActivity.kt" to """package com.example.myapp

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
    }
}"""
            "AndroidManifest.xml" -> "XML – AndroidManifest.xml" to """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application
        android:allowBackup="true"
        android:label="@string/app_name"
        android:theme="@style/AppTheme">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>"""
            "activity_main.xml" -> "XML – activity_main.xml" to """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="24dp">

    <TextView
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="Merhaba Android!"
        android:textSize="24sp" />
</LinearLayout>"""
            "build.gradle.kts" -> "Gradle Kotlin DSL – build.gradle.kts" to """plugins {
    id("com.android.application") version "8.6.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
}"""
            "settings.gradle.kts" -> "Gradle – settings.gradle.kts" to """pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "MyAndroidApp"
include(":app")"""
            "strings.xml" -> "XML – strings.xml" to """<resources>
    <string name="app_name">My Android App</string>
</resources>"""
            "colors.xml" -> "XML – colors.xml" to """<resources>
    <color name="primary">#245A83</color>
    <color name="white">#FFFFFF</color>
</resources>"""
            "themes.xml" -> "XML – themes.xml" to """<resources>
    <style name="AppTheme" parent="Theme.AppCompat.Light.NoActionBar">
        <item name="colorPrimary">@color/primary</item>
    </style>
</resources>"""
            "gradle.properties" -> "Gradle – gradle.properties" to """org.gradle.jvmargs=-Xmx2g -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official"""
            "gradle-wrapper.properties" -> "Gradle Wrapper ayarı" to """distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.7-bin.zip
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists"""
            "android.yml" -> "GitHub Actions – android.yml" to """name: Android APK
on:
  push:
    branches: [ main ]
  workflow_dispatch:
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: 17
      - uses: android-actions/setup-android@v3
      - name: Build APK
        run: chmod +x ./gradlew && ./gradlew assembleDebug
      - uses: actions/upload-artifact@v4
        with:
          name: app-debug
          path: app/build/outputs/apk/debug/*.apk"""
            "proguard-rules.pro" -> "ProGuard – proguard-rules.pro" to """# Gerekli sınıfları korumak için kurallar eklenir.
# Örnek:
# -keep class com.example.myapp.** { *; }"""
            "README.md" -> "Markdown – README.md" to """# MyAndroidApp

Örnek Android uygulama projesi.

## Derleme
./gradlew assembleDebug

APK:
app/build/outputs/apk/debug/app-debug.apk"""
            "gradlew" -> "Gradle Wrapper – gradlew" to """#!/bin/sh
# Bu dosya Gradle Wrapper tarafından üretilir.
# Tam çalışır içerik için gradle wrapper göreviyle oluşturulmalıdır."""
            "gradlew.bat" -> "Gradle Wrapper – gradlew.bat" to """@echo off
REM Bu dosya Gradle Wrapper tarafından üretilir.
REM Tam çalışır içerik için gradle wrapper göreviyle oluşturulmalıdır."""
            ".gitignore" -> "Git – .gitignore" to """.gradle/
**/build/
local.properties
.idea/
*.iml"""
            else -> "Örnek dosya – ${nodeNameFor(fileName)}" to """// Bu dosya türü için örnek içerik:
 // Projenin ihtiyacına göre bu dosyaya ilgili yapılandırma veya kaynak kod eklenir."""
        }
    }

    private fun nodeNameFor(name: String): String = name

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
