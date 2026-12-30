package app.mailalert

import java.text.NumberFormat
import java.util.Locale

val banks = linkedMapOf(
    "SBI" to "sbi.co.in onlinesbi.com sbi.bank.in",
    "HDFC" to "hdfcbank.com hdfc.bank.in",
    "ICICI" to "icicibank.com icici.bank.in",
    "Axis" to "axisbank.com axis.bank.in",
    "PNB" to "pnbindia.in pnb.bank.in",
    "Bank of Baroda" to "bankofbaroda.in bob.bank.in",
    "Canara" to "canarabank.com canara.bank.in",
    "Union Bank" to "unionbankofindia.bank.in unionbankofindia.co.in unionbankofindia.com",
    "Kotak" to "kotak.com kotak.bank.in",
    "Federal" to "federalbank.co.in federal.bank.in"
)

enum class Kind { Debit, Credit, OTP, Review }

data class Alert(
    val bank: String,
    val kind: Kind,
    val amount: Long = 0,
    val last4: String = "",
    val rail: String = "",
    val party: String = "",
    val balance: Long? = null,
    val ref: String = "",
    val code: String = "",
    val validity: Long = 300_000L,
    val event: String = "",
    val paymentId: String = ""
)

fun money(paise: Long): String =
    NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply {
        minimumFractionDigits = if (paise % 100 == 0L) 0 else 2
    }.format(paise.toBigDecimal().movePointLeft(2))

fun amountAllowed(paise: Long, minimum: Long, maximum: Long?, small: Boolean): Boolean =
    paise >= minimum && (maximum == null || paise <= maximum) && (small || paise >= 50_000L)

object Parser {
    private val whitespace = Regex("""[\s\u00a0]+""")
    private val urlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val cash = Regex("""(?i)(?:₹|INR|Rs\.?)\s*([\d,]+(?:\.\d{1,2})?)(?!\d|[.,]\d)""")
    private val foreignCurrency = Regex(
        """(?i)(?:\b(?:USD|EUR|GBP|AED|SGD|AUD|CAD|JPY|CHF|THB|MYR)\s*[\d,]+(?:\.\d{1,2})?|(?:US\$|\$|€|£)\s*[\d,]+(?:\.\d{1,2})?)"""
    )
    private val validAmountFormat =
        Regex("""(?:\d{1,12}|\d{1,3}(?:,\d{3})+|\d{1,2}(?:,\d{2})*,\d{3})(?:\.\d{1,2})?""")

    // Split off trailing balance or credit-limit disclosures so they are never mistaken for transaction amounts.
    private val trailingSummary = Regex(
        """(?i)\b(?:avl|avail(?:able)?|closing|ledger|a/c|total|credit|outstanding)?\.?\s*(?:bal(?:ance)?|credit\s+limit|limit)\b"""
    )
    private val balOnly = Regex("""(?i)\b(?:avl|avail(?:able)?|closing|ledger|a/c)?\.?\s*bal(?:ance)?\b""")

    private val otp = Regex("""(?i)\b(?:OTP|one[ -]time (?:password|passcode|code)|verification code|login code)\b""")
    private val afterCode = Regex("""(?i)^(?:\s+(?:for (?:your )?(?:login|transaction)|is|code))?[\s:=-]*(\d{4,8})\b""")
    private val beforeCode = Regex("""(?i)\b(\d{4,8})\s+(?:is )?(?:your |the )?$""")

    // A completion verb must be tied to the amount, not just present anywhere in the email.
    private val debit = Regex("""(?i)\b(?:debited|spent|paid|withdrawn|sent|transferred from|purchase of)\b""")
    private val credit = Regex("""(?i)\b(?:credited|received|refunded|reversed|deposited)\b""")
    private val hardFailure = Regex("""(?i)\b(?:failed|cancelled|canceled|unsuccessful|declined|rejected|denied)\b""")
    private val stop = Regex(
        """(?i)\b(?:fail(?:ed|ure)?|declined|unsuccessful|cancel(?:l?ed|lation)?|denied|rejected|expired|incomplete|""" +
            """reversal pending|not|never|no (?:amount|funds?|money|payment)|couldn.t|wasn.t|hasn.t|could not|""" +
            """would be|will be|may be|to be|awaiting|initiated|in progress|scheduled|pending|processing|provisional|""" +
            """if|whether|please approve|approve|request(?:s|ed)?|collect|demand|offer|pre-approved|""" +
            """to pay|to receive|to credit|to debit|due|expected|tentative|unsuccessfully|disputed|dispute|""" +
            """discrepancy|unauthorised|unauthorized|blocked|unsent|may have|notified of|to be paid|""" +
            """could be|might|would|should|can be|is being)\b"""
    )
    private val phishingAction =
        Regex("""(?i)\b(?:click|visit|verify now|login now|claim now|payment link|share otp)\b""")

    // Common bank email footers, fraud-reporting disclaimers, and help blocks stripped before stop-word checks.
    private val footer = Regex(
        """(?i)(?:[.!]\s+|\s+)(?:""" +
            """check (?:your )?(?:latest offer|pending transactions)|""" +
            """we have received your feedback|""" +
            """if (?:this was not you|you did not (?:make|initiate|authori[sz]e|perform|do)|""" +
            """you (?:have not|haven't) (?:made|initiated|authori[sz]ed|done)|you suspect fraud|not you\b|not done by you)|""" +
            """in case (?:you (?:did not|have not|haven't)|this was not|of any discrepancy)|""" +
            """didn't recogni[sz]e|not recogni[sz]e|not you\?|""" +
            """(?:have )?questions\?|need help\?|""" +
            """(?:to )?report (?:fraud|an? unauthori[sz]ed)|click here to block|sms block|""" +
            """for (?:any )?(?:queries|assistance|discrepancy|offers|further details)|""" +
            """(?:please )?do not share|never share|""" +
            """this is an? (?:auto[- ]?generated|system[- ]?generated)|""" +
            """please do not reply|do not reply|warm regards|sincerely|disclaimer\s*:""" +
            """)"""
    )

    private val beforeMoney =
        Regex("""(?i)^(?:\s+(?:by|for|with|of|amount|in|rs|the|a|sum|is|successfully|via|upi|neft|imps)){0,6}[\s:=-]*$""")
    private val afterMoney =
        Regex("""(?i)^[\s:=-]*(?:(?:has been|was|is|successfully|has|been|amount|got)\s+){0,3}$""")

    private val account =
        Regex("""(?i)\b(?:a/c|ac|acct|account|card)(?:\s*(?:no\.?|number|ending(?:\s+in|\s+with)?|[x*:#.-]))*\s*[x*]*\d*(\d{4})\b""")
    private val reference = Regex(
        """(?i)\b(?:(?:upi\s+)?(?:txn|transaction)?\s*ref(?:erence)?|refno|rrn|txn\s*id|utr)(?:\s*(?:no\.?|number|id))?(?:\s+is)?[\s:#.-]*([A-Z0-9]{6,32})\b"""
    )
    private val upiInfoPattern =
        Regex("""(?i)\binfo\s*[:-]?\s*upi/(?:p2[ma]/)?([A-Z0-9]{6,32})/([a-z][a-z0-9 .&@_-]{1,45}?)(?=[.,;\n]|$)""")
    private val railPattern = Regex("""(?i)\b(UPI|IMPS|NEFT|RTGS|ATM|card|POS)\b""")
    private val reversalPattern = Regex("""(?i)\b(?:refund(?:ed)?|reversal|reversed)\b""")
    private val nonFinancialReceived = Regex(
        """(?i)\breceived\s+(?:a |an |your )?(?:message|complaint|instruction|application|query|mandate|invoice|bill|feedback)\b"""
    )
    private val razorpayPaymentId = Regex("""\bpay_[A-Za-z0-9]{10,30}\b""")

    private val amt = """(?:inr|rs\.?|₹)\s*[\d,]+(?:\.\d{1,2})?"""
    private val acWord = """(?:a/c|ac|acct|account|card)"""

    private fun near(verb: MatchResult, value: MatchResult, text: String): Boolean {
        if (verb.range.last < value.range.first) {
            return beforeMoney.matches(text.substring(verb.range.last + 1, value.range.first))
        }
        return afterMoney.matches(text.substring(value.range.last + 1, verb.range.first))
    }

    private fun special(bank: String, head: String): Kind? = when (bank) {
        "ICICI" -> when {
            Regex("""(?i)online .{0,50}is successful towards .{1,80}from your""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)cash deposit of .{1,35}has been done in your account""").containsMatchIn(head) -> Kind.Credit
            Regex("""(?i)credit card [x*\d]+ has been used for a transaction of $amt""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)(?:icici bank )?$acWord [x*\d]+ (?:is|has been) debited (?:for|with|by) $amt""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)(?:icici bank )?$acWord [x*\d]+ (?:is|has been) credited (?:for|with|by) $amt""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "SBI" -> when {
            Regex("""(?i)\b$acWord [x*\d]+ debited on [\d/-]+ by (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$acWord [x*\d]+ credited (?:on [\d/-]+ )?by (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Credit
            Regex("""(?i)\b$acWord [x*\d]+ has a debit(?: by [a-z]+)? of $amt""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$acWord [x*\d]+ has a credit(?: by [a-z]+)? of $amt""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "HDFC" -> when {
            Regex("""(?i)\bspent on (?:your )?hdfc bank card [x*\d]+ (?:for|amount) (?:rs\.?|inr|₹)""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\bthank you for using (?:your )?hdfc bank (?:credit |debit )?card .{0,30}for $amt""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$amt\s+(?:is |has been )?(?:successfully )?debited from (?:your )?(?:hdfc bank )?$acWord""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$amt\s+(?:is |has been )?(?:successfully )?credited to (?:your )?(?:hdfc bank )?$acWord""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Axis" -> when {
            Regex("""(?i)\bamount debited\s*[:=-]?\s*(?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\bamount credited\s*[:=-]?\s*(?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Credit
            Regex("""(?i)\bthank you for using (?:your )?axis bank (?:credit |debit )?card .{0,30}for $amt""").containsMatchIn(head) -> Kind.Debit
            else -> null
        }
        "PNB" -> when {
            Regex("""(?i)\b$acWord [x*\d]+ (?:is|has been) debited (?:with|by|for) (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$acWord [x*\d]+ (?:is|has been) credited (?:with|by|for) (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Bank of Baroda" -> when {
            Regex("""(?i)\b$amt\s+(?:is |has been )?debited from (?:your )?(?:bob )?$acWord""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$amt\s+(?:is |has been )?credited to (?:your )?(?:bob )?$acWord""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Canara" -> when {
            Regex("""(?i)\ban amount of $amt\s+has been debited""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\ban amount of $amt\s+has been credited""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Union Bank" -> when {
            Regex("""(?i)\b$acWord [x*\d]+ (?:is|has been) debited (?:for|with|by) (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$acWord [x*\d]+ (?:is|has been) credited (?:for|with|by) (?:inr|rs\.?|₹)""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Kotak" -> when {
            Regex("""(?i)\bsent $amt\s+from (?:your )?kotak""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\breceived $amt\s+in (?:your )?kotak""").containsMatchIn(head) -> Kind.Credit
            Regex("""(?i)\b$amt\s+(?:is|has been) debited from (?:your )?kotak""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$amt\s+(?:is|has been) credited to (?:your )?kotak""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        "Federal" -> when {
            Regex("""(?i)\b$amt\s+(?:is |has been )?debited from (?:your )?(?:federal bank )?$acWord""").containsMatchIn(head) -> Kind.Debit
            Regex("""(?i)\b$amt\s+(?:is |has been )?credited to (?:your )?(?:federal bank )?$acWord""").containsMatchIn(head) -> Kind.Credit
            else -> null
        }
        else -> null
    }

    private fun paise(match: MatchResult?): Long? =
        match?.groupValues?.get(1)
            ?.replace(",", "")
            ?.toBigDecimalOrNull()
            ?.movePointRight(2)
            ?.takeIf { it.signum() >= 0 && it.precision() <= 16 }
            ?.toLong()

    private fun extractParty(isDebit: Boolean, head: String, upiInfo: MatchResult?): String {
        val partyPattern = if (isDebit) {
            """(?:paid to|trf to|to vpa|to|at|towards)"""
        } else {
            """(?:from vpa|by vpa|from|by)"""
        }
        val direct = Regex(
            """(?i)\b$partyPattern\s+([a-z][a-z0-9 .&@_-]{1,45}?)(?=\s+(?:on|via|from|ref|using|through|avl|upi|at|your|the)\b|[.,;]|$)"""
        ).find(head)?.groupValues?.get(1)?.trim().orEmpty()
        if (direct.isNotEmpty()) return direct
        return upiInfo?.groupValues?.get(2)?.trim().orEmpty()
    }

    fun parse(domain: String, authenticated: Boolean, text: String): Alert? {
        val host = domain.lowercase()
        val bank = banks.entries.firstOrNull { (_, domains) ->
            domains.split(" ").any { host == it || host.endsWith(".$it") }
        }?.key

        val normalized = text.take(12_000).replace(whitespace, " ")
        val review = Alert("Email", Kind.Review)

        // Never treat forwarded or replied threads as live banking transactions or OTPs.
        if (MailExtractor.isForwardedOrReply(normalized, normalized)) {
            return if (bank != null) review else null
        }

        val codes = otp.findAll(normalized).mapNotNull { match ->
            val prefix = normalized.substring(0, match.range.first).takeLast(45)
            val suffix = normalized.substring(match.range.last + 1)
            afterCode.find(suffix)?.groupValues?.get(1)
                ?: beforeCode.find(prefix)?.groupValues?.get(1)
        }.distinct().toList()

        if (codes.isNotEmpty()) {
            return if (authenticated && codes.size == 1) {
                Alert(bank ?: host, Kind.OTP, code = codes.first(), validity = validity(normalized))
            } else {
                review
            }
        }

        if (bank == null) return null
        if (otp.containsMatchIn(normalized) && !debit.containsMatchIn(normalized) && !credit.containsMatchIn(normalized)) {
            return review
        }

        val statementRaw = footer.find(normalized)?.let { normalized.take(it.range.first) } ?: normalized
        val statement = statementRaw.replace(urlPattern, " ")

        if (hardFailure.containsMatchIn(statement)) return null
        if (stop.containsMatchIn(statement) || statement.contains("?") || phishingAction.containsMatchIn(statement)) {
            return null
        }

        val head = trailingSummary.find(statement)?.let { statement.take(it.range.first) } ?: statement

        // Foreign currency transactions (e.g., USD/EUR card spends) require manual review instead of guessing INR.
        if (foreignCurrency.containsMatchIn(head)) {
            return review
        }

        val values = cash.findAll(head).toList()
        if (values.isEmpty()) return null
        if (values.any { !validAmountFormat.matches(it.groupValues[1].trimEnd(',')) }) return review

        val amounts = values.mapNotNull(::paise).distinct()
        if (values.any { paise(it) == null || (paise(it) ?: 0L) > 99_999_999_999_999L }) return review

        val template = special(bank, head)
        val isDebit = debit.findAll(head).any { verb -> values.any { near(verb, it, head) } } || template == Kind.Debit
        val isCredit = credit.findAll(head).any { verb -> values.any { near(verb, it, head) } } || template == Kind.Credit

        if (!isDebit && !isCredit) {
            return if (debit.containsMatchIn(head) || credit.containsMatchIn(head)) review else null
        }
        if (!authenticated || amounts.size != 1 || isDebit == isCredit || amounts.first() == 0L) {
            return review
        }

        val isReversal = reversalPattern.containsMatchIn(head)
        if (isReversal && isDebit) return review
        if (isCredit && nonFinancialReceived.containsMatchIn(head)) return review

        val kind = if (isDebit) Kind.Debit else Kind.Credit
        val upiInfo = upiInfoPattern.find(normalized)
        val party = extractParty(isDebit, head, upiInfo)

        val last4 = account.find(normalized)?.groupValues?.get(1).orEmpty()
        val rail = railPattern.find(normalized)?.value?.uppercase().orEmpty()
        val balance = balOnly.find(normalized)?.let { paise(cash.find(normalized, it.range.last + 1)) }
        val ref = (
            reference.find(normalized)?.groupValues?.get(1)
                ?: upiInfo?.groupValues?.get(1)
            )?.uppercase()?.takeIf { it.any(Char::isDigit) }.orEmpty()
        val paymentId = razorpayPaymentId.find(head)?.value.orEmpty()

        return Alert(
            bank = bank,
            kind = kind,
            amount = amounts.first(),
            last4 = last4,
            rail = rail,
            party = party,
            balance = balance,
            ref = ref,
            event = if (isReversal) "Refund" else "",
            paymentId = paymentId
        )
    }
}

fun codeLifetime(received: Long, now: Long): Long = (received - now + 300_000L).coerceIn(0L, 300_000L)

fun queryStart(connected: Long, last: Long): Long = maxOf(connected, last - 120_000L)

fun eligible(received: Long, connected: Long, now: Long, kind: Kind): Boolean =
    received >= connected && received > now - 86_400_000L && (kind != Kind.OTP || codeLifetime(received, now) > 0)

fun validity(text: String): Long {
    val expiry = Regex("""(?i)\b(?:valid for|expires? in|within)\s+(\d{1,3})\s*(min(?:ute)?s?|sec(?:ond)?s?)\b""")
    return expiry.findAll(text).map { match ->
        match.groupValues[1].toLong() * (if (match.groupValues[2].startsWith("s", true)) 1_000L else 60_000L)
    }.minOrNull()?.coerceAtMost(300_000L) ?: 300_000L
}
