package dev.smartdialer.platform.audio

import dev.smartdialer.domain.data.NoConsentException
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.captureWhileGranted
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.capture.PrivilegedCallCapture
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.record.AudioEntry
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.CallRecorder
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.platform.testAppDispatchers
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Duration
import java.time.Instant

private fun sound(value: Int = 1, bytes: Int = 640) = ByteArray(bytes) { value.toByte() }

/** What a collection of a capture has seen. */
private class Heard {
    val chunks = mutableListOf<CallAudioChunk>()
    var completed = false
    var failure: AudioFailure? = null
    lateinit var job: Job
}

@OptIn(ExperimentalCoroutinesApi::class)
class CaptureTest {
    private val audio = FakeAudio()
    private val calls = FakeCalls()
    private val store = results().apply { prove() }

    private fun TestScope.capture(sides: List<CaptureSide> = listOf(CaptureSide.Caller, CaptureSide.Own)) =
        PrivilegedCallCapture(audio, calls, capabilities(store).routes, sides, TestTimeSource(testScheduler))

    private fun TestScope.listen(grant: RecordingGrant, call: CallId = grant.call): Heard {
        val heard = Heard()
        val source = capture()
        heard.job = launch {
            try {
                source.capture(call, grant).collect { heard.chunks += it }
                heard.completed = true
            } catch (failed: CallAudioException) {
                heard.failure = failed.failure
            }
        }
        runCurrent()
        return heard
    }

    @Test
    fun neverOpensAnythingWithoutALiveGrant() = runTest {
        val grant = grantRecording(CALL)
        grant.controller.stop(CALL)
        val heard = listen(grant.grant)
        assertTrue(heard.completed)
        assertEquals(0, audio.connections)
        assertEquals(0, audio.captures.size)
    }

    @Test
    fun refusesAGrantForAnotherCall() = runTest {
        val grant = grantRecording(CallId("other"))
        val heard = listen(grant.grant, CALL)
        assertEquals(AudioFailure.GrantForOtherCall, heard.failure)
        assertEquals(0, audio.connections)
    }

    @Test
    fun refusesAnOutputThatNoTestProved() = runTest {
        calls.change { it.copy(output = CallOutput.Bluetooth) }
        val heard = listen(grantRecording(CALL).grant)
        assertEquals(AudioFailure.NotProven, heard.failure)
        assertEquals(0, audio.connections)
    }

    @Test
    fun needsBothSidesProven() = runTest {
        store.disprove(AudioAbility.CaptureOwn, CallOutput.Earpiece, AudioFailure.NoSound)
        assertEquals(AudioFailure.NotProven, listen(grantRecording(CALL).grant).failure)
    }

    @Test
    fun neverCapturesAnEmergencyCall() = runTest {
        calls.change { it.copy(emergency = true) }
        assertEquals(AudioFailure.EmergencyCall, listen(grantRecording(CALL).grant).failure)
        assertEquals(0, audio.connections)
    }

    @Test
    fun marksEachSideAndStopsWhenTheGrantIsWithdrawn() = runTest {
        val grant = grantRecording(CALL)
        val heard = listen(grant.grant)
        val (caller, own) = audio.captures
        caller.hear(sound(1))
        own.hear(sound(2))
        runCurrent()
        assertEquals(listOf(AudioSide.Them, AudioSide.Me), heard.chunks.map { it.side })
        grant.controller.stop(CALL)
        runCurrent()
        assertTrue(heard.completed)
        assertTrue(audio.captures.all { it.closed })
        assertEquals(2, heard.chunks.size)
    }

    @Test
    fun keepsWholeSamplesWhenReadsSplitThem() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        audio.captures[0].hear(byteArrayOf(1, 2, 3))
        audio.captures[0].hear(byteArrayOf(4))
        runCurrent()
        assertEquals(listOf<Byte>(1, 2, 3, 4), heard.chunks.flatMap { it.pcm.toList() })
        heard.job.cancel()
        runCurrent()
        assertTrue(audio.captures.all { it.closed })
    }

    @Test
    fun completesWhenTheCallEnds() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        calls.endAll()
        runCurrent()
        assertTrue(heard.completed)
        assertTrue(audio.captures.all { it.closed })
    }

    @Test
    fun aStreamEndingJustBeforeTheCallDoesIsNoFailure() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        audio.captures[0].end(AudioFailure.WrongAudioMode)
        runCurrent()
        calls.endAll()
        runCurrent()
        assertTrue(heard.completed)
    }

    @Test
    fun oneSideFailingFailsTheWholeCapture() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        audio.captures[1].end(AudioFailure.RouteChanged)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(AudioFailure.RouteChanged, heard.failure)
        assertTrue(audio.captures.all { it.closed })
    }

    @Test
    fun aSideThatCannotOpenClosesTheOther() = runTest {
        audio.captureRefusal = { side -> AudioFailure.OpenFailed.takeIf { side == CaptureSide.Own } }
        assertEquals(AudioFailure.OpenFailed, listen(grantRecording(CALL).grant).failure)
        assertTrue(audio.captures.single().closed)
    }

    @Test
    fun aWrongRouteTakesTheProofAway() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        audio.captures[0].end(AudioFailure.RouteNotTelephony)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(AudioFailure.RouteNotTelephony, heard.failure)
        assertTrue(store.all.value.filter { it.ability != AudioAbility.SpeakToCaller }.none { it.works })
    }

    @Test
    fun failsWhenSoundStopsArriving() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        advanceTimeBy(6_000)
        runCurrent()
        assertEquals(AudioFailure.Stalled, heard.failure)
    }

    @Test
    fun failsOnLongExactSilenceFromBothSides() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        // Fifteen seconds of zeros on each side, a fifth of a second at a time.
        repeat(80) {
            audio.captures.forEach { it.hear(ByteArray(640)) }
            runCurrent()
        }
        assertNull(heard.failure)
        repeat(750) {
            if (heard.failure == null) audio.captures.forEach { it.hear(ByteArray(640)) }
            runCurrent()
        }
        assertEquals(AudioFailure.OnlySilence, heard.failure)
    }

    @Test
    fun oneQuietSideIsNotAFailure() = runTest {
        val heard = listen(grantRecording(CALL).grant)
        repeat(800) {
            audio.captures[0].hear(sound())
            audio.captures[1].hear(ByteArray(640))
            runCurrent()
        }
        assertNull(heard.failure)
        heard.job.cancel()
    }

    @Test
    fun throughTheDomainFunctionNothingArrivesAfterWithdrawal() = runTest {
        val grant = grantRecording(CALL)
        val source = capture()
        val chunks = mutableListOf<CallAudioChunk>()
        val job = launch { source.captureWhileGranted(grant.grant).collect { chunks += it } }
        runCurrent()
        audio.captures[0].hear(sound())
        grant.controller.stop(CALL)
        runCurrent()
        assertTrue(job.isCompleted)
        assertEquals(0, chunks.size)
        assertTrue(audio.captures.all { it.closed })
    }
}

private class Entry : AudioEntry {
    val told = mutableListOf<String>()

    override suspend fun finished(duration: Duration) {
        told += "finished ${duration.toMillis()}"
    }

    override suspend fun interrupted(duration: Duration, failure: AudioFailure) {
        told += "interrupted ${duration.toMillis()} $failure"
    }

    override suspend fun discard() {
        told += "discarded"
    }
}

private class Ledger : AudioLedger {
    val begun = mutableListOf<FileRef>()
    val entry = Entry()
    var refuses = false

    override suspend fun begin(grant: RecordingGrant, audio: FileRef, startedAt: Instant): AudioEntry {
        if (refuses) throw NoConsentException("No.")
        begun += audio
        return entry
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class CallRecorderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val audio = FakeAudio()
    private val calls = FakeCalls()
    private val ledger = Ledger()
    private val files by lazy { EncryptedMediaStore(folder.root, FakeKeyWrapper()) }

    private fun TestScope.recorder(): CallRecorder {
        val time = TestTimeSource(testScheduler)
        val capture = PrivilegedCallCapture(
            audio,
            calls,
            capabilities(results().apply { prove() }).routes,
            listOf(CaptureSide.Caller, CaptureSide.Own),
            time,
        )
        return CallRecorder(
            capture,
            listOf(AudioSide.Them, AudioSide.Me),
            files,
            ledger,
            time,
            testAppDispatchers(testScheduler),
            MediaKind.Recording,
            16_000,
        )
    }

    private fun saved(): List<String> = folder.root.list().orEmpty().toList()

    @Test
    fun withoutALiveGrantNothingIsMadeOrCaptured() = runTest {
        val grant = grantRecording(CALL)
        grant.controller.stop(CALL)
        assertEquals(RecordingResult.Nothing(AudioFailure.GrantInactive), recorder().record(grant.grant))
        assertTrue(ledger.begun.isEmpty())
        assertTrue(saved().isEmpty())
        assertEquals(0, audio.connections)
    }

    @Test
    fun aRefusingLedgerMeansNoCapture() = runTest {
        ledger.refuses = true
        val result = recorder().record(grantRecording(CALL).grant)
        assertEquals(RecordingResult.Nothing(AudioFailure.GrantInactive), result)
        assertEquals(0, audio.connections)
        assertTrue(saved().isEmpty())
    }

    @Test
    fun savesBothSidesAsChannelsUntilWithdrawn() = runTest {
        val grant = grantRecording(CALL)
        val recorder = recorder()
        var result: RecordingResult? = null
        launch { result = recorder.record(grant.grant) }
        runCurrent()
        audio.captures[0].hear(byteArrayOf(0, 64, 0, 64))
        audio.captures[1].hear(byteArrayOf(0, 32, 0, 32))
        runCurrent()
        grant.controller.stop(CALL)
        audio.captures[0].hear(byteArrayOf(1, 1))
        runCurrent()
        val file = ledger.begun.single()
        assertEquals(RecordingResult.Saved(file, Duration.ofNanos(125_000)), result)
        assertEquals(listOf("finished 0"), ledger.entry.told)
        files.recording(file)!!.use {
            assertEquals(2, it.channels)
            assertEquals(2L, it.frameCount)
            val samples = FloatArray(2)
            it.read(0, 0, samples, 2)
            assertEquals(0.5f, samples[1])
            it.read(1, 0, samples, 2)
            assertEquals(0.25f, samples[1])
        }
    }

    @Test
    fun soundSomeoneElseCapturedIsSavedWhileGrantedAndStillTakenToItsEnd() = runTest {
        val grant = grantRecording(CALL)
        val recorder = recorder()
        val source = Channel<CallAudioChunk>(Channel.UNLIMITED)
        var result: RecordingResult? = null
        launch { result = recorder.save(grant.grant, source.receiveAsFlow()) }
        runCurrent()
        val heard = CallAudioChunk(byteArrayOf(0, 64, 0, 64), 16_000, side = AudioSide.Them)
        source.send(heard)
        runCurrent()
        grant.controller.stop(CALL)
        source.send(heard)
        runCurrent()
        // Whoever feeds it is not cut off by the withdrawal.
        assertNull(result)
        source.close()
        runCurrent()

        assertTrue(result is RecordingResult.Incomplete)
        files.recording(ledger.begun.single())!!.use { assertEquals(2L, it.frameCount) }
        assertEquals(0, audio.connections)
    }

    @Test
    fun aRecordingWithOneSideSilentIsNotComplete() = runTest {
        val grant = grantRecording(CALL)
        val recorder = recorder()
        var result: RecordingResult? = null
        launch { result = recorder.record(grant.grant) }
        runCurrent()
        audio.captures[0].hear(sound())
        runCurrent()
        calls.endAll()
        runCurrent()
        assertEquals(AudioFailure.SideMissing, (result as RecordingResult.Incomplete).failure)
        assertEquals(listOf("interrupted 20 SideMissing"), ledger.entry.told)
    }

    @Test
    fun aFailureKeepsWhatWasSavedAndMarksIt() = runTest {
        val recorder = recorder()
        val grant = grantRecording(CALL)
        var result: RecordingResult? = null
        launch { result = recorder.record(grant.grant) }
        runCurrent()
        audio.captures.forEach { it.hear(sound()) }
        runCurrent()
        audio.captures[0].end(AudioFailure.ServiceLost)
        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(AudioFailure.ServiceLost, (result as RecordingResult.Incomplete).failure)
        assertTrue(files.isWhole(ledger.begun.single()))
    }

    @Test
    fun noSoundLeavesNoFileAndNoEntry() = runTest {
        audio.unavailable = AudioFailure.ShizukuUnavailable
        val result = recorder().record(grantRecording(CALL).grant)
        assertEquals(RecordingResult.Nothing(AudioFailure.ShizukuUnavailable), result)
        assertEquals(listOf("discarded"), ledger.entry.told)
        assertTrue(saved().isEmpty())
    }

    @Test
    fun cancellingMarksTheRecordingCutShort() = runTest {
        val recorder = recorder()
        val grant = grantRecording(CALL)
        val job = launch { recorder.record(grant.grant) }
        runCurrent()
        audio.captures.forEach { it.hear(sound()) }
        runCurrent()
        job.cancel()
        runCurrent()
        assertEquals(listOf("interrupted 20 Failed"), ledger.entry.told)
        assertTrue(audio.captures.all { it.closed })
    }
}
