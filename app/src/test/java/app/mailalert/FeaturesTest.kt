package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FeaturesTest {
    // Wording adapted from historical snippets. Identifiers, amounts and merchants are synthetic.
    @Test
    fun cashDeposit() {
        val alert = Parser.parse(
            "icici.bank.in",
            true,
            "ICICI Bank Transaction Alert Dear Customer, a cash deposit of Rs. 499 has been done in your Account XX4521 on 12-01-2025 Transaction Reference Number - AB123456"
        )!!
        assertEquals(Kind.Credit, alert.kind)
        assertEquals(49_900L, alert.amount)
        assertEquals("4521", alert.last4)
        assertEquals("AB123456", alert.ref)
    }

    @Test
    fun successfulOnlinePayment() {
        val alert = Parser.parse(
            "icicibank.com",
            true,
            "Transaction Alert for ICICI Bank Dear customer, Online transfer of INR 10 is successful towards Test Shop from your savings account XX1122 on 10 Jan."
        )!!
        assertEquals(Kind.Debit, alert.kind)
        assertEquals("Test Shop", alert.party)
        assertEquals(1_000L, alert.amount)
    }

    @Test
    fun allTenBankTemplatesAndRealWorldFooters() {
        val samples = listOf(
            Triple("alerts.sbi.co.in", "A/c XX1234 debited on 15/03/2026 by INR 70. Questions? Visit https://sbi.co.in/help?id=1", Kind.Debit),
            Triple("alerts.hdfcbank.com", "Rs. 450.00 has been debited from your HDFC Bank account XX4521 via UPI. If you haven't done this, call us.", Kind.Debit),
            Triple("icici.bank.in", "Your ICICI Bank Account XX9876 has been credited with INR 1,250.00 via IMPS. UTR 123456789012. Warm regards, ICICI Bank", Kind.Credit),
            Triple("alerts.axisbank.com", "Amount Debited: INR 320.50 from A/c XX3344 via UPI. In case you did not authorize this, click here to block.", Kind.Debit),
            Triple("alerts.pnbindia.in", "Your A/c XX5566 is credited with INR 800 via NEFT. This is an auto-generated email.", Kind.Credit),
            Triple("alerts.bankofbaroda.in", "Rs. 199 debited from your BOB A/c XX7788 via UPI. Need help? Contact support.", Kind.Debit),
            Triple("alerts.canarabank.com", "An amount of INR 600 has been credited to your account XX1199. Disclaimer: Not done by you?", Kind.Credit),
            Triple("alerts.unionbankofindia.bank.in", "Your A/c XX2211 has been debited for Rs. 95.00 via UPI. For any queries contact us.", Kind.Debit),
            Triple("alerts.kotak.com", "Rs. 250 has been debited from your Kotak Bank A/c XX6655 via UPI. Didn't recognize this transaction?", Kind.Debit),
            Triple("alerts.federalbank.co.in", "Rs. 500 credited to your Federal Bank A/c XX8899 via UPI. Please do not reply.", Kind.Credit)
        )
        for ((domain, body, expectedKind) in samples) {
            val alert = Parser.parse(domain, true, body)
            assertEquals("Failed for $domain: $body", expectedKind, alert?.kind)
        }
    }

    @Test
    fun collectIsNotIncome() {
        assertNull(Parser.parse("alerts.sbi.co.in", true, "Transaction alert from SBI. Collect Txn 112233 received for Rs. 50"))
    }

    @Test
    fun failedDeposit() {
        assertNull(Parser.parse("icici.bank.in", true, "Cash deposit of Rs. 20 has been done in your account. Transaction failed."))
    }

    private val today = LocalDate.of(2025, 5, 3)

    private fun entry(days: Int, amount: Long = 30_000L, party: String = "Store", id: String = days.toString()) =
        Entry(
            id = id,
            time = today.minusDays(days.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            bank = "Test",
            debit = true,
            amount = amount,
            account = "2222",
            method = "UPI",
            party = party,
            ref = ""
        )

    @Test
    fun monthly() {
        val guess = recurring(listOf(entry(61), entry(31), entry(0)), today).single()
        assertEquals(today.plusMonths(1), guess.next)
    }

    @Test
    fun weekly() {
        assertEquals(7, recurring(listOf(entry(14), entry(7), entry(0)), today).single().days)
    }

    @Test
    fun noFalseSubscriptions() {
        val rows = listOf(entry(14), entry(7))
        assertTrue(recurring(rows + entry(0, party = "Other"), today).isEmpty())
        assertTrue(recurring(rows + entry(0, amount = 200), today).isEmpty())
        assertTrue(recurring(rows + entry(0).copy(debit = false), today).isEmpty())
        assertTrue(recurring(rows + entry(0), today.plusMonths(2)).isEmpty())
        // Legacy and Ignored rows must be excluded internally by recurring()
        assertTrue(recurring(rows + entry(0).copy(event = "Legacy"), today).isEmpty())
        assertTrue(recurring(rows + entry(0).copy(event = "Ignored"), today).isEmpty())
    }

    @Test
    fun repeated() {
        val x = entry(0)
        assertEquals(Concern.Repeat, concern(x, listOf(x.copy(id = "b", time = x.time - 30_000))))
        assertNull(concern(x, listOf(x.copy(id = "b", account = "3333"))))
        assertNull(concern(x, listOf(x)))
    }

    @Test
    fun rapid() {
        val x = entry(0)
        assertEquals(Concern.Rapid, concern(x, listOf(x.copy(id = "b", amount = 100), x.copy(id = "c", amount = 200))))
    }

    @Test
    fun large() {
        val history = (1..6).map { entry(it) }
        assertEquals(Concern.Large, concern(entry(0, 150_000), history))
        assertNull(concern(entry(0, 149_999), history))
        assertNull(concern(entry(0, 150_000).copy(debit = false), history))
    }

    @Test
    fun shorterOtpExpiry() {
        assertEquals(45_000L, Parser.parse("example.com", true, "OTP 003456 expires in 45 seconds")?.validity)
        assertEquals(120_000L, validity("Use within 2 mins"))
        assertEquals(300_000L, validity("valid for 10 minutes"))
    }

    @Test
    fun alertLanguages() {
        assertEquals(setOf("en", "hi", "mni", "bn"), languages.keys)
        languages.values.forEach { assertTrue(it.speech.contains("%s")) }
    }
}
