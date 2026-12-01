// A new process meeting a call the assistant had when the last one ended.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.testing.assistant.AssistantFakePhone
import dev.smartdialer.testing.assistant.AssistantRig
import dev.smartdialer.testing.assistant.FakeUserAlert
import dev.smartdialer.testing.assistant.STRANGER
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private val CALL = CallId("live:7")
private const val CREATED = 1_000L

/** The mark as it is on disk, which outlasts the [Restarted] processes that share it. */
private class Marker(var value: Long? = null) : OwnedCallMarker {
    /** What a write answers. A write that answers false reaches nothing. */
    var writes = true
    var failure: Exception? = null

    /** Each change that reached the disk, oldest first. */
    val changes = mutableListOf<Long?>()

    override fun read() = value

    override fun write(createdAt: Long): Boolean {
        failure?.let { throw it }
        if (writes) {
            value = createdAt
            changes += createdAt
        }
        return writes
    }

    override fun clear() {
        value = null
        changes += null
    }
}

/** A thread for the disk that does nothing until told to. */
private class HeldDisk : CoroutineDispatcher() {
    private val waiting = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        waiting.add(block)
    }

    fun run() {
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class Restarted(test: TestScope, val marker: Marker, writing: CoroutineContext = EmptyCoroutineContext) {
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
        writing = writing,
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
            assertTrue(world.stranded.mark(CALL))
            assertEquals(CREATED, world.marker.value)
            world.phone.connect(CALL)
            runCurrent()
            assertFalse("A call of this process is the assistant's own", world.stranded.pending)
            world.stranded.released()
            assertNull(world.marker.value)
        }
    }

    @Test
    fun `a write that says it failed is no mark`() = restarted(Marker()) { world ->
        world.call(CallState.Ringing)
        world.marker.writes = false
        assertFalse(world.stranded.mark(CALL))
    }

    @Test
    fun `a write that throws is no mark`() {
        for (failure in listOf(IllegalStateException(), IOException())) {
            restarted(Marker()) { world ->
                world.call(CallState.Ringing)
                world.marker.failure = failure
                assertFalse(world.stranded.mark(CALL))
            }
        }
    }

    @Test
    fun `a call without a creation time is no mark`() {
        for (created in listOf(null, 0L)) {
            restarted(Marker()) { world ->
                world.call(CallState.Ringing)
                if (created == null) world.created.remove(CALL) else world.created[CALL] = created
                assertFalse(world.stranded.mark(CALL))
                assertNull(world.marker.value)
            }
        }
    }

    @Test
    fun `the mark counts only once the disk has it`() = runTest {
        val disk = HeldDisk()
        val world = Restarted(this, Marker(), disk)
        world.call(CallState.Ringing)
        val marked = async { world.stranded.mark(CALL) }
        runCurrent()
        assertFalse(marked.isCompleted)
        assertNull("Nothing is written on the caller's thread", world.marker.value)
        disk.run()
        assertTrue(marked.await())
        assertEquals(CREATED, world.marker.value)
    }

    @Test
    fun `a mark that arrives after the wait was given up is removed`() = runTest {
        val disk = HeldDisk()
        val world = Restarted(this, Marker(), disk)
        world.stranded.start()
        runCurrent()
        world.call(CallState.Ringing)
        assertNull(withTimeoutOrNull(2_000) { world.stranded.mark(CALL) })
        world.stranded.released()
        assertEquals(emptyList<Long?>(), world.marker.changes)
        disk.run()
        runCurrent()
        assertEquals("The late write, then its removal", listOf(CREATED, null), world.marker.changes)
    }

    @Test
    fun `an earlier process's waiting mark does not remove the new one`() = restarted { world ->
        val next = CallId("live:8")
        world.created[next] = CREATED + 1
        world.call(CallState.Ringing)
        runCurrent()
        world.call(CallState.Ringing, next)
        assertTrue(world.stranded.mark(next))
        advanceTimeBy(ANSWER_GRACE.toMillis() + 1_000)
        assertEquals(CREATED + 1, world.marker.value)
    }

    @Test
    fun `a process that ends after answering leaves the call to be recovered`() = runTest {
        val marker = Marker()
        val first = Restarted(this, marker)
        first.call(CallState.Ringing)
        assertTrue(first.stranded.mark(CALL))
        // The process ends here: only the mark on disk is left.
        val second = Restarted(this, marker)
        second.call()
        second.stranded.start()
        runCurrent()
        assertTrue(second.stranded.holds(CALL))
        assertTrue(second.phone.muted)
        assertTrue(second.alert.ringing is RingReason.Failed)
    }

    @Test
    fun `a process that ends before the mark is on disk leaves a call that rings as any other`() = runTest {
        val marker = Marker()
        val first = Restarted(this, marker, HeldDisk())
        first.call(CallState.Ringing)
        val marked = async { first.stranded.mark(CALL) }
        runCurrent()
        assertFalse(marked.isCompleted)
        marked.cancel()
        val second = Restarted(this, marker)
        second.call(CallState.Ringing)
        second.stranded.start()
        advanceTimeBy(60_000)
        assertFalse(second.stranded.pending)
        assertNull(second.alert.ringing)
        assertTrue(second.phone.actionsOn(CALL).isEmpty())
    }

    @Test
    fun `the assistant answers only after the mark is on disk, and otherwise the call rings`() {
        for (writes in listOf(true, false)) {
            runTest {
                val scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler))
                val rig = AssistantRig(this, scope)
                val marker = Marker().also { it.writes = writes }
                val disk = HeldDisk()
                val stranded = StrandedCalls(
                    marker,
                    StrandedWorld(rig.phone, rig.alert, { CREATED }, { false }, {}),
                    scope,
                    log = {},
                    writing = disk,
                )
                rig.ownership.keeping = stranded::mark
                var onDisk: Long? = null
                rig.phone.onUse = { onDisk = onDisk ?: marker.value }
                val call = rig.phone.ring()
                rig.run()
                assertNull(rig.assistant.takeMessage(call, STRANGER, MessageTrigger.Missed))
                rig.run()
                assertTrue(rig.phone.sent.isEmpty())
                disk.run()
                rig.run()
                if (writes) {
                    assertEquals(listOf<CallAction>(CallAction.Answer), rig.phone.actionsOn(call))
                    assertEquals(CREATED, onDisk)
                } else {
                    assertTrue(rig.phone.sent.isEmpty())
                    assertFalse(rig.assistant.owns(call))
                }
            }
        }
    }
}
