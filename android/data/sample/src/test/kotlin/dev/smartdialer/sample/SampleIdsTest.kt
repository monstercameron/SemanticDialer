package dev.smartdialer.sample

import dev.smartdialer.testing.SequentialIds
import org.junit.Assert.assertEquals
import org.junit.Test

class SampleIdsTest {
    @Test
    fun everyIdIsMarkedAsSample() {
        val ids = SampleIds(SequentialIds())
        assertEquals(listOf("sample:id-1", "sample:id-2"), listOf(ids.newId(), ids.newId()))
    }
}
