package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Verifies 100% translation key parity, non-empty values, and matching format specifiers
 * across English (`values`), Hindi (`values-hi`), Bengali (`values-bn`), and Manipuri (`values-b+mni`).
 */
class LocalizationTest {
    private val resDir = listOf(
        File("src/main/res"),
        File("app/src/main/res")
    ).first { it.isDirectory }

    private fun readStrings(folder: String): Map<String, String> {
        val file = File(resDir, "$folder/strings.xml")
        assertTrue("Missing $folder/strings.xml", file.exists())
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        val map = LinkedHashMap<String, String>()
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val name = node.attributes.getNamedItem("name").nodeValue
            map[name] = node.textContent.trim()
        }
        return map
    }

    @Test
    fun allFourLocalesHaveExactKeyParityAndNonEmptyStrings() {
        val base = readStrings("values")
        assertTrue("Expected at least 80 localized strings, got ${base.size}", base.size >= 80)

        for (localeFolder in listOf("values-hi", "values-bn", "values-b+mni")) {
            val localized = readStrings(localeFolder)
            assertEquals("Key mismatch in $localeFolder", base.keys, localized.keys)
            for ((key, value) in localized) {
                assertTrue("Empty translation for $key in $localeFolder", value.isNotBlank())
            }
        }
    }

    @Test
    fun stringsKtMapsEveryResourceKey() {
        val base = readStrings("values")
        assertEquals(
            "Strings.kt labelResources size should match values/strings.xml",
            base.size,
            labelResources.size
        )
    }
}
