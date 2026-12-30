package app.mailalert

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.util.zip.ZipInputStream
import java.io.ByteArrayOutputStream

class SafetyTest {
    private fun parse(text:String)=Parser.parse("alerts.sbi.co.in",true,text)
    private fun empty(text:String){
        assertFalse(text,parse(text)?.kind in listOf(Kind.Debit,Kind.Credit))
    }
    @Test fun audit(){
        empty("We have received a request to transfer INR 350. Please approve.")
        empty("Your payment of INR 499 was cancelled. No money was sent.")
        empty("INR 150 was not received.")
        empty("A refund of INR 350 has been initiated.")
        listOf("₹149 debited via UPI. Check your latest offer.",
            "₹100 debited. We have received your feedback.",
            "₹150 debited from your bank account.",
            "Your account has been debited by Rs. 10. Check pending transactions in the app."
        ).forEach { assertEquals(it,Kind.Debit,parse(it)?.kind) }
    }
    @Test fun negativeTemplates(){
        val cases=listOf("INR 250 was not credited","INR 250 will be credited",
            "Your refund is processing. INR 250 credited","Was INR 250 paid?",
            "We received your complaint about INR 250","Payment request for INR 250 received",
            "INR 250 debited. Transaction failed.","INR 250 credited. Click to claim",
            "INR 250 credited. Payment cancelled","INR 250 pending","INR 250 credited if you pay",
            "INR 250 not yet received","INR 250 credited and INR 350 debited",
            "INR 250 credited. Please approve the request.","Your account was credited INR 250.00 and debited INR 250.00",
            "Your request was received for ₹250","INR 250 credited. Payment reversed and debited INR 250")
        for(host in banks.values){
            for(text in cases) assertFalse(text,Parser.parse(host.substringBefore(" "),true,text)?.kind in listOf(Kind.Debit,Kind.Credit))
        }
    }
    @Test fun positiveTemplates(){
        for(host in banks.values){
            for(value in listOf("1","10","499","500","501","999.99","1,00,000.00")){
                val input="Your account XX1234 has been credited with INR "+value+" via UPI. Ref 123456789012"
                val a=Parser.parse(host.substringBefore(" "),true,input)!!
                assertEquals(Kind.Credit,a.kind)
                assertEquals(value.replace(",","").toBigDecimal().movePointRight(2).toLong(),a.amount)
                assertEquals("1234",a.last4)
                assertEquals(Kind.Review,Parser.parse(host.substringBefore(" "),false,input)?.kind)
            }
        }
    }
    @Test fun bankSpecific(){
        assertEquals(Kind.Debit,parse("A/c XX1234 debited on 15/03/2026 by INR 70")?.kind)
        assertEquals(Kind.Debit,Parser.parse("hdfcbank.com",true,"Spent on your HDFC Bank card XX1234 for INR 50")?.kind)
        assertEquals("Refund",parse("INR 100 reversed")?.event)
    }
    private val base=Entry("a",1,"Test",true,10000,"2222","UPI","=1+1 & <store>","ABC123456")
    @Test fun refunds(){
        val refund=base.copy(id="b",time=2,debit=false,event="Refund")
        val rows=listOf(base,refund,base.copy(id="c",event="Legacy"),base.copy(id="d",event="Ignored"))
        assertEquals(setOf("a","b"),matchedRefunds(rows))
        assertEquals(Totals(0,10000,10000),totals(rows))
        assertTrue(matchedRefunds(listOf(base,refund.copy(account="3333"))).isEmpty())
    }
    @Test fun hours(){
        assertTrue(openHour(23,22,6)); assertTrue(openHour(0,22,6)); assertFalse(openHour(6,22,6))
        assertTrue(openHour(8,8,8)); assertFalse(openHour(19,9,17))
        assertTrue(due(31,LocalDate.of(2024,2,29)))
    }
    @Test fun spreadsheetIsTextSafe(){
        val out=ByteArrayOutputStream()
        workbook(listOf(base),out)
        ZipInputStream(out.toByteArray().inputStream()).use { zip->
            val parts=generateSequence { zip.nextEntry }.associate { it.name to String(zip.readBytes()) }
            val xml=parts.getValue("xl/worksheets/sheet1.xml")
            assertTrue(xml.contains("=1+1 &amp; &lt;store&gt;"))
            assertFalse(xml.contains("<f>"))
            assertTrue(xml.contains("<v>100.00</v>"))
        }
    }
}
