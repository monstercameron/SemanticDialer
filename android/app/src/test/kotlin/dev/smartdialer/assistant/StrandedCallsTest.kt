// A new process meeting a call the assistant had when the last one ended.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.testing.assistant.AssistantFakePhone
import dev.smartdialer.testing.assistant.FakeUserAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val CALL = CallId("live:7")
private const val CREATED = 1_000L

private class Marker(var value: Long? = null) : OwnedCallMarker {
    override fun read() = value

    override fun write(createdAt: Long) {
        value = createdAt
    }

    override fun clear() {
        value = null
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class Restarted(test: TestScope, val marker: Marker) {
    val phone = AssistantFakePhone()
    val alert = FakeUserAlert()
    val emergencies = mutableSetOf<CallId>()
    val created = mutableMapOf(CALL to CREATED)
    var changes = 0

    val stranded = StrandedCalls(
        marker,
        StrandedWorld(
            phone = phone,
            alert = alert,
            createdAt = { created[it] },
            emergency = { it.id in emergencies },
            changed = { changes++ },
        ),
        CoroutineScope(test.backgroundScope.coroutineContext + UnconfinedTestDispatcher(test.testScheduler)),
        log = {},
    )
    val gateway = AssistantGateway(phone) { stranded }

    fun call(state: CallState = CallState.Active, id: CallId = CALL) =
        phone.add(PhoneCall(id, Party.Hidden, state, CallDirection.Incoming))
}

@OptIn(ExperimentalCoroutinesApi::class)
class StrandedCallsTest {
    private fun restarted(marker: Marker = Marker(CREATED), body: suspend TestScope.(Restarted) -> Unit) = runTest {
        val world = Restarted(this, marker)
        world.stranded.start()
        body(world)
    }

    @Test
    fun `the call rings the user with the microphone off`() = restarted { world ->
        world.call()
        runCurrent()
        assertTrue(world.stranded.pending)
        assertTrue(world.stranded.holds(CALL))
        assertTrue(world.phone.muted)
        assertTrue(world.alert.ringing is RingReason.Failed)
        assertTrue(world.changes > 0)
        assertTrue(world.phone.actionsOn(CALL).isEmpty())
    }

    @Test
    fun `nothing is done until it is known whether the call is an emergency one`() = restarted { world ->
        world.phone.add(
            PhoneCall(
                CALL,
                Party.Hidden,
                CallState.Active,
                CallDirection.Incoming,
                emergencyUndecided = true,
            ),
        )
        runCurrent()
        assertFalse(world.stranded.pending)
        assertNull(world.alert.ringing)

        world.phone.change(CALL) { it.copy(emergencyUndecided = false) }
        runCurrent()

        assertTrue(world.stranded.pending)
        assertTrue(world.phone.muted)
    }

    @Test
    fun `the mark is not cleared before it has been read`() = runTest {
        val world = Restarted(this, Marker(CREATED))

        world.stranded.released()

        assertEquals(CREATED, world.marker.value)
    }

    @Test
    fun `a call nobody comes to is ended`() = restarted { world ->
        world.call()
        advanceTimeBy(31_000)
        assertEquals(listOf<CallAction>(CallAction.End), world.phone.actionsOn(CALL))
        assertFalse(world.stranded.pending)
        assertNull(world.alert.ringing)
        assertNull(world.marker.value)
    }

    @Test
    fun `a call that cannot be ended goes on ringing`() = restarted { world ->
        world.phone.refusesEnd = true
        world.call()
        advanceTimeBy(41_000)
        assertTrue(world.stranded.pending)
        assertEquals(RingReason.CouldNotEnd, world.alert.ringing)
    }

    @Test
    fun `with no way to reach the user the call is ended at once`() = restarted { world ->
        world.alert.throws = true
        world.call()
        runCurrent()
        assertEquals(listOf<CallAction>(CallAction.End), world.phone.actionsOn(CALL))
    }

    @Test
    fun `answering takes the call back`() = restarted { world ->
        world.call()
        runCurrent()
        world.gateway.send(CALL, CallAction.Answer)
        advanceTimeBy(60_000)
        assertFalse(world.phone.muted)
        assertNull(world.alert.ringing)
        assertNull(world.marker.value)
        assertFalse(world.stranded.pending)
        assertTrue(world.phone.actionsOn(CALL).isEmpty())
    }

    @Test
    fun `turning the microphone on takes the call back, from the app or outside it`() {
        restarted { world ->
            world.call()
            runCurrent()
            world.gateway.setMuted(false)
            advanceTimeBy(60_000)
            assertFalse(world.phone.muted)
            assertTrue(world.phone.actionsOn(CALL).isEmpty())
        }
        restarted { world ->
            world.call()
            runCurrent()
            world.phone.userMutes(false)
            advanceTimeBy(60_000)
            assertFalse(world.stranded.pending)
            assertTrue(world.phone.actionsOn(CALL).isEmpty())
        }
    }

    @Test
    fun `hanging up reaches the phone`() = restarted { world ->
        world.call()
        runCurrent()
        world.gateway.send(CALL, CallAction.End)
        runCurrent()
        assertEquals(listOf<CallAction>(CallAction.End), world.phone.actionsOn(CALL))
        assertNull(world.alert.ringing)
        assertNull(world.marker.value)
    }

    @Test
    fun `an emergency call is given the microphone and never ended`() = restarted { world ->
        world.emergencies += CALL
        world.call()
        advanceTimeBy(120_000)
        assertFalse(world.phone.muted)
        assertEquals(RingReason.Emergency, world.alert.ringing)
        assertTrue(world.phone.actionsOn(CALL).isEmpty())
    }

    @Test
    fun `an emergency call placed meanwhile stops the countdown`() = restarted { world ->
        world.call()
        runCurrent()
        val other = CallId("live:8")
        world.emergencies += other
        world.call(CallState.Dialing, other)
        advanceTimeBy(120_000)
        assertFalse(world.phone.muted)
        assertTrue(world.phone.actionsOn(CALL).isEmpty())
    }

    @Test
    fun `a call that is still ringing rings as any other`() = restarted { world ->
        world.call(CallState.Ringing)
        advanceTimeBy(4_000)
        assertNull(world.marker.value)
        world.phone.connect(CALL)
        runCurrent()
        assertFalse(world.stranded.pending)
        assertNull(world.alert.ringing)
    }

    @Test
    fun `an answer that was on its way is still taken up`() = restarted { world ->
        world.call(CallState.Ringing)
        runCurrent()
        world.phone.connect(CALL)
        runCurrent()
        assertTrue(world.stranded.pending)
    }

    @Test
    fun `another call is not touched`() = restarted(Marker(CREATED + 1)) { world ->
        world.call()
        advanceTimeBy(60_000)
        assertFalse(world.stranded.pending)
        assertFalse(world.phone.muted)
        assertNull(world.alert.ringing)
    }

    @Test
    fun `without a marker nothing happens, and the assistant's mark lasts until it lets go`() {
        restarted(Marker()) { world ->
            world.call(CallState.Ringing)
            world.stranded.mark(CALL)
            assertEquals(CREATED, world.marker.value)
            world.phone.connect(CALL)
            runCurrent()
            assertFalse("A call of this process is the assistant's own", world.stranded.pending)
            world.stranded.released()
            assertNull(world.marker.value)
        }
    }

    @Test
    fun `the marker is written before the call is answered`() = restarted(Marker()) { world ->
        world.call(CallState.Ringing)
        var onDisk: Long? = null
        world.phone.onUse = { onDisk = world.marker.value }
        MarkingPhone(world.phone, world.stranded::mark).send(CALL, CallAction.Answer)
        assertEquals(CREATED, onDisk)
    }
}
