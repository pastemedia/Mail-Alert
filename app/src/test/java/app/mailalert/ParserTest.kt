package app.mailalert

import org.junit.Assert.*
import org.junit.Test

class ParserTest {
    private fun parse(s:String)=Parser.parse("alerts.hdfcbank.com",true,s)
    @Test fun values(){
        listOf(1L,10L,499L,500L,501L).forEach {
            assertEquals(it*100,parse("INR "+it+" debited")?.amount)
            assertEquals(it>=500,amountAllowed(it*100,0,null,false))
            assertTrue(amountAllowed(it*100,0,null,true))
        }
        assertTrue(amountAllowed(50000,50000,50000,true))
        assertFalse(amountAllowed(50001,0,50000,true))
    }
    @Test fun balanceIsSeparate(){
        val result=parse("Rs. 125.50 debited from A/c XX4521 via UPI paid to ABC Store on 10 Jan. Ref 123456789012 Avl Bal INR 1,23,400.02")!!
        assertEquals(12550L,result.amount)
        assertEquals(12340002L,result.balance)
        assertEquals("4521",result.last4)
        assertEquals("UPI",result.rail)
        assertEquals("ABC Store",result.party)
        assertEquals("123456789012",result.ref)
    }
    @Test fun credits(){
        listOf("credited","refunded","reversed","deposited","received").forEach {
            assertEquals(Kind.Credit,parse("₹350 "+it+" from Rahul.")?.kind)
        }
    }
    @Test fun noPayment(){
        listOf("payment failed","will be","not","collect request","pending","offer","declined").forEach {
            assertNull(parse("INR 10 "+it+" debited"))
        }
        assertNull(parse("Your available balance is ₹120."))
    }
    @Test fun ambiguous(){
        assertEquals(Kind.Review,parse("INR 20 debited and INR 10 credited")?.kind)
        assertEquals(Kind.Review,parse("INR 100 debited fee Rs 2")?.kind)
    }
    @Test fun trust(){
        assertNull(Parser.parse("hdfcbank.com.evil.test",true,"₹1 paid"))
        assertEquals(Kind.Review,Parser.parse("sbi.co.in",false,"₹1 paid")?.kind)
        assertEquals("",Parser.parse("example.org",false,"OTP: 001234")?.code)
        banks.forEach { (name,domains)->
            assertEquals(name,Parser.parse(domains.substringBefore(" "),true,"INR 99 spent")?.bank)
        }
    }
    @Test fun codes(){
        assertEquals("001234",parse("OTP: 001234 for INR 75 on card XX1234")?.code)
        assertEquals("569888",parse("569888 is your OTP")?.code)
        assertEquals("2222",Parser.parse("example.org",true,"Verification code: 2222")?.code)
        assertEquals(Kind.Review,parse("OTP 123456. OTP 987654")?.kind)
        assertNull(parse("Your account XX1234. Ref no 12345678"))
    }
    @Test fun initialAndLateMail(){
        assertEquals(1000000L,queryStart(1000000,1000000))
        assertEquals(1880000L,queryStart(1000000,2000000))
        assertFalse(eligible(999999,1000000,1000010,Kind.Credit))
        assertTrue(eligible(1000000,1000000,1000010,Kind.Debit))
        assertFalse(eligible(1000000,1000000,90000000,Kind.Debit))
    }
    @Test fun expiry(){
        assertEquals(300000L,codeLifetime(2000,1000))
        assertEquals(1L,codeLifetime(1000,300999))
        assertFalse(eligible(1000,999,301000,Kind.OTP))
        assertTrue(eligible(1000,999,301000,Kind.Credit))
    }
}
