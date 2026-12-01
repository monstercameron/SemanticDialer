package dev.smartdialer

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Numbers here are from the range reserved for fiction. */
class DialRequestTest {
    @Test
    fun dialRequestsAndTelLinksAreRecognized() {
        assertTrue(isDialRequest(Intent.ACTION_DIAL, null))
        assertTrue(isDialRequest(Intent.ACTION_DIAL, "tel"))
        assertTrue(isDialRequest(Intent.ACTION_DIAL, "voicemail"))
        assertTrue(isDialRequest(Intent.ACTION_VIEW, "tel"))
    }

    @Test
    fun otherRequestsAreNotDialRequests() {
        assertFalse(isDialRequest(Intent.ACTION_VIEW, null))
        assertFalse(isDialRequest(Intent.ACTION_VIEW, "https"))
        assertFalse(isDialRequest(Intent.ACTION_MAIN, null))
        assertFalse(isDialRequest(Intent.ACTION_CALL, "tel"))
        assertFalse(isDialRequest(null, "tel"))
    }

    @Test
    fun theNumberIsKeptWithoutItsFormatting() {
        assertEquals("+14155550112", dialRequestNumber("tel", "+1 (415) 555-0112"))
        assertEquals("5550134", dialRequestNumber("tel", "555.0134"))
        assertEquals("*67#", dialRequestNumber("tel", "*67#"))
    }

    @Test
    fun pausesExtensionsAndParametersAreCutOff() {
        assertEquals("5550134", dialRequestNumber("tel", "5550134,123#"))
        assertEquals("5550134", dialRequestNumber("tel", "5550134;ext=99"))
        assertEquals("5550134", dialRequestNumber("tel", "555-0134;phone-context=example.test,1"))
    }

    @Test
    fun anythingElseIsDropped() {
        assertEquals("", dialRequestNumber("tel", "call me <script>"))
        // Digits of other scripts are not keypad keys.
        assertEquals("", dialRequestNumber("tel", "١٢٣"))
        assertEquals("5550134", dialRequestNumber("tel", "‪555 0134‬"))
    }

    @Test
    fun withoutATelephoneAddressThereIsNoNumber() {
        assertEquals("", dialRequestNumber(null, null))
        assertEquals("", dialRequestNumber("tel", null))
        assertEquals("", dialRequestNumber("voicemail", "5550134"))
        assertEquals("", dialRequestNumber("https", "//example.test/5550134"))
    }
}
