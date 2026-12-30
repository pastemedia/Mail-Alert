package app.mailalert

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.*
import androidx.compose.runtime.*
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.*

@Composable fun Export(c:MainActivity,rows:List<Entry>){
    val scope=rememberCoroutineScope()
    var excel by remember { mutableStateOf(false) }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ result->
        val uri=result.data?.data
        if(uri!=null && result.resultCode==android.app.Activity.RESULT_OK){
            c.verify {
                scope.launch {
                    val ok=withContext(Dispatchers.IO){
                        runCatching {
                            requireNotNull(c.contentResolver.openOutputStream(uri,"wt")).use {
                                if(excel) workbook(rows,it) else pdf(rows,it)
                            }
                        }.isSuccess
                    }
                    c.message=if(ok) "Statement saved" else "Export failed"
                }
            }
        }
    }
    Row {
        listOf("pdf","xlsx").forEach { ext->
            TextButton(enabled=rows.isNotEmpty(),onClick={
                excel=ext=="xlsx"
                picker.launch(android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    .setType(if(excel) "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "application/pdf")
                    .putExtra(android.content.Intent.EXTRA_TITLE,"MailAlert."+ext))
            }){Text("Export "+ext.uppercase())}
        }
    }
}

private val fields=listOf("Date","Account","Type","INR","Party","Category","Reference")
private fun values(e:Entry)=listOf(e.localDate().toString(),e.label(),when {
    e.event=="Refund"->"Refund"; e.debit->"Debit"; else->"Credit"
},e.amount.toBigDecimal().movePointLeft(2).toPlainString(),e.party,e.category,e.ref)
private fun pdf(rows:List<Entry>,out:OutputStream){
    val doc=PdfDocument()
    try {
        val paint=Paint(Paint.ANTI_ALIAS_FLAG)
        rows.chunked(27).forEachIndexed { page,group->
            val sheet=doc.startPage(PdfDocument.PageInfo.Builder(842,595,page+1).create())
            val canvas=sheet.canvas
            paint.textSize=15f
            canvas.drawText("MailAlert   /   Email estimates only     ·     "+(page+1),22f,28f,paint)
            paint.textSize=10f
            val widths=listOf(73,124,68,91,158,110,175)
            (listOf(fields)+group.map(::values)).forEachIndexed { i,row->
                var x=22f
                row.forEachIndexed { j,value->
                    val n=paint.breakText(value,true,widths[j]-6f,null)
                    canvas.drawText(value.take(n),x,54f+19*i,paint)
                    x+=widths[j]
                }
            }
            doc.finishPage(sheet)
        }
        doc.writeTo(out)
    } finally { doc.close() }
}
fun workbook(rows:List<Entry>,out:OutputStream){
    val ns="http://schemas.openxmlformats.org/"
    val office=ns+"officeDocument/2006/relationships"
    val main=ns+"spreadsheetml/2006/main"
    ZipOutputStream(out).use { zip->
        fun put(text:String)=zip.write(text.toByteArray())
        fun part(path:String,body:String){
            zip.putNextEntry(ZipEntry(path))
            put(body)
        }
        fun relation(kind:String,path:String)="""<Relationships xmlns="${ns}package/2006/relationships"><Relationship Id="rId1" Type="$office/$kind" Target="$path"/></Relationships>"""
        part("[Content_Types].xml","""<Types xmlns="${ns}package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>""")
        part("_rels/.rels",relation("officeDocument","xl/workbook.xml"))
        part("xl/workbook.xml","""<workbook xmlns="$main" xmlns:r="$office"><sheets><sheet name="Email estimates" sheetId="1" r:id="rId1"/></sheets></workbook>""")
        part("xl/_rels/workbook.xml.rels",relation("worksheet","worksheets/sheet1.xml"))
        part("xl/worksheets/sheet1.xml","""<worksheet xmlns="$main"><sheetData>""")
        fun row(cells:List<String>,header:Boolean=false){
            put("<row>")
            cells.forEachIndexed { i,s->
                val safe=s.filter { it.code>=32 }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
                put(if(i==3 && !header) "<c><v>$safe</v></c>" else """<c t="inlineStr"><is><t>$safe</t></is></c>""")
            }
            put("</row>")
        }
        row(fields,true)
        rows.forEach { row(values(it)) }
        put("</sheetData></worksheet>")
    }
}
