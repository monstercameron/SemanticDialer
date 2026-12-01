@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.smartdialer.callscreen

import dev.smartdialer.feature.calls.PreviewRingState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** A call preview is never heard beside a real call. */
class CallPreviewRingTest {
    private val active = MutableStateFlow(false)
    private val log = mutableListOf<String>()

    @Test
    fun aRealCallStopsThePreviewAndKeepsAnotherFromStarting() = runTest {
        val ring = CallPreviewRing(
            heard = MutableStateFlow(PreviewRingState()),
            play = { person, _ -> log += "play ${person?.value}" },
            end = { log += "stop" },
            callActive = active,
            scope = backgroundScope,
        )
        runCurrent()
        ring.toggle(PersonId("ada"), PhoneNumber("5550101"))
        active.value = true
        runCurrent()
        ring.toggle(PersonId("ben"), null)

        assertEquals(listOf("play ada", "stop"), log)

        active.value = false
        runCurrent()
        ring.toggle(PersonId("ben"), null)
        ring.stop()

        assertEquals(listOf("play ada", "stop", "play ben", "stop"), log)
    }
}
