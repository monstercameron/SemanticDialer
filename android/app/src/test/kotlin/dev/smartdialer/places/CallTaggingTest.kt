package dev.smartdialer.places

import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

private val ID = CallId("live:1")
private val HOME = PlaceTag(PlaceId("home"), "Home")

private fun call(conference: Boolean = false) =
    PhoneCall(ID, Party.Hidden, CallState.Dialing, CallDirection.Outgoing, isConference = conference)

@OptIn(ExperimentalCoroutinesApi::class)
class CallTaggingTest {
    private class World(test: TestScope) {
        val calls = MutableStateFlow<List<PhoneCall>>(emptyList())
        var stamp = CallStamp("+15550100", createdAt = 1_000)
        var found = CompletableDeferred<PlaceTag?>(HOME)
        var asked = 0
        val saved = mutableListOf<Triple<Set<CallId>, Instant, PlaceTag>>()
        var failures = 0
        var tries = 0

        val tagger = CallTagger(
            calls,
            TagWorld(
                stamp = { stamp },
                tagNow = {
                    asked++
                    found.await()
                },
                logId = { at, number -> CallId("log:$at:$number") },
                save = { ids, at, tag ->
                    tries++
                    if (failures > 0) {
                        failures--
                        error("The database is busy.")
                    }
                    saved += Triple(ids, at, tag)
                },
            ),
            test.backgroundScope,
        )
    }

    private fun tagging(body: TestScope.(World) -> Unit) = runTest {
        val world = World(this)
        world.tagger.start()
        runCurrent()
        body(world)
    }

    @Test
    fun `a call is tagged under the times the log may date it by`() = tagging { world ->
        world.calls.value = listOf(call())
        runCurrent()
        assertEquals(setOf(CallId("log:1000:+15550100")), world.saved.single().first)
        assertEquals(Instant.ofEpochMilli(1_000), world.saved.single().second)

        world.stamp = world.stamp.copy(connectedAt = 5_000)
        world.calls.value = listOf(call().copy(state = CallState.Active))
        runCurrent()
        assertEquals(
            setOf(CallId("log:1000:+15550100"), CallId("log:5000:+15550100")),
            world.saved.last().first,
        )
        assertEquals("The position is asked once for a call", 1, world.asked)
    }

    @Test
    fun `a write that fails is tried again, also after the call has ended`() = tagging { world ->
        world.failures = 3
        world.calls.value = listOf(call())
        runCurrent()
        assertEquals(1, world.tries)
        world.calls.value = emptyList()
        runCurrent()
        assertTrue(world.saved.isEmpty())

        advanceTimeBy(FIRST_RETRY_MILLIS + 1)
        assertEquals(2, world.tries)
        advanceTimeBy(10 * FIRST_RETRY_MILLIS)
        assertEquals(4, world.tries)
        assertEquals(setOf(CallId("log:1000:+15550100")), world.saved.single().first)
        advanceTimeBy(10 * LONGEST_RETRY_MILLIS)
        assertEquals("Saved once, so not written again", 4, world.tries)
    }

    @Test
    fun `a call whose first write failed is saved with every id it has by then`() = tagging { world ->
        world.failures = 1
        world.calls.value = listOf(call())
        runCurrent()
        world.stamp = world.stamp.copy(connectedAt = 5_000)
        world.calls.value = listOf(call().copy(state = CallState.Active))
        advanceTimeBy(FIRST_RETRY_MILLIS + 1)
        runCurrent()

        assertEquals(
            setOf(CallId("log:1000:+15550100"), CallId("log:5000:+15550100")),
            world.saved.single().first,
        )
    }

    @Test
    fun `a call that ends before the position is found is still tagged`() = tagging { world ->
        world.found = CompletableDeferred()
        world.calls.value = listOf(call())
        runCurrent()
        world.calls.value = emptyList()
        runCurrent()

        world.found.complete(HOME)
        runCurrent()
        assertEquals(HOME, world.saved.single().third)
    }

    @Test
    fun `nothing is saved with no place to name, and a conference is not asked about`() = tagging { world ->
        world.found = CompletableDeferred(null)
        world.calls.value = listOf(call())
        runCurrent()
        world.calls.value = emptyList()
        runCurrent()
        world.calls.value = listOf(call(conference = true))
        runCurrent()
        assertTrue(world.saved.isEmpty())
        assertEquals(1, world.asked)
    }
}
