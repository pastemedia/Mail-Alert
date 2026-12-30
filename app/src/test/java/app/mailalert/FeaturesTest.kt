package app.mailalert

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class FeaturesTest {
    // Wording adapted from historical snippets. Identifiers, amounts and merchants are synthetic.
    @Test fun cashDeposit(){
        val a=Parser.parse("icici.bank.in",true,
            "ICICI Bank Transaction Alert Dear Customer, a cash deposit of Rs. 499 has been done in your Account XX4521 on 12-01-2025 Transaction Reference Number - AB123456")!!
        assertEquals(Kind.Credit,a.kind)
        assertEquals(49900L,a.amount)
        assertEquals("4521",a.last4)
        assertEquals("AB123456",a.ref)
    }
    @Test fun successfulOnlinePayment(){
        val a=Parser.parse("icicibank.com",true,
            "Transaction Alert for ICICI Bank Dear customer, Online transfer of INR 10 is successful towards Test Shop from your savings account XX1122 on 10 Jan.")!!
        assertEquals(Kind.Debit,a.kind)
        assertEquals("Test Shop",a.party)
        assertEquals(1000L,a.amount)
    }
    @Test fun collectIsNotIncome(){
        assertNull(Parser.parse("alerts.sbi.co.in",true,"Transaction alert from SBI. Collect Txn 112233 received for Rs. 50"))
    }
    @Test fun failedDeposit(){
        assertNull(Parser.parse("icici.bank.in",true,"Cash deposit of Rs. 20 has been done in your account. Transaction failed."))
    }
    private val today=LocalDate.of(2025,5,3)
    private fun entry(days:Int,amount:Long=30000L,party:String="Store",id:String=days.toString())=
        Entry(id,today.minusDays(days.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            "Test",true,amount,"2222","UPI",party,"")

    @Test fun monthly(){
        val guess=recurring(listOf(entry(61),entry(31),entry(0)),today).single()
        assertEquals(today.plusMonths(1),guess.next)
    }
    @Test fun weekly(){
        assertEquals(7,recurring(listOf(entry(14),entry(7),entry(0)),today).single().days)
    }
    @Test fun noFalseSubscriptions(){
        val rows=listOf(entry(14),entry(7))
        assertTrue(recurring(rows+entry(0,party="Other"),today).isEmpty())
        assertTrue(recurring(rows+entry(0,amount=200),today).isEmpty())
        assertTrue(recurring(rows+entry(0).copy(debit=false),today).isEmpty())
        assertTrue(recurring(rows+entry(0),today.plusMonths(2)).isEmpty())
    }
    @Test fun repeated(){
        val x=entry(0)
        assertEquals(Concern.Repeat,concern(x,listOf(x.copy(id="b",time=x.time-30000))))
        assertNull(concern(x,listOf(x.copy(id="b",account="3333"))))
        assertNull(concern(x,listOf(x)))
    }
    @Test fun rapid(){
        val x=entry(0)
        assertEquals(Concern.Rapid,concern(x,listOf(x.copy(id="b",amount=100),x.copy(id="c",amount=200))))
    }
    @Test fun large(){
        val history=(1..6).map { entry(it) }
        assertEquals(Concern.Large,concern(entry(0,150000),history))
        assertNull(concern(entry(0,149999),history))
        assertNull(concern(entry(0,150000).copy(debit=false),history))
    }
    @Test fun shorterOtpExpiry(){
        assertEquals(45000L,Parser.parse("example.com",true,"OTP 003456 expires in 45 seconds")?.validity)
        assertEquals(120000L,validity("Use within 2 mins"))
        assertEquals(300000L,validity("valid for 10 minutes"))
    }
    @Test fun alertLanguages(){
        assertEquals(setOf("en","hi","mni","bn"),languages.keys)
        languages.values.forEach { assertTrue(it.speech.contains("%s")) }
    }
}
