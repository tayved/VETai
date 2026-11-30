package com.aihub.app.ui
import android.content.Intent
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentEditorActivity:AppCompatActivity(){
 private lateinit var web:WebView
 private var mode="word"
 private var html=""
 private val request=7001
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState)
  mode=intent.getStringExtra("mode")?:"word";title=if(mode=="excel")"Excel Düzenleyici" else "Word / PDF Düzenleyici"
  val root=LinearLayout(this).apply{orientation=1;setPadding(8,8,8,8)}
  val bar=LinearLayout(this).apply{orientation=0}
  bar.addView(Button(this).apply{text="← Geri";setOnClickListener{finish()}})
  bar.addView(TextView(this).apply{text=title;textSize=18f;setPadding(8,12,8,8)})
  root.addView(bar)
  val tools=LinearLayout(this).apply{orientation=0}
  fun add(label:String,js:String){tools.addView(Button(this).apply{text=label;textSize=11f;setOnClickListener{web.evaluateJavascript(js,null)}})}
  if(mode=="excel"){add("Satır +","addRow()");add("Sütun +","addCol()")}
  else{add("Kalın","document.execCommand('bold')");add("İtalik","document.execCommand('italic')");add("Altı çizili","document.execCommand('underline')");add("Sola","document.execCommand('justifyLeft')");add("Ortala","document.execCommand('justifyCenter')");add("Sağa","document.execCommand('justifyRight')");add("Tablo","insertTable()");add("Görsel","insertImage()")}
  root.addView(ScrollView(this).apply{addView(tools)},LinearLayout.LayoutParams(-1,-2))
  if(mode!="excel"){
   val opts=LinearLayout(this).apply{orientation=0}
   val font=Spinner(this).apply{adapter=ArrayAdapter(this@DocumentEditorActivity,android.R.layout.simple_spinner_dropdown_item,listOf("Arial","Times New Roman","Georgia","Verdana"))}
   val size=Spinner(this).apply{adapter=ArrayAdapter(this@DocumentEditorActivity,android.R.layout.simple_spinner_dropdown_item,listOf("10","12","14","16","18","20","24","28"))}
   val color=EditText(this).apply{hint="#000000";setSingleLine();setText("#000000")}
   opts.addView(font,LinearLayout.LayoutParams(0,-2,1f));opts.addView(size,LinearLayout.LayoutParams(0,-2,1f));opts.addView(color,LinearLayout.LayoutParams(0,-2,1f))
   opts.addView(Button(this).apply{text="Uygula";setOnClickListener{web.evaluateJavascript("document.execCommand('fontName',false,'"+font.selectedItem+"');document.execCommand('fontSize',false,'"+(size.selectedItemPosition+1)+"');document.execCommand('foreColor',false,'"+color.text+"')",null)}})
   root.addView(opts)
  }
  web=WebView(this).apply{settings.javaScriptEnabled=true;webChromeClient=WebChromeClient();webViewClient=WebViewClient();addJavascriptInterface(Bridge(),"AndroidEditor")}
  root.addView(web,LinearLayout.LayoutParams(-1,0,1f))
  val actions=LinearLayout(this).apply{orientation=0}
  actions.addView(Button(this).apply{text="PDF Yazdır / Kaydet";setOnClickListener{val pm=getSystemService(PRINT_SERVICE) as PrintManager;pm.print("VETA",web.createPrintDocumentAdapter("VETA belge"),PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build())}},LinearLayout.LayoutParams(0,-2,1f))
  actions.addView(Button(this).apply{text=if(mode=="excel")"XLSX Kaydet" else "DOCX Kaydet";setOnClickListener{web.evaluateJavascript("AndroidEditor.save(document.getElementById('paper').innerHTML)",null)}},LinearLayout.LayoutParams(0,-2,1f))
  root.addView(actions);setContentView(root);web.loadDataWithBaseURL(null,makeHtml(),"text/html","UTF-8",null)
 }
 private fun makeHtml():String{
  val content=if(mode=="excel")"<table border='1'><tr><th>Başlık 1</th><th>Başlık 2</th><th>Başlık 3</th></tr><tr><td>Hücre 1</td><td>Hücre 2</td><td>Hücre 3</td></tr></table>" else "<h1>Yeni Belge</h1><p>Buraya yazın ve metni seçerek biçimlendirin.</p>"
  return """<html><head><meta name="viewport" content="width=device-width,initial-scale=1"><style>body{background:#dce5ee;padding:12px;font:16px Arial}#paper{background:white;min-height:95%;padding:28px;box-shadow:0 1px 8px #999}table{border-collapse:collapse;width:100%}td,th{border:1px solid #555;padding:8px}img{max-width:100%}</style><script>
  function insertTable(){document.execCommand('insertHTML',false,'<table border=1><tr><td>Metin</td><td>Metin</td></tr><tr><td>Metin</td><td>Metin</td></tr></table><p><br></p>')}
  function insertImage(){var u=prompt('Görsel URL veya data URL:');if(u)document.execCommand('insertImage',false,u)}
  function addRow(){var t=document.querySelector('table');if(!t)return;var r=t.insertRow();for(var i=0;i<t.rows[0].cells.length;i++)r.insertCell().textContent='Yeni hücre'}
  function addCol(){var t=document.querySelector('table');if(!t)return;for(var i=0;i<t.rows.length;i++)t.rows[i].insertCell().textContent='Yeni hücre'}
  </script></head><body><div id="paper" contenteditable="true">""" + content + """</div></body></html>"""
 }
 private inner class Bridge{@JavascriptInterface fun save(value:String){runOnUiThread{html=value
  val excel=mode=="excel";val i=Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type=if(excel)"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "application/vnd.openxmlformats-officedocument.wordprocessingml.document";putExtra(Intent.EXTRA_TITLE,if(excel)"tablo.xlsx" else "belge.docx")}
  startActivityForResult(i,request)}}}
 @Deprecated("Deprecated")
 override fun onActivityResult(r:Int,c:Int,d:Intent?){super.onActivityResult(r,c,d);if(r==request&&c==RESULT_OK&&d?.data!=null)try{
  val bytes=if(mode=="excel")xlsx(html) else docx(html);contentResolver.openOutputStream(d.data!!)?.use{it.write(bytes)};Toast.makeText(this,"Dosya kaydedildi",Toast.LENGTH_LONG).show()
 }catch(e:Exception){Toast.makeText(this,"Kaydetme hatası: "+e.message,Toast.LENGTH_LONG).show()}}
 private fun docx(h:String):ByteArray{
  val htmlDoc="""<!doctype html><html><head><meta charset="UTF-8"><style>body{font-family:Arial}table{border-collapse:collapse}td,th{border:1px solid #555;padding:6px}img{max-width:100%}</style></head><body>$h</body></html>"""
  return pack(mapOf(
   "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="html" ContentType="text/html"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""",
   "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""",
   "word/document.xml" to """<?xml version="1.0" encoding="UTF-8"?><w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body><w:altChunk r:id="htmlChunk"/><w:sectPr/></w:body></w:document>""",
   "word/_rels/document.xml.rels" to """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="htmlChunk" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/aFChunk" Target="afchunk.html"/></Relationships>""",
   "word/afchunk.html" to htmlDoc
  ))
 }
 private fun xlsx(h:String):ByteArray{
  val rows=Regex("(?is)<tr[^>]*>(.*?)</tr>").findAll(h).map{m->Regex("(?is)<t[dh][^>]*>(.*?)</t[dh]>").findAll(m.groupValues[1]).map{it.groupValues[1].replace(Regex("<[^>]+>"),"").trim()}.toList()}.toList()
   val data=rows.mapIndexed { ri, row -> """<row r="${ri+1}">""" + row.mapIndexed { ci, v -> """<c r="${col(ci+1)}${ri+1}" t="inlineStr"><is><t>${esc(v)}</t></is></c>""" }.joinToString("") + "</row>" }.joinToString("")
  return pack(mapOf("[Content_Types].xml" to """<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""","_rels/.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""","xl/workbook.xml" to """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="Sayfa1" sheetId="1" r:id="rId1"/></sheets></workbook>""","xl/_rels/workbook.xml.rels" to """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>""","xl/worksheets/sheet1.xml" to """<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>$data</sheetData></worksheet>"""))
 }
 private fun col(n:Int):String{var x=n;var s="";while(x>0){val a=(x-1)%26;s=('A'.code+a).toChar()+s;x=(x-1)/26};return s}
 private fun esc(s:String)=s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
 private fun pack(m:Map<String,String>):ByteArray{val o=ByteArrayOutputStream();ZipOutputStream(o).use{z->m.forEach{(n,v)->z.putNextEntry(ZipEntry(n));z.write(v.toByteArray());z.closeEntry()}};return o.toByteArray()}
}