package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Comprehensive real-world style benchmark across all 10 supported Indian banks:
 * UPI debits/credits, credit card spends, VPA & Info: UPI extraction, credit-limit exclusion,
 * foreign-currency demotion, forwarded-thread blocking, HTML stub fallback, and zero-false-positive safety.
 */
class BankCorpusTest {
    @Test
    fun realisticHdfcTemplatesExtractRefAccountVpaAndCreditCard() {
        val upiDebit = Parser.parse(
            "alerts.hdfcbank.com",
            true,
            "Dear Customer, Rs. 500.00 has been debited from account **4521 to VPA merchant@okaxis on 15-03-26. Your UPI transaction reference number is 607412345678."
        )!!
        assertEquals(Kind.Debit, upiDebit.kind)
        assertEquals(50_000L, upiDebit.amount)
        assertEquals("4521", upiDebit.last4)
        assertEquals("607412345678", upiDebit.ref)
        assertEquals("merchant@okaxis", upiDebit.party)
        assertEquals("UPI", upiDebit.rail)

        val cardSpend = Parser.parse(
            "hdfcbank.com",
            true,
            "Thank you for using your HDFC Bank Credit Card ending 8821 for Rs 1,299.00 at AMAZON PAY INDIA on 15-03-2026. Available Credit Limit: INR 98,701.00."
        )!!
        assertEquals(Kind.Debit, cardSpend.kind)
        assertEquals(129_900L, cardSpend.amount)
        assertEquals("8821", cardSpend.last4)
        assertEquals("AMAZON PAY INDIA", cardSpend.party)
        assertNull(cardSpend.balance)

        val upiCredit = Parser.parse(
            "alerts.hdfcbank.com",
            true,
            "Rs. 2,500.00 is successfully credited to your account **4521 by VPA rahul@ybl on 15-03-26. UPI Ref No 607499887766."
        )!!
        assertEquals(Kind.Credit, upiCredit.kind)
        assertEquals(250_000L, upiCredit.amount)
        assertEquals("rahul@ybl", upiCredit.party)
        assertEquals("607499887766", upiCredit.ref)
    }

    @Test
    fun realisticIciciSbiAxisKotakTemplates() {
        val iciciUpi = Parser.parse(
            "alerts.icicibank.com",
            true,
            "Dear Customer, Your ICICI Bank Account XX1234 has been debited with INR 450.00 on 15-Mar-26. Info: UPI/607412345678/SWIGGY. The Available Balance is INR 12,345.67."
        )!!
        assertEquals(Kind.Debit, iciciUpi.kind)
        assertEquals(45_000L, iciciUpi.amount)
        assertEquals("1234", iciciUpi.last4)
        assertEquals("607412345678", iciciUpi.ref)
        assertEquals("SWIGGY", iciciUpi.party)
        assertEquals(1_234_567L, iciciUpi.balance)

        val iciciCard = Parser.parse(
            "icici.bank.in",
            true,
            "Dear Customer, Your ICICI Bank Credit Card XX4521 has been used for a transaction of INR 1,499.00 on Mar 15, 2026 at FLIPKART. Avl Limit: INR 75,000.00."
        )!!
        assertEquals(Kind.Debit, iciciCard.kind)
        assertEquals(149_900L, iciciCard.amount)
        assertEquals("4521", iciciCard.last4)
        assertEquals("FLIPKART", iciciCard.party)

        val sbiTransfer = Parser.parse(
            "alerts.sbi.co.in",
            true,
            "Dear Customer, Your A/C XXXXX123456 has a debit by transfer of Rs 350.00 on 15/03/26. Refno 607412345678. Available Balance Rs. 9,500.00"
        )!!
        assertEquals(Kind.Debit, sbiTransfer.kind)
        assertEquals(35_000L, sbiTransfer.amount)
        assertEquals("3456", sbiTransfer.last4)
        assertEquals("607412345678", sbiTransfer.ref)

        val axisUpi = Parser.parse(
            "alerts.axisbank.com",
            true,
            "Transaction alert: Amount Debited: INR 799.00 from A/c no. XX4521 on 15-03-2026. Info- UPI/P2M/607412345678/UBER INDIA."
        )!!
        assertEquals(Kind.Debit, axisUpi.kind)
        assertEquals(79_900L, axisUpi.amount)
        assertEquals("607412345678", axisUpi.ref)
        assertEquals("UBER INDIA", axisUpi.party)

        val kotakSent = Parser.parse(
            "alerts.kotak.com",
            true,
            "Sent Rs.150.00 from Kotak Bank AC X4521 to merchant@ybl on 15-03-26. UPI Ref 607412345678."
        )!!
        assertEquals(Kind.Debit, kotakSent.kind)
        assertEquals(15_000L, kotakSent.amount)
        assertEquals("4521", kotakSent.last4)
        assertEquals("merchant@ybl", kotakSent.party)
    }

    @Test
    fun foreignCurrencyAndCreditLimitNeverProduceFakeInrDebit() {
        val foreignWithLimit = Parser.parse(
            "alerts.hdfcbank.com",
            true,
            "USD 25.00 spent on your HDFC Bank Credit Card XX4521 at OPENAI. Available Credit Limit: INR 50,000.00."
        )
        assertEquals(Kind.Review, foreignWithLimit?.kind)

        val eurSpend = Parser.parse(
            "alerts.axisbank.com",
            true,
            "EUR 19.99 spent on Axis Bank Card XX1122 (approx INR 1,800.00)."
        )
        assertEquals(Kind.Review, eurSpend?.kind)
    }

    @Test
    fun forwardedAndRepliedEmailsNeverConfirmPaymentsOrOtps() {
        val forwardedDebit = Parser.parse(
            "alerts.hdfcbank.com",
            true,
            "Fwd: Rs. 500.00 debited from account XX4521 via UPI."
        )
        assertEquals(Kind.Review, forwardedDebit?.kind)

        val repliedOtp = Parser.parse(
            "alerts.sbi.co.in",
            true,
            "Re: Your OTP is 482916 for login."
        )
        assertEquals(Kind.Review, repliedOtp?.kind)

        val inlineForward = Parser.parse(
            "alerts.icicibank.com",
            true,
            "---------- Forwarded message --------- Rs. 1000 credited to your account XX1234."
        )
        assertEquals(Kind.Review, inlineForward?.kind)
    }

    @Test
    fun htmlStubPlainTextFallsBackToHtmlBody() {
        val stubPlain = "Please view this email in an HTML-compatible email client."
        val richHtml = """
            <html><head><style>body { font-size: 14px; }</style></head>
            <body><p>Dear Customer, Rs. 320.00 has been debited from account **4521 to VPA coffee@okhdfcbank via UPI.</p></body></html>
        """.trimIndent()
        val chosen = MailExtractor.selectBestBody(stubPlain, richHtml)
        assertTrue(chosen.contains("Rs. 320.00"))
        assertFalse(chosen.contains("HTML-compatible"))

        val parsed = Parser.parse("alerts.hdfcbank.com", true, chosen)!!
        assertEquals(Kind.Debit, parsed.kind)
        assertEquals(32_000L, parsed.amount)
        assertEquals("4521", parsed.last4)
    }

    @Test
    fun zeroFalsePositivesAcrossAdversarialAndAmbiguousCorpus() {
        val negatives = listOf(
            "Your credit card statement is generated. Total amount due is INR 14,500.00.",
            "Minimum amount due INR 750.00 to be paid by 25 Mar.",
            "Pre-approved personal loan of INR 5,00,000 available now. Click to apply.",
            "UPI collect request for Rs. 2,000.00 received from unknown@upi. Please approve.",
            "Your auto-debit mandate of INR 499 is scheduled for tomorrow.",
            "Transaction of INR 1,200.00 on Card XX4521 was declined due to insufficient funds.",
            "Dispute raised for INR 850.00 debited earlier. Investigation in progress.",
            "Available credit limit on card XX4521 is INR 1,20,000.00.",
            "Would you like to convert INR 5,000 to EMI?",
            "Your payment of INR 300 was unsuccessful and has not been debited."
        )
        for (body in negatives) {
            val res = Parser.parse("alerts.hdfcbank.com", true, body)
            assertNotEquals("False Debit on: $body", Kind.Debit, res?.kind)
            assertNotEquals("False Credit on: $body", Kind.Credit, res?.kind)
        }
    }
}
