package dev.smartdialer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PhoneNumberTest {
    private fun normalized(text: String) = PhoneNumber(text).normalized().raw

    @Test
    fun comparesTheRawTextWithoutNormalizingIt() {
        assertEquals(PhoneNumber("555-0134"), PhoneNumber("555-0134"))
        assertNotEquals(PhoneNumber("555-0134"), PhoneNumber("5550134"))
    }

    @Test
    fun removesOnlyFormatting() {
        assertEquals("4155550112", normalized("(415) 555-0112"))
        assertEquals("+14155550112", normalized(" +1 415.555.0112 "))
        assertEquals("+14155550112", normalized("(+1) 415\u00A0555\u20110112"))
        assertEquals("+14155550112", normalized("\u202A+1 415 555 0112\u202C"))
    }

    @Test
    fun neverAddsOrDropsDigitsOrCountryCodes() {
        assertEquals("0014155550112", normalized("00 1 415 555 0112"))
        assertEquals("011445550112", normalized("011 44 555 0112"))
        assertEquals("+4402055501120", normalized("+44 (0) 20 5550 1120"))
        assertNotEquals(normalized("+1 415 555 0112"), normalized("415 555 0112"))
    }

    @Test
    fun keepsEmergencyAndShortCodes() {
        listOf("112", "911", "999", "000", "08", "988", "611", "32665", "+112").forEach {
            assertEquals(it, normalized(it))
        }
        // Formatting goes; the digits and their order stay.
        assertEquals("911", normalized("9-1-1"))
    }

    @Test
    fun leavesAnythingElseUnchanged() {
        listOf(
            "*#06#",
            "*31#415 555 0112",
            "#31#112",
            "415 555 0112,,123",
            "415 555 0112;4",
            "1-800-FLOWERS",
            "someone@example.com",
            "555-0112/0113",
            "415+555",
            "++1 415",
            "\u0669\u0661\u0661",
            "",
            "   ",
            "+",
            "()",
        ).forEach { assertEquals(it, normalized(it)) }
    }

    @Test
    fun normalizingAgainChangesNothing() {
        val once = PhoneNumber("+1 (415) 555-0112").normalized()

        assertEquals(once, once.normalized())
    }

    @Test
    fun aPersonKnownByNumberHasOneIdHoweverItIsWritten() {
        assertEquals(PersonId("4155550112"), PersonId.ofNumber(PhoneNumber("(415) 555-0112")))
        assertEquals(PersonId("4155550112"), PersonId.ofNumber(PhoneNumber("415 555 0112")))
    }
}
