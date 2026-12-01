package dev.smartdialer.platform.audio

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.platform.audio.capability.AbilityStatus
import dev.smartdialer.platform.audio.capability.PhoneAudioCapabilities
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.ProbeFile
import dev.smartdialer.platform.audio.probe.ProbeResults
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val WAIT_SECONDS = 10L
private const val BLOCKED_MILLIS = 200L

/** A file that counts its reads and does [beforeRead] first. */
private class WatchedFile(val saved: FakeProbeFile, val beforeRead: () -> Unit = {}) : ProbeFile {
    @Volatile
    var reads = 0

    override fun read(): String? {
        reads++
        beforeRead()
        return saved.read()
    }

    override fun write(text: String) = saved.write(text)
}

/** A file as an earlier run of the app left it. */
private fun savedFile(vararg abilities: AudioAbility = AudioAbility.entries.toTypedArray()) =
    FakeProbeFile().also { results(it).prove(*abilities) }

@OptIn(ExperimentalCoroutinesApi::class)
class ProbeLoadTest {
    /** Results whose file is read only when the test lets the scheduler run. */
    private fun TestScope.unread(file: ProbeFile) =
        ProbeResults(file, CoroutineScope(StandardTestDispatcher(testScheduler)))

    private fun assertNothingProven(phone: PhoneAudioCapabilities) {
        CallOutput.entries.forEach {
            assertEquals(false, phone.canRecord(it))
            assertEquals(false, phone.canHearCaller(it))
            assertEquals(false, phone.canSpeakNotice(it))
        }
        assertTrue(phone.proven().isEmpty())
        assertNull(phone.routes.captureRoute(CaptureSide.Caller, setupOf()))
        assertNull(phone.routes.speechRoute(setupOf()))
    }

    @Test
    fun nothingIsProvenBeforeTheFileIsRead() = runTest {
        val file = WatchedFile(savedFile())
        val phone = capabilities(unread(file))
        assertEquals(0, file.reads)
        assertTrue(phone.results.value.isEmpty())
        assertNothingProven(phone)
        assertEquals(AbilityStatus.NotTested, phone.status(AudioAbility.SpeakToCaller, setupOf()))
    }

    @Test
    fun observersSeeTheResultsOnceTheyAreRead() = runTest {
        val file = WatchedFile(savedFile())
        val phone = capabilities(unread(file))
        val sizes = mutableListOf<Int>()
        val states = mutableListOf<CapabilityState>()
        val watching = CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        watching.launch { phone.results.collect { sizes += it.size } }
        watching.launch { phone.recordingProbe().state().toList(states) }
        runCurrent()
        assertEquals(1, file.reads)
        assertEquals(listOf(0, AudioAbility.entries.size), sizes)
        assertEquals(2, states.size)
        assertTrue(states.first() is CapabilityState.Paused)
        assertEquals(CapabilityState.Available, states.last())
        assertTrue(phone.canRecord(CallOutput.Earpiece))
        assertTrue(phone.canSpeakNotice(CallOutput.Earpiece))
        watching.cancel()
    }

    @Test
    fun aFileThatCannotBeReadProvesNothingAndCanBeWrittenAnew() = runTest {
        val file = WatchedFile(savedFile()) { throw IOException("Unreadable.") }
        val store = unread(file)
        runCurrent()
        assertEquals(1, file.reads)
        assertTrue(store.all.value.isEmpty())
        assertNothingProven(capabilities(store))
        store.prove(AudioAbility.HearCaller)
        assertEquals(1, file.reads)
        assertEquals(listOf(AudioAbility.HearCaller), results(file.saved).all.value.map { it.ability })
    }

    @Test
    fun aResultSavedBeforeTheReadKeepsTheEarlierOnes() = runTest {
        val file = WatchedFile(savedFile(AudioAbility.HearCaller))
        val store = unread(file)
        store.prove(AudioAbility.CaptureOwn)
        val both = setOf(AudioAbility.HearCaller, AudioAbility.CaptureOwn)
        assertEquals(both, store.all.value.map { it.ability }.toSet())
        // The read that was waiting changes nothing.
        runCurrent()
        assertEquals(1, file.reads)
        assertEquals(both, store.all.value.map { it.ability }.toSet())
        assertEquals(both, results(file.saved).all.value.map { it.ability }.toSet())
    }

    @Test
    fun aFailureFoundBeforeTheReadIsNotLost() = runTest {
        val store = unread(savedFile())
        store.disprove(AudioAbility.SpeakToCaller, setupOf(), AudioFailure.Silenced)
        runCurrent()
        assertEquals(false, capabilities(store).canSpeakNotice(CallOutput.Earpiece))
    }

    @Test
    fun aResultSavedWhileTheFileIsBeingReadWaitsAndKeepsBoth() {
        val reading = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val saved = savedFile(AudioAbility.HearCaller)
        val earlier = saved.text
        val file = WatchedFile(saved) {
            reading.countDown()
            check(finish.await(WAIT_SECONDS, TimeUnit.SECONDS))
        }
        val scope = CoroutineScope(Dispatchers.IO)
        try {
            // Made although the read cannot end yet.
            val store = ProbeResults(file, scope)
            assertTrue(reading.await(WAIT_SECONDS, TimeUnit.SECONDS))
            assertNothingProven(capabilities(store))
            val writer = thread { store.prove(AudioAbility.CaptureOwn) }
            writer.join(BLOCKED_MILLIS)
            assertTrue(writer.isAlive)
            assertEquals(earlier, saved.text)
            finish.countDown()
            writer.join(TimeUnit.SECONDS.toMillis(WAIT_SECONDS))
            assertEquals(false, writer.isAlive)
            assertEquals(1, file.reads)
            assertTrue(capabilities(store).canRecord(CallOutput.Earpiece))
            assertTrue(capabilities(results(saved)).canRecord(CallOutput.Earpiece))
        } finally {
            finish.countDown()
            scope.cancel()
        }
    }
}
