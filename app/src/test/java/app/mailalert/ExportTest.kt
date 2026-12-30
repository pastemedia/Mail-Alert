package app.mailalert

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class ExportTest {
    @Test
    fun workbookCreatesValidOoxmlStructureWithEscapedTextAndNumericInr() {
        val rows = listOf(
            Entry("1", 1_700_000_000_000L, "HDFC", true, 125_50L, "4521", "UPI", "=SUM(A1)&<Shop>", "REF001", category = "Food"),
            Entry("2", 1_700_000_100_000L, "SBI", false, 500_00L, "1234", "IMPS", "+HYPERLINK(1)", "REF002", event = "Refund", category = "@Other"),
            Entry("3", 1_700_000_200_000L, "ICICI", false, 100_00L, "9988", "NEFT", "Client\u0007Inc", "-REF003", category = "Transfer")
        )
        val out = ByteArrayOutputStream()
        workbook(rows, out)

        val parts = mutableMapOf<String, String>()
        ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                parts[entry.name] = String(zip.readBytes(), Charsets.UTF_8)
            }
        }

        assertTrue(parts.containsKey("[Content_Types].xml"))
        assertTrue(parts.containsKey("_rels/.rels"))
        assertTrue(parts.containsKey("xl/workbook.xml"))
        assertTrue(parts.containsKey("xl/_rels/workbook.xml.rels"))
        assertTrue(parts.containsKey("xl/worksheets/sheet1.xml"))

        val sheet = parts.getValue("xl/worksheets/sheet1.xml")
        assertTrue(sheet.contains("<t>'=SUM(A1)&amp;&lt;Shop&gt;</t>"))
        assertTrue(sheet.contains("<t>'+HYPERLINK(1)</t>"))
        assertTrue(sheet.contains("<t>'@Other</t>"))
        assertTrue(sheet.contains("<t>'-REF003</t>"))
        assertTrue(sheet.contains("<c><v>125.50</v></c>"))
        assertTrue(sheet.contains("<c><v>500.00</v></c>"))
        assertTrue(sheet.contains(">Refund<"))
        assertTrue(sheet.contains(">Debit<"))
        assertTrue(sheet.contains(">Credit<"))
        assertFalse("Control characters must be stripped from XML", sheet.contains("\u0007"))
        assertFalse("No Excel formula tags allowed", sheet.contains("<f>"))
    }
}
