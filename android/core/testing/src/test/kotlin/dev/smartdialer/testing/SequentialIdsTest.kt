package dev.smartdialer.testing

import org.junit.Assert.assertEquals
import org.junit.Test

class SequentialIdsTest {
    @Test
    fun countsFromOne() {
        val ids = SequentialIds("call")
        assertEquals(listOf("call-1", "call-2"), listOf(ids.newId(), ids.newId()))
    }
}
