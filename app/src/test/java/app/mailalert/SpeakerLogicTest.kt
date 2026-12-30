package app.mailalert

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeakerLogicTest {
    @Test
    fun blockReasonReportsExactCauseWhenSpeechCannotPlay() {
        assertNull(Speaker.blockReason(true, 10, 8, 22, deviceLocked = false, ringerNormal = true, dndAllowsAll = true))
        assertTrue(Speaker.blockReason(false, 10, 8, 22, false, true, true)!!.contains("Turn on"))
        assertTrue(Speaker.blockReason(true, 23, 8, 22, false, true, true)!!.contains("active speaking hours"))
        assertTrue(Speaker.blockReason(true, 10, 8, 22, true, true, true)!!.contains("Unlock"))
        assertTrue(Speaker.blockReason(true, 10, 8, 22, false, false, true)!!.contains("silent or vibrate"))
        assertTrue(Speaker.blockReason(true, 10, 8, 22, false, true, false)!!.contains("Do Not Disturb"))
    }

    @Test
    fun formatsAnnouncementsAcrossAllLanguagesAndModes() {
        assertEquals(
            "Razorpay capture. 350 rupees. Check settlement separately.",
            Speaker.formatAnnouncement(35_000, "en", "Standard", sample = false, verified = true)
        )
        assertEquals(
            "Unverified email. 125.5 rupees.",
            Speaker.formatAnnouncement(12_550, "en", "Brief", sample = false, verified = false)
        )
        assertTrue(
            Speaker.formatAnnouncement(35_000, "hi", "Standard", sample = true, verified = false)
                .startsWith("Demo. ")
        )
        assertTrue(
            Speaker.formatAnnouncement(35_000, "bn", "Standard", sample = false, verified = false)
                .contains("350 টাকা")
        )
        assertTrue(
            Speaker.formatAnnouncement(35_000, "mni", "Standard", sample = false, verified = false)
                .contains("350 ꯂꯨꯄꯥ")
        )
        // Unknown language falls back safely to English without crashing
        assertNotNull(Speaker.formatAnnouncement(10_000, "fr", "Standard", sample = false, verified = false))
    }

    @Test
    fun bankMonogramsAreDistinctAndTwoLetters() {
        val codes = banks.keys.map { bankMonogram(it) }
        assertTrue(codes.all { it.length == 2 })
        assertEquals(banks.size, codes.toSet().size)
    }
}
