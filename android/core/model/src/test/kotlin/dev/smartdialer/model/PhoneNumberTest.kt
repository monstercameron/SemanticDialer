package dev.smartdialer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PhoneNumberTest {
    @Test
    fun comparesTheRawTextWithoutNormalizingIt() {
        assertEquals(PhoneNumber("555-0134"), PhoneNumber("555-0134"))
        assertNotEquals(PhoneNumber("555-0134"), PhoneNumber("5550134"))
    }
}
