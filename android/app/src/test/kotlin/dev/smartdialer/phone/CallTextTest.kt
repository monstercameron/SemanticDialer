package dev.smartdialer.phone

import android.telecom.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallTextTest {
    @Test
    fun theCallThatNeedsAttentionComesFirst() {
        assertNull(frontIndex(emptyList()))
        assertEquals(1, frontIndex(listOf(Call.STATE_ACTIVE, Call.STATE_RINGING)))
        assertEquals(1, frontIndex(listOf(Call.STATE_HOLDING, Call.STATE_DIALING)))
        assertEquals(1, frontIndex(listOf(Call.STATE_HOLDING, Call.STATE_ACTIVE)))
        assertEquals(1, frontIndex(listOf(Call.STATE_DISCONNECTING, Call.STATE_HOLDING)))
        assertEquals(0, frontIndex(listOf(Call.STATE_DISCONNECTED)))
    }
}
