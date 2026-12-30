package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MailExtractorTest {
    @Test
    fun stripsStyleScriptHeadCommentsAndDecodesEntities() {
        val html = """
            <html>
            <head>
                <title>Alert</title>
                <style>.amount { font-size: 999px; content: "Rs. 99999"; }</style>
                <script>var ignored = "INR 50000 debited";</script>
            </head>
            <body>
                <!-- INR 77777 credited -->
                <p>Your account XX4521 has been debited by &#8377;250.50 via UPI&nbsp;to Tea &amp; Coffee.</p>
                <div>Need help? Visit https://alerts.hdfcbank.com/help?ref=99</div>
            </body>
            </html>
        """.trimIndent()

        val text = MailExtractor.stripHtml(html)
        assertFalse(text.contains("99999"))
        assertFalse(text.contains("50000"))
        assertFalse(text.contains("77777"))
        assertTrue(text.contains("₹250.50"))
        assertTrue(text.contains("Tea & Coffee"))

        val parsed = Parser.parse("alerts.hdfcbank.com", true, text)!!
        assertEquals(Kind.Debit, parsed.kind)
        assertEquals(25050L, parsed.amount)
        assertEquals("4521", parsed.last4)
        assertEquals("UPI", parsed.rail)
    }

    @Test
    fun extractsSingleRfc5322FromAddressAndRejectsMalformedOrMultiple() {
        assertEquals("alerts@hdfcbank.com", MailExtractor.extractFromAddress("HDFC Bank Alerts <alerts@hdfcbank.com>"))
        assertEquals("alerts@hdfcbank.com", MailExtractor.extractFromAddress("\"HDFC, Inc.\" <alerts@hdfcbank.com> (Automated)"))
        assertEquals("alerts@sbi.co.in", MailExtractor.extractFromAddress("alerts@sbi.co.in"))
        assertNull(MailExtractor.extractFromAddress("a@sbi.co.in, b@sbi.co.in"))
        assertNull(MailExtractor.extractFromAddress("<a@sbi.co.in> <b@sbi.co.in>"))
        assertNull(MailExtractor.extractFromAddress("bad@@sbi.co.in"))
        assertNull(MailExtractor.extractFromAddress("not-an-email"))
    }

    @Test
    fun authenticatesExactAndOrganizationalDmarcAlignmentOnly() {
        val exact = listOf(
            "From" to "HDFC <alerts@hdfcbank.com>",
            "Authentication-Results" to "mx.google.com; dkim=pass; dmarc=pass (p=REJECT) header.from=hdfcbank.com"
        )
        assertTrue(MailExtractor.isAuthenticatedSender(exact, "hdfcbank.com"))

        val subdomainAligned = listOf(
            "From" to "HDFC <noreply@alerts.hdfcbank.com>",
            "Authentication-Results" to "mx.google.com; dmarc=pass (p=REJECT) header.from=hdfcbank.com"
        )
        assertTrue(MailExtractor.isAuthenticatedSender(subdomainAligned, "alerts.hdfcbank.com"))

        val spoofedSuffix = listOf(
            "From" to "Fake <alerts@hdfcbank.com.evil.test>",
            "Authentication-Results" to "mx.google.com; dmarc=pass header.from=hdfcbank.com"
        )
        assertFalse(MailExtractor.isAuthenticatedSender(spoofedSuffix, "hdfcbank.com.evil.test"))

        val publicSuffixRoot = listOf(
            "From" to "Fake <alerts@sbi.co.in>",
            "Authentication-Results" to "mx.google.com; dmarc=pass header.from=co.in"
        )
        assertFalse(MailExtractor.isAuthenticatedSender(publicSuffixRoot, "sbi.co.in"))

        val multipleFrom = listOf(
            "From" to "alerts@hdfcbank.com",
            "From" to "evil@example.org",
            "Authentication-Results" to "mx.google.com; dmarc=pass header.from=hdfcbank.com"
        )
        assertFalse(MailExtractor.isAuthenticatedSender(multipleFrom, "hdfcbank.com"))

        val nonGoogleMx = listOf(
            "From" to "alerts@hdfcbank.com",
            "Authentication-Results" to "spoofed.relay; dmarc=pass header.from=hdfcbank.com"
        )
        assertFalse(MailExtractor.isAuthenticatedSender(nonGoogleMx, "hdfcbank.com"))
    }

    @Test
    fun boundedResponseReaderAcceptsValidPayloadAndRejectsOversizedStream() {
        val small = "hello world".toByteArray(Charsets.UTF_8)
        assertEquals("hello world", Gmail.readBoundedUtf8(small.inputStream(), maxBytes = 64))

        val oversized = ByteArray(100) { 'a'.code.toByte() }
        val result = runCatching { Gmail.readBoundedUtf8(oversized.inputStream(), maxBytes = 64) }
        assertTrue(result.isFailure)
    }
}
