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
data class Alert(val bank:String, val kind:Kind, val amount:Long=0, val last4:String="",
    val rail:String="", val party:String="", val balance:Long?=null, val ref:String="", val code:String="",val validity:Long=300000L,val event:String="",val paymentId:String="")

fun money(paise:Long):String = NumberFormat.getCurrencyInstance(Locale("en","IN")).apply {
    minimumFractionDigits = if (paise%100 == 0L) 0 else 2
}.format(paise.toBigDecimal().movePointLeft(2))

fun amountAllowed(paise:Long, minimum:Long, maximum:Long?, small:Boolean) =
    paise >= minimum && (maximum == null || paise <= maximum) && (small || paise >= 50000L)

object Parser {
    private val cash = Regex("""(?i)(?:₹|INR|Rs\.?)\s*([\d,]+(?:\.\d{1,2})?)(?!\d|[.,]\d)""")
    private val bal = Regex("""(?i)\b(?:avl|avail(?:able)?|closing|ledger|a/c)?\.?\s*bal(?:ance)?\b""")
    private val otp = Regex("""(?i)\b(?:OTP|one[ -]time (?:password|passcode|code)|verification code|login code)\b""")
    private val after = Regex("""(?i)^(?:\s+(?:for (?:your )?(?:login|transaction)|is|code))?[\s:=-]*(\d{4,8})\b""")
    private val before = Regex("""(?i)\b(\d{4,8})\s+(?:is )?(?:your |the )?$""")
    // A completion verb must be tied to the amount, not just present anywhere in the email.
    private val debit=Regex("""(?i)\b(?:debited|spent|paid|withdrawn|sent|transferred from|purchase of)\b""")
    private val credit=Regex("""(?i)\b(?:credited|received|refunded|reversed|deposited)\b""")
    private val stop=Regex("""(?i)\b(?:fail(?:ed|ure)?|declined|unsuccessful|cancel(?:l?ed|lation)?|denied|rejected|expired|incomplete|reversal pending|not|never|no (?:amount|funds?|money|payment)|couldn.t|wasn.t|hasn.t|could not|would be|will be|may be|to be|awaiting|initiated|in progress|scheduled|pending|processing|provisional|if|whether|please approve|approve|request(?:s|ed)?|collect|demand|offer|pre-approved|to pay|to receive|to credit|to debit|due|expected|tentative|unsuccessfully|rejected|disputed|dispute|discrepancy|unauthorised|unauthorized|blocked|incomplete|unsent|may have|notified of|to be paid|could be|might|would|should|can be|could be|is being)\b""")
    private val footer=Regex("""(?i)(?:[.!]\s+|\s+)(?:check (?:your )?(?:latest offer|pending transactions)|we have received your feedback|if (?:this was not you|you did not (?:make|initiate|authori[sz]e)|you suspect fraud|not you\b)|please do not share|do not share|never share|for offers|to report fraud)\b""")
    private val beforeMoney=Regex("""(?i)^(?:\s+(?:by|for|with|of|amount|in|rs|the|a|sum|is|successfully|via|upi|neft|imps)){0,6}[\s:=-]*$""")
    private val afterMoney=Regex("""(?i)^[\s:=-]*(?:(?:has been|was|is|successfully|has|been|amount|got)\s+){0,3}$""")
    private fun near(verb:MatchResult,value:MatchResult,s:String):Boolean {
        if(verb.range.last<value.range.first)
            return beforeMoney.matches(s.substring(verb.range.last+1,value.range.first))
        return afterMoney.matches(s.substring(value.range.last+1,verb.range.first))
    }
    private fun special(bank:String,s:String):Kind? = when(bank) {
        "ICICI" -> when {
            Regex("""(?i)online .{0,50}is successful towards .{1,80}from your""").containsMatchIn(s)->Kind.Debit
            Regex("""(?i)cash deposit of .{1,35}has been done in your account""").containsMatchIn(s)->Kind.Credit
            else->null
        }
        "SBI" -> if(Regex("""(?i)\b(?:a/c|acct|account) [x*\d]+ debited on [\d/-]+ by (?:inr|rs|₹)""").containsMatchIn(s)) Kind.Debit else null
        "HDFC" -> if(Regex("""(?i)\bspent on (?:your )?hdfc bank card [x*\d]+ (?:for|amount) (?:rs|inr|₹)""").containsMatchIn(s)) Kind.Debit else null
        else -> null
    }
    private val account = Regex("""(?i)(?:a/c|acct|account|card)(?:\s*(?:no\.?|number|ending(?: in| with)?|[x*:#.-]))*\s*\d*(\d{4})\b""")
    private val reference = Regex("""(?i)\b(?:ref(?:erence)?|rrn|txn id)\s*(?:no\.?|number|id)?[\s:#.-]*([A-Z0-9]{6,32})\b""")
    private fun paise(m:MatchResult?) = m?.groupValues?.get(1)?.replace(",","")?.toBigDecimalOrNull()
        ?.movePointRight(2)?.takeIf { it.signum()>=0 && it.precision()<=16 }?.toLong()

    fun parse(domain:String, authenticated:Boolean, text:String):Alert? {
        val host = domain.lowercase()
        val bank = banks.entries.firstOrNull { (_,domains) ->
            domains.split(" ").any { host==it || host.endsWith("."+it) }
        }?.key
        val s = text.take(12000).replace(Regex("""[\s\u00a0]+""")," ")
        val review = Alert("Email", Kind.Review)
        val codes = otp.findAll(s).mapNotNull {
            val prefix = s.substring(0,it.range.first).takeLast(45)
            val suffix = s.substring(it.range.last+1)
            after.find(suffix)?.groupValues?.get(1) ?: before.find(prefix)?.groupValues?.get(1)
        }.distinct().toList()
        if (codes.isNotEmpty()) return if (authenticated && codes.size==1)
            Alert(bank ?: host, Kind.OTP,code=codes.first(),validity=validity(s)) else review
        if (bank==null) return null
        if (otp.containsMatchIn(s) && !debit.containsMatchIn(s) && !credit.containsMatchIn(s)) return review
        if(Regex("""(?i)\b(?:failed|cancelled|canceled|unsuccessful|declined|rejected|denied)\b""").containsMatchIn(s)) return null
        val statement=footer.find(s)?.let { s.take(it.range.first) } ?: s
        if(stop.containsMatchIn(statement) || statement.contains("?") ||
            Regex("""(?i)\b(?:click|visit|verify now|login now|claim now|payment link|share otp)\b""").containsMatchIn(statement)) return null
        val head=bal.find(statement)?.let { statement.take(it.range.first) } ?: statement
        val values=cash.findAll(head).toList()
        if(values.isEmpty()) return null
        if(values.any { !Regex("""(?:\d{1,12}|\d{1,3}(?:,\d{3})+|\d{1,2}(?:,\d{2})*,\d{3})(?:\.\d{1,2})?""").matches(it.groupValues[1].trimEnd(',')) }) return review
        val amounts=values.mapNotNull(::paise).distinct()
        if(values.any { paise(it)==null || (paise(it) ?: 0)>99999999999999L }) return review
        val template=special(bank,head)
        val out=debit.findAll(head).any { v->values.any { near(v,it,head) } } || template==Kind.Debit
        val into=credit.findAll(head).any { v->values.any { near(v,it,head) } } || template==Kind.Credit
        if(!out && !into) return if(debit.containsMatchIn(head)||credit.containsMatchIn(head)) review else null
        if (!authenticated || amounts.size!=1 || out==into || amounts.first()==0L) return review
        val reversal=Regex("""(?i)\b(?:refund(?:ed)?|reversal|reversed)\b""").containsMatchIn(head)
        if(reversal && out) return review
        if(into && Regex("""(?i)\breceived\s+(?:a |an |your )?(?:message|complaint|instruction|application|query|mandate|invoice|bill|feedback)\b""").containsMatchIn(head)) return review
        val kind = if(out) Kind.Debit else Kind.Credit
        val partyPattern = if(out) "(?:paid to|to|at|towards)" else "from"
        val party = Regex("""(?i)\b$partyPattern\s+([a-z][a-z0-9 .&@_-]{1,45}?)(?=\s+(?:on|via|from|ref|using|through|avl|upi|at)\b|[.,;]|$)""")
            .find(head)?.groupValues?.get(1)?.trim().orEmpty()
        return Alert(bank,kind,amounts.first(),account.find(s)?.groupValues?.get(1).orEmpty(),
            Regex("""(?i)\b(UPI|IMPS|NEFT|RTGS|ATM|card|POS)\b""").find(s)?.value?.uppercase().orEmpty(),
            party,bal.find(s)?.let { paise(cash.find(s,it.range.last+1)) },
            reference.find(s)?.groupValues?.get(1)?.uppercase()?.takeIf { it.any(Char::isDigit) }.orEmpty(),
            event=if(reversal) "Refund" else "",paymentId=Regex("""\bpay_[A-Za-z0-9]{10,30}\b""").find(head)?.value.orEmpty())
    }
}

fun codeLifetime(received:Long,now:Long)=(received-now+300000L).coerceIn(0L,300000L)
fun queryStart(connected:Long,last:Long)=maxOf(connected,last-120000L)
fun eligible(received:Long,connected:Long,now:Long,kind:Kind) =
    received>=connected && received>now-86400000L && (kind!=Kind.OTP || codeLifetime(received,now)>0)

fun validity(text:String):Long {
    val expiry=Regex("""(?i)\b(?:valid for|expires? in|within)\s+(\d{1,3})\s*(min(?:ute)?s?|sec(?:ond)?s?)\b""")
    return expiry.findAll(text).map { match->
        match.groupValues[1].toLong() * (if(match.groupValues[2].startsWith("s",true)) 1000L else 60000L)
    }.minOrNull()?.coerceAtMost(300000L) ?: 300000L
}
