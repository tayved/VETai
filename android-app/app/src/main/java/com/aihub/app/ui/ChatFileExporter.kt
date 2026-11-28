package com.aihub.app.ui

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ChatFileExporter {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    fun create(format: String, title: String, text: String): ByteArray = when (format) {
        "docx" -> makeDocx(title, text)
        "xlsx" -> makeXlsx(text)
        else -> makePdf(title, text)
    }
    private fun zip(items: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> items.forEach { (name, value) ->
            z.putNextEntry(ZipEntry(name)); z.write(value.toByteArray(Charsets.UTF_8)); z.closeEntry()
        } }
        return out.toByteArray()
    }
    private fun makeDocx(title: String, text: String): ByteArray {
        val paragraphs = (listOf(title) + text.lines()).joinToString("") { "<w:p><w:r><w:t xml:space=\"preserve\">" + esc(it) + "</w:t></w:r></w:p>" }
        val document = """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$paragraphs<w:sectPr/></w:body></w:document>"""
        val types = """<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>"""
        val rels = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""
        return zip(mapOf("[Content_Types].xml" to types, "_rels/.rels" to rels, "word/document.xml" to document))
    }
    private fun makeXlsx(text: String): ByteArray {
        val rows = text.lines().ifEmpty { listOf("") }.mapIndexed { i, line ->
            val n = i + 1
            "<row r=\"" + n + "\"><c r=\"A" + n + "\" t=\"inlineStr\"><is><t xml:space=\"preserve\">" + esc(line) + "</t></is></c></row>"
        }.joinToString("")
        val types = """<?xml version="1.0"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""
        val root = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""
        val book = """<?xml version="1.0"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Düzenlenmiş İçerik" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        val rel = """<?xml version="1.0"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>"""
        val sheet = """<?xml version="1.0"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$rows</sheetData></worksheet>"""
        return zip(mapOf("[Content_Types].xml" to types, "_rels/.rels" to root, "xl/workbook.xml" to book, "xl/_rels/workbook.xml.rels" to rel, "xl/worksheets/sheet1.xml" to sheet))
    }
    private fun makePdf(title: String, text: String): ByteArray {
        val pdf = PdfDocument()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f }
        val lines = mutableListOf<String>()
        (listOf(title, "") + text.lines()).forEach { raw ->
            if (raw.isEmpty()) { lines.add(""); return@forEach }
            var current = ""
            raw.split(Regex("\\s+")).forEach { word ->
                val candidate = if (current.isEmpty()) word else current + " " + word
                if (paint.measureText(candidate) > 510f && current.isNotEmpty()) { lines.add(current); current = word } else current = candidate
            }
            lines.add(current)
        }
        var pageNo = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create())
        var y = 52f
        lines.forEach { line ->
            if (y > 790f) { pdf.finishPage(page); pageNo++; page = pdf.startPage(PdfDocument.PageInfo.Builder(595, 842, pageNo).create()); y = 52f }
            page.canvas.drawText(line, 42f, y, paint); y += 17f
        }
        pdf.finishPage(page)
        val out = ByteArrayOutputStream(); pdf.writeTo(out); pdf.close()
        return out.toByteArray()
    }
}