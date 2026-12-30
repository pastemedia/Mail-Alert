package app.mailalert

import android.app.Activity
import android.content.Intent
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Composable
fun Export(activity: MainActivity, rows: List<Entry>) {
    val scope = rememberCoroutineScope()
    val latestRows by rememberUpdatedState(rows)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val uri = result.data?.data
        if (uri != null && result.resultCode == Activity.RESULT_OK) {
            val exportAsExcel = activity.viewModel.pendingExportIsExcel
            val snapshot = latestRows.toList()
            activity.verify {
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            requireNotNull(activity.contentResolver.openOutputStream(uri, "wt")).use { out ->
                                if (exportAsExcel) workbook(snapshot, out) else pdf(snapshot, out)
                            }
                        }.isSuccess
                    }
                    activity.message = if (ok) "Statement saved" else "Export failed"
                }
            }
        }
    }

    if (rows.isNotEmpty()) {
        Note("Ready to export ${rows.size} transaction(s) from this period.")
    }
    Row {
        listOf("pdf", "xlsx").forEach { ext ->
            TextButton(
                enabled = rows.isNotEmpty(),
                onClick = {
                    val isExcel = ext == "xlsx"
                    activity.viewModel.pendingExportIsExcel = isExcel
                    val mimeType = if (isExcel) {
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                    } else {
                        "application/pdf"
                    }
                    picker.launch(
                        Intent(Intent.ACTION_CREATE_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE)
                            .setType(mimeType)
                            .putExtra(Intent.EXTRA_TITLE, "MailAlert.$ext")
                    )
                }
            ) {
                Text("Export ${ext.uppercase()}")
            }
        }
    }
}

private val fields = listOf("Date", "Account", "Type", "INR", "Party", "Category", "Reference")

private fun rowValues(entry: Entry): List<String> = listOf(
    entry.localDate().toString(),
    entry.label(),
    when {
        entry.event == "Refund" -> "Refund"
        entry.debit -> "Debit"
        else -> "Credit"
    },
    entry.amount.toBigDecimal().movePointLeft(2).toPlainString(),
    entry.party,
    entry.category,
    entry.ref
)

private fun pdf(rows: List<Entry>, out: OutputStream) {
    val doc = PdfDocument()
    try {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        rows.chunked(27).forEachIndexed { page, group ->
            val sheet = doc.startPage(PdfDocument.PageInfo.Builder(842, 595, page + 1).create())
            val canvas = sheet.canvas
            paint.textSize = 15f
            canvas.drawText("MailAlert   /   Email estimates only     ·     ${page + 1}", 22f, 28f, paint)
            paint.textSize = 10f
            val widths = listOf(73, 124, 68, 91, 158, 110, 175)
            (listOf(fields) + group.map(::rowValues)).forEachIndexed { rowIndex, row ->
                var x = 22f
                row.forEachIndexed { colIndex, value ->
                    val fit = paint.breakText(value, true, widths[colIndex] - 6f, null)
                    canvas.drawText(value.take(fit), x, 54f + 19 * rowIndex, paint)
                    x += widths[colIndex]
                }
            }
            doc.finishPage(sheet)
        }
        doc.writeTo(out)
    } finally {
        doc.close()
    }
}

fun workbook(rows: List<Entry>, out: OutputStream) {
    val ns = "http://schemas.openxmlformats.org/"
    val office = "${ns}officeDocument/2006/relationships"
    val main = "${ns}spreadsheetml/2006/main"

    ZipOutputStream(out).use { zip ->
        fun put(text: String) = zip.write(text.toByteArray(Charsets.UTF_8))

        fun part(path: String, body: String) {
            zip.putNextEntry(ZipEntry(path))
            put(body)
        }

        fun relation(kind: String, path: String): String =
            """<Relationships xmlns="${ns}package/2006/relationships"><Relationship Id="rId1" Type="$office/$kind" Target="$path"/></Relationships>"""

        part(
            "[Content_Types].xml",
            """<Types xmlns="${ns}package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>"""
        )
        part("_rels/.rels", relation("officeDocument", "xl/workbook.xml"))
        part(
            "xl/workbook.xml",
            """<workbook xmlns="$main" xmlns:r="$office"><sheets><sheet name="Email estimates" sheetId="1" r:id="rId1"/></sheets></workbook>"""
        )
        part("xl/_rels/workbook.xml.rels", relation("worksheet", "worksheets/sheet1.xml"))
        part("xl/worksheets/sheet1.xml", """<worksheet xmlns="$main"><sheetData>""")

        fun writeRow(cells: List<String>, header: Boolean = false) {
            put("<row>")
            cells.forEachIndexed { colIndex, raw ->
                val cleaned = raw.filter { it.code >= 32 }
                val neutralized = if (colIndex != 3 && !header && cleaned.isNotEmpty() && cleaned[0] in "=+-@") {
                    "'$cleaned"
                } else {
                    cleaned
                }
                val safe = neutralized
                    .replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                if (colIndex == 3 && !header) {
                    put("<c><v>$safe</v></c>")
                } else {
                    put("""<c t="inlineStr"><is><t>$safe</t></is></c>""")
                }
            }
            put("</row>")
        }

        writeRow(fields, header = true)
        rows.forEach { writeRow(rowValues(it)) }
        put("</sheetData></worksheet>")
    }
}
