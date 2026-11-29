package com.aihub.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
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
    private lateinit var info: TextView
    private lateinit var pathLabel: TextView
    private var allEntries: List<File> = emptyList()
    private var selectedCategory = "Tümü"
    private var selectedSort = "En yeni"
    private lateinit var currentDir: File
    private val selectedFiles = linkedSetOf<String>()
    private var selectionMode = false
    private lateinit var selectionBar: LinearLayout
    private val backupLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) exportArchive(uri)
    }
    private val restoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) restoreArchive(uri)
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) importFiles(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Dosya Arşivi"
        currentDir = ArchiveStore.directory(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setBackgroundColor(android.graphics.Color.rgb(243, 246, 251))
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val up = actionText("‹ Geri") { navigateUp() }
        actions.addView(up, LinearLayout.LayoutParams(0, dp(44), 1f))
        val create = actionText("＋ Klasör oluştur") { createFolder() }
        actions.addView(create, LinearLayout.LayoutParams(0, dp(44), 1f))
        actions.addView(actionText("☑ Seç") { toggleSelectionMode() }, LinearLayout.LayoutParams(0, dp(44), 1f))
        root.addView(actions)
        root.addView(actionText("＋ Cihazdan dosya ekle") {
            importLauncher.launch(arrayOf("*/*"))
        }, LinearLayout.LayoutParams(-1, dp(42)).apply { topMargin = dp(6) })
        val backupActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        backupActions.addView(actionText("⬇ ZIP yedeği oluştur") {
            backupLauncher.launch("VT-AI-Arsiv-Yedegi.zip")
        }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(6) })
        backupActions.addView(actionText("⬆ Yedekten geri yükle") {
            restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(backupActions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(6) })
        pathLabel = TextView(this).apply {
            textSize = 12f; setTextColor(0xff667085.toInt()); setPadding(0, dp(2), 0, dp(8))
        }
        root.addView(pathLabel)
        search = EditText(this).apply {
            hint = "Dosya ve klasörlerde ara"
            setSingleLine(true)
            setCompoundDrawablesWithIntrinsicBounds(android.R.drawable.ic_menu_search, 0, 0, 0)
        }
        root.addView(search, LinearLayout.LayoutParams(-1, -2))
        val filters = android.widget.HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Tümü", "Belgeler", "PDF", "Görseller", "Ses", "Video", "Diğer").forEach { category ->
            val chip = actionText(category) { selectedCategory = category; render(search.text?.toString().orEmpty()) }
            filterRow.addView(chip, LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(6) })
        }
        filterRow.addView(actionText("↕ Sırala") { showSortOptions() }, LinearLayout.LayoutParams(-2, dp(38)))
        filters.addView(filterRow)
        root.addView(filters, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        info = TextView(this).apply {
            textSize = 12f; setTextColor(0xff667085.toInt()); setPadding(0, dp(4), 0, dp(8))
        }
        root.addView(info)
        selectionBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = android.view.View.GONE }
        selectionBar.addView(actionText("Taşı") { moveSelected() }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) })
        selectionBar.addView(actionText("Kopyala") { copySelected() }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) })
        selectionBar.addView(actionText("Paylaş") { shareSelected() }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) })
        selectionBar.addView(actionText("Sil") { deleteSelected() }, LinearLayout.LayoutParams(0, dp(42), 1f))
        root.addView(selectionBar, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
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

    private fun actionText(label: String, action: () -> Unit) = TextView(this).apply {
        text = label; textSize = 13f; gravity = Gravity.CENTER
        setTextColor(0xff315b91.toInt())
        setPadding(dp(10), dp(6), dp(10), dp(6))
        background = android.graphics.drawable.GradientDrawable().apply {
            setColor(android.graphics.Color.WHITE); cornerRadius = dp(12).toFloat()
            setStroke(dp(1), 0xffdce5f1.toInt())
        }
        isClickable = true; isFocusable = true
        setOnClickListener { action() }
    }

    private fun refresh() {
        if (!currentDir.exists() || !currentDir.isDirectory) currentDir = ArchiveStore.directory(this)
        allEntries = currentDir.listFiles()?.sortedWith(compareBy<File> { !it.isDirectory }.thenByDescending { it.lastModified() }) ?: emptyList()
        pathLabel.text = "Arşiv" + currentDir.absolutePath.removePrefix(ArchiveStore.directory(this).absolutePath).replace(File.separator, "  ›  ")
        val all = ArchiveStore.directory(this).walkTopDown().filter { it.isFile }.toList()
        info.text = "${all.size} dosya  •  ${android.text.format.Formatter.formatShortFileSize(this, all.sumOf { it.length() })} kullanılıyor"
        render(search.text?.toString().orEmpty())
    }

    private fun render(query: String) {
        list.removeAllViews()
        selectionBar.visibility = if (selectionMode) android.view.View.VISIBLE else android.view.View.GONE
        val filtered = allEntries.filter { file ->
            file.name.contains(query, ignoreCase = true) &&
                (file.isDirectory || selectedCategory == "Tümü" || category(file) == selectedCategory)
        }.sortedWith(Comparator { a, b ->
            if (a.isDirectory != b.isDirectory) {
                if (a.isDirectory) -1 else 1
            } else when (selectedSort) {
                "Ad (A-Z)" -> a.name.lowercase(Locale.ROOT).compareTo(b.name.lowercase(Locale.ROOT))
                "En eski" -> a.lastModified().compareTo(b.lastModified())
                "En büyük" -> b.length().compareTo(a.length())
                else -> b.lastModified().compareTo(a.lastModified())
            }
        })
        if (filtered.isEmpty()) {
            val empty = TextView(this).apply {
                text = if (allEntries.isEmpty()) "Bu klasör boş. Yeni klasör oluşturabilir veya VT AI ile dosya kaydedebilirsin." else "Bu aramayla eşleşen dosya bulunamadı."
                textSize = 14f; gravity = Gravity.CENTER
                setPadding(dp(20), dp(36), dp(20), dp(36)); setTextColor(0xff667085.toInt())
            }
            list.addView(empty); return
        }
        filtered.forEach { file ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(android.graphics.Color.WHITE); cornerRadius = dp(14).toFloat()
                }
                isClickable = true; isFocusable = true
                setOnClickListener {
                    if (selectionMode && file.isFile) {
                        if (!selectedFiles.add(file.absolutePath)) selectedFiles.remove(file.absolutePath)
                        render(query)
                    } else if (file.isDirectory) { selectedFiles.clear(); currentDir = file; search.setText(""); refresh() }
                    else openFile(file)
                }
                setOnLongClickListener {
                    val clip = android.content.ClipData.newPlainText("VT AI arşiv öğesi", file.absolutePath)
                    val shadow = android.view.View.DragShadowBuilder(this)
                    if (android.os.Build.VERSION.SDK_INT >= 24) {
                        startDragAndDrop(clip, shadow, file, 0)
                    } else {
                        startDrag(clip, shadow, file, 0)
                    }
                    true
                }
            }
            val titleRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val title = TextView(this).apply {
                text = if (file.isDirectory) "📁  ${file.name}" else "${if (selectedFiles.contains(file.absolutePath)) "☑" else "□"}  ${icon(file.name)}  ${file.name}"
                textSize = 15f; setTextColor(0xff263449.toInt())
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val menu = actionText("⋮") { showEntryActions(file) }
            titleRow.addView(title)
            titleRow.addView(menu, LinearLayout.LayoutParams(dp(42), dp(36)))
            val detail = TextView(this).apply {
                text = if (file.isDirectory) "${file.listFiles()?.size ?: 0} öğe  • Açmak veya içine bırakmak için dokun" else
                    "${android.text.format.Formatter.formatShortFileSize(this@ArchiveActivity, file.length())}  •  ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale("tr", "TR")).format(Date(file.lastModified()))}\nAçmak için dokun • Taşımak için basılı tutup klasöre sürükle"
                textSize = 11f; setTextColor(0xff778196.toInt()); setPadding(0, dp(5), 0, 0)
            }
            row.addView(titleRow); row.addView(detail)
            row.setOnDragListener { target, event ->
                when (event.action) {
                    android.view.DragEvent.ACTION_DRAG_STARTED -> event.localState is File && file.isDirectory
                    android.view.DragEvent.ACTION_DRAG_ENTERED -> {
                        if (file.isDirectory) {
                            target.background = android.graphics.drawable.GradientDrawable().apply {
                                setColor(0xffe5efff.toInt()); cornerRadius = dp(14).toFloat()
                                setStroke(dp(2), 0xff4b83c5.toInt())
                            }
                        }
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_EXITED -> {
                        target.background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(android.graphics.Color.WHITE); cornerRadius = dp(14).toFloat()
                        }
                        true
                    }
                    android.view.DragEvent.ACTION_DROP -> {
                        val source = event.localState as? File
                        target.background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(android.graphics.Color.WHITE); cornerRadius = dp(14).toFloat()
                        }
                        if (source == null || !source.exists() || !file.isDirectory) {
                            toast("Bu klasöre bırakılamıyor.")
                        } else {
                            val sourcePath = source.canonicalPath
                            val destinationPath = file.canonicalPath
                            if (sourcePath == destinationPath || (source.isDirectory && destinationPath.startsWith(sourcePath + File.separator))) {
                                toast("Bir klasör kendi içine taşınamaz.")
                            } else {
                                val destination = File(file, source.name)
                                if (destination.exists()) toast("Bu klasörde aynı isimde bir öğe zaten var.")
                                else if (moveEntry(source, destination)) {
                                    selectedFiles.remove(source.absolutePath)
                                    toast("${source.name} klasöre taşındı.")
                                    refresh()
                                } else toast("Taşıma işlemi tamamlanamadı.")
                            }
                        }
                        true
                    }
                    android.view.DragEvent.ACTION_DRAG_ENDED -> {
                        target.background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(android.graphics.Color.WHITE); cornerRadius = dp(14).toFloat()
                        }
                        true
                    }
                    else -> true
                }
            }
            list.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
    }

    private fun showSortOptions() {
        val options = arrayOf("En yeni", "En eski", "Ad (A-Z)", "En büyük")
        AlertDialog.Builder(this).setTitle("Dosyaları sırala")
            .setSingleChoiceItems(options, options.indexOf(selectedSort).coerceAtLeast(0)) { dialog, which ->
                selectedSort = options[which]
                dialog.dismiss()
                render(search.text?.toString().orEmpty())
            }.setNegativeButton("Kapat", null).show()
    }

    private fun importFiles(uris: List<Uri>) {
        var imported = 0
        var failed = 0
        uris.forEach { uri ->
            try {
                val displayName = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                    ?: "VT-AI-dosyasi"
                val safeName = displayName.substringAfterLast('/').substringAfterLast('\\')
                    .filter { it.isLetterOrDigit() || it in "._ -()" }
                    .take(120).ifBlank { "VT-AI-dosyasi" }
                var target = File(currentDir, safeName)
                if (target.exists()) {
                    val base = safeName.substringBeforeLast('.', safeName)
                    val extension = safeName.substringAfterLast('.', "").let { if (it == safeName) "" else ".$it" }
                    var suffix = 2
                    do {
                        target = File(currentDir, "${base}_$suffix$extension")
                        suffix++
                    } while (target.exists())
                }
                val input = contentResolver.openInputStream(uri)
                if (input == null) {
                    failed++
                } else {
                    input.use { source -> target.outputStream().use { output -> source.copyTo(output) } }
                    imported++
                }
            } catch (_: Exception) {
                failed++
            }
        }
        refresh()
        val resultMessage = if (failed > 0) "$imported dosya eklendi, $failed dosya eklenemedi." else "$imported dosya arşive eklendi."
        toast(resultMessage)
    }

    private fun exportArchive(uri: Uri) {
        try {
            val root = ArchiveStore.directory(this)
            contentResolver.openOutputStream(uri)?.use { output ->
                ZipOutputStream(output).use { zip ->
                    root.walkTopDown().filter { it != root }.forEach { file ->
                        val relative = file.relativeTo(root).invariantSeparatorsPath
                        val entryName = if (file.isDirectory) "$relative/" else relative
                        zip.putNextEntry(ZipEntry(entryName))
                        if (file.isFile) file.inputStream().use { input -> input.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            } ?: run { toast("Yedek dosyası oluşturulamadı."); return }
            toast("Arşiv ZIP olarak yedeklendi.")
        } catch (e: Exception) {
            toast("Yedekleme başarısız: ${e.localizedMessage ?: "Bilinmeyen hata"}")
        }
    }

    private fun restoreArchive(uri: Uri) {
        var restored = 0
        var skipped = 0
        try {
            val root = ArchiveStore.directory(this).canonicalFile
            contentResolver.openInputStream(uri)?.use { input ->
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val target = File(root, entry.name).canonicalFile
                        if (target.path != root.path && !target.path.startsWith(root.path + File.separator)) {
                            zip.closeEntry()
                            continue
                        }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else if (target.exists()) {
                            skipped++
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().use { output -> zip.copyTo(output) }
                            restored++
                        }
                        zip.closeEntry()
                    }
                }
            } ?: run { toast("Yedek dosyası okunamadı."); return }
            refresh()
            toast("$restored dosya geri yüklendi. $skipped mevcut dosya atlandı.")
        } catch (e: Exception) {
            toast("Geri yükleme başarısız: ${e.localizedMessage ?: "Bilinmeyen hata"}")
        }
    }

    private fun toggleSelectionMode() {
        selectionMode = !selectionMode
        if (!selectionMode) selectedFiles.clear()
        render(search.text?.toString().orEmpty())
    }

    private fun moveSelected() {
        val files = selectedFiles.map { File(it) }.filter { it.exists() }
        if (files.isEmpty()) { toast("Önce dosya seç."); return }
        chooseDestination(null, true, files)
    }

    private fun copySelected() {
        val files = selectedFiles.map { File(it) }.filter { it.exists() }
        if (files.isEmpty()) { toast("Önce dosya seç."); return }
        chooseDestination(null, false, files)
    }

    private fun chooseDestination(single: File?, move: Boolean, batch: List<File> = emptyList()) {
        val root = ArchiveStore.directory(this).canonicalFile
        val sourceItems = if (single != null) listOf(single) else batch
        val dirs = root.walkTopDown().filter { it.isDirectory }.map { it.canonicalFile }.distinct().toList()
            .filter { dest -> sourceItems.none { src ->
                val source = src.canonicalFile
                dest == source || (src.isDirectory && dest.path.startsWith(source.path + File.separator))
            } }
        val labels = dirs.map { dir ->
            if (dir == root) "📁 Arşiv (ana klasör)" else "📁 " + dir.relativeTo(root).invariantSeparatorsPath
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle(if (move) "Hedef klasörü seç — Taşı" else "Hedef klasörü seç — Kopyala")
            .setItems(labels) { _, which ->
                val destination = dirs[which]
                var completed = 0
                var skipped = 0
                sourceItems.forEach { src ->
                    val target = File(destination, src.name)
                    if (target.exists() || target.canonicalPath == src.canonicalPath) {
                        skipped++
                    } else {
                        val ok = if (move) moveEntry(src, target) else copyEntry(src, target)
                        if (ok) completed++ else skipped++
                    }
                }
                if (single == null) {
                    selectedFiles.clear()
                    selectionMode = false
                }
                refresh()
                toast("${if (move) "Taşınan" else "Kopyalanan"}: $completed • Atlanan: $skipped")
            }.setNegativeButton("Vazgeç", null).show()
    }

    private fun copyEntry(source: File, target: File): Boolean {
        if (!source.exists() || target.exists()) return false
        val parent = target.parentFile ?: return false
        return try {
            if (!parent.exists() && !parent.mkdirs()) return false
            if (source.isDirectory) {
                val sourcePath = source.canonicalFile.toPath()
                val targetPath = target.canonicalFile.toPath()
                if (targetPath.startsWith(sourcePath)) return false
                val staging = File(parent, ".${target.name}.copying-${System.nanoTime()}")
                if (!staging.mkdir()) return false
                val children = source.listFiles()
                val copied = children != null && children.all { child ->
                    copyEntry(child, File(staging, child.name))
                }
                if (copied && staging.renameTo(target)) true
                else { staging.deleteRecursively(); false }
            } else {
                val staging = File.createTempFile(".vtai-copy-", ".tmp", parent)
                try {
                    source.inputStream().use { input ->
                        staging.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (staging.renameTo(target)) true else { staging.delete(); false }
                } catch (e: Exception) {
                    staging.delete()
                    throw e
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun moveEntry(source: File, target: File): Boolean {
        if (source.renameTo(target)) return true
        if (!copyEntry(source, target)) return false
        if (source.deleteRecursively()) return true
        target.deleteRecursively()
        return false
    }

    private fun shareSelected() {
        val files = selectedFiles.map { File(it) }.filter { it.isFile }
        if (files.isEmpty()) { toast("Önce dosya seç."); return }
        try {
            val uris = ArrayList<Uri>()
            files.forEach { uris.add(FileProvider.getUriForFile(this, "${packageName}.fileprovider", it)) }
            val send = Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*")
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "${files.size} dosyayı paylaş"))
        } catch (_: Exception) { toast("Seçilen dosyalar paylaşılamadı.") }
    }

    private fun deleteSelected() {
        val files = selectedFiles.map { File(it) }.filter { it.isFile }
        if (files.isEmpty()) { toast("Önce dosya seç."); return }
        AlertDialog.Builder(this).setTitle("${files.size} dosya silinsin mi?")
            .setMessage("Seçilen dosyalar arşivden kalıcı olarak silinecek.")
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                var deleted = 0
                files.forEach { if (it.delete()) deleted++ }
                selectedFiles.clear()
                selectionMode = false
                toast("$deleted dosya silindi.")
                refresh()
            }.show()
    }

    private fun navigateUp() {
        val root = ArchiveStore.directory(this)
        if (currentDir.absolutePath != root.absolutePath) {
            selectedFiles.clear()
            selectionMode = false
            currentDir = currentDir.parentFile ?: root
            refresh()
        } else finish()
    }

    override fun onBackPressed() {
        val root = ArchiveStore.directory(this)
        if (currentDir.absolutePath != root.absolutePath) navigateUp() else super.onBackPressed()
    }

    private fun createFolder() {
        val input = EditText(this).apply { hint = "Klasör adı"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Yeni klasör").setView(input)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Oluştur") { _, _ ->
                val name = cleanName(input.text.toString())
                if (name.isBlank()) { toast("Geçerli bir klasör adı gir."); return@setPositiveButton }
                val folder = File(currentDir, name)
                if (folder.exists()) toast("Bu ad zaten kullanılıyor.")
                else if (folder.mkdir()) { toast("Klasör oluşturuldu."); refresh() } else toast("Klasör oluşturulamadı.")
            }.show()
    }

    private fun showEntryActions(file: File) {
        val options = if (file.isDirectory) arrayOf("Klasöre gir", "Taşı", "Kopyala", "Yeniden adlandır", "Sil") else arrayOf("Taşı", "Kopyala", "Yeniden adlandır", "Paylaş", "Sil")
        AlertDialog.Builder(this).setTitle(file.name).setItems(options) { _, which ->
            when (options[which]) {
                "Klasöre gir" -> { currentDir = file; search.setText(""); refresh() }
                "Taşı" -> chooseDestination(file, true)
                "Kopyala" -> chooseDestination(file, false)
                "Yeniden adlandır" -> rename(file)
                "Paylaş" -> share(file)
                "Sil" -> confirmDelete(file)
            }
        }.show()
    }

    private fun rename(file: File) {
        val input = EditText(this).apply { setSingleLine(true); setText(file.name); setSelection(file.nameWithoutExtension.length) }
        AlertDialog.Builder(this).setTitle("Yeniden adlandır").setView(input)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Kaydet") { _, _ ->
                val name = cleanName(input.text.toString())
                if (name.isBlank()) { toast("Geçerli bir ad gir."); return@setPositiveButton }
                val target = File(file.parentFile, name)
                if (target.exists()) toast("Bu ad zaten kullanılıyor.")
                else if (file.renameTo(target)) { toast("Adı değiştirildi."); refresh() } else toast("Yeniden adlandırılamadı.")
            }.show()
    }

    private fun share(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "*/*"
            val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, "Dosyayı paylaş"))
        } catch (_: Exception) { toast("Dosya paylaşılamadı.") }
    }

    private fun openFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", file)
            val mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.ROOT)) ?: "*/*"
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: Exception) { toast("Bu dosyayı açabilecek bir uygulama bulunamadı.") }
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this).setTitle(if (file.isDirectory) "Klasör silinsin mi?" else "Dosya silinsin mi?")
            .setMessage(if (file.isDirectory) "Yalnızca boş klasörler silinebilir.\n${file.name}" else file.name)
            .setNegativeButton("Vazgeç", null)
            .setPositiveButton("Sil") { _, _ ->
                val deleted = if (file.isDirectory) file.delete() else file.delete()
                if (deleted) toast("Arşivden silindi.") else toast(if (file.isDirectory) "Klasör boş değil. Önce içindekileri taşı veya sil." else "Dosya silinemedi.")
                refresh()
            }.show()
    }

    private fun cleanName(value: String): String = value.trim().replace(Regex("[\\\\/:*?\"<>|]"), "_").take(100)
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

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
