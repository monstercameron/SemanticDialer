package dev.smartdialer.domain.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class IdSourceTest {
    @Test
    fun randomIdsDoNotRepeat() {
        val ids = List(1_000) { RandomIds.newId() }
        assertEquals(ids.size, ids.toSet().size)
    }
}
