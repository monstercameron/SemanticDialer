/*
 * The whole way from what the user service does to a sealed file, with only the phone faked: the
 * service's own sessions and pumps, the notice spoken by the proven route, the grant that follows
 * from it, the capture and the encrypted archive. The binder between the app and the service needs
 * Android, and is tested on a device (androidTest).
 */
package dev.smartdialer.platform.audio

import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.platform.audio.capture.PrivilegedCallCapture
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSession
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.PrivilegedAudio
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.SpeechSession
import dev.smartdialer.platform.audio.privileged.interruptible
import dev.smartdialer.platform.audio.record.AudioEntry
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.CallRecorder
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.platform.audio.service.CallAudioPlatform
import dev.smartdialer.platform.audio.service.CallAudioSessions
import dev.smartdialer.platform.audio.service.PlatformPlayer
import dev.smartdialer.platform.audio.service.PlatformRecorder
import dev.smartdialer.platform.audio.service.TELEPHONY_DEVICE
import dev.smartdialer.platform.audio.speech.PrivilegedCallInjector
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.EVERYONE_NUMBER
import dev.smartdialer.testing.recording.FakeConnectedAt
import dev.smartdialer.testing.recording.FakeNoticeAudio
import dev.smartdialer.testing.recording.callConditions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.InputStream
import java.io.OutputStream
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue

/** Bytes from one thread to another, as the pipe between the app and the service carries them. */
private class Pipe {
    private val pieces = LinkedBlockingQueue<ByteArray>()

    val output = object : OutputStream() {
        override fun write(b: Int) = write(byteArrayOf(b.toByte()))

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (len > 0) pieces.put(b.copyOfRange(off, off + len))
        }

        override fun close() = pieces.put(ByteArray(0))
    }

    val input = object : InputStream() {
        private var held = ByteArray(0)
        private var at = 0
        private var ended = false

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (at == held.size && !ended) {
                held = pieces.take()
                at = 0
                ended = held.isEmpty()
            }
            if (ended) return -1
            val count = minOf(len, held.size - at)
            held.copyInto(b, off, at, at + count)
            at += count
            return count
        }
    }
}

/** A phone on a call whose audio is all connected to the telephone network. */
private class OnCallPhone : CallAudioPlatform {
    val recorded = CopyOnWriteArrayList<CaptureSide>()
    val played = CopyOnWriteArrayList<SpeechRoute>()
    val released = CopyOnWriteArrayList<CaptureSide>()

    override fun isShell() = true

    override fun check() = ServiceCheck(shell = true)

    override fun audioMode() = 2

    override fun recorder(side: CaptureSide, route: CaptureRoute, sampleRate: Int): PlatformRecorder {
        recorded += side
        return object : PlatformRecorder {
            override fun start() = Unit

            override fun read(into: ByteArray): Int {
                Thread.sleep(2)
                into.fill(if (side == CaptureSide.Caller) 1 else 2)
                return into.size
            }

            override fun routedDeviceType() = if (side == CaptureSide.Caller) TELEPHONY_DEVICE else 15

            override fun silenced() = false

            override fun stop() = Unit

            override fun release() {
                released += side
            }
        }
    }

    override fun player(route: SpeechRoute, sampleRate: Int, channels: Int): PlatformPlayer {
        played += route
        return object : PlatformPlayer {
            private var frames = 0L
            override val chunkBytes = 640
            override val frameBytes = 2 * channels

            override fun start() = Unit

            override fun write(data: ByteArray, offset: Int, length: Int): Int {
                frames += length / frameBytes
                return length
            }

            override fun routedDeviceType() = TELEPHONY_DEVICE

            override fun playedFrames() = frames

            override fun stopNow() = Unit

            override fun release() = Unit
        }
    }
}

/** The service as the app reaches it, with a method call in place of the binder. */
private class InProcessService(private val sessions: CallAudioSessions) :
    PrivilegedAudio,
    PrivilegedAudioProvider {
    private val owner = Any()

    override suspend fun connect(): PrivilegedAudio = this

    override suspend fun check() = sessions.check()

    override suspend fun openCapture(side: CaptureSide, route: CaptureRoute, sampleRate: Int): CaptureSession {
        val pipe = Pipe()
        val opened = sessions.openCapture(side, route, sampleRate, pipe.output, owner)
        opened.failure?.let { throw CallAudioException(it) }
        return object : CaptureSession {
            override suspend fun read(into: ByteArray) = interruptible(Dispatchers.IO, ::close) {
                pipe.input.read(into)
            }

            override suspend fun failure() = withContext(Dispatchers.IO) { sessions.awaitEnd(opened.session, 0) }

            override fun close() {
                sessions.close(opened.session)
                pipe.output.close()
            }
        }
    }

    override suspend fun openSpeech(route: SpeechRoute, sampleRate: Int, channels: Int): SpeechSession {
        val pipe = Pipe()
        val opened = sessions.openSpeech(route, sampleRate, channels, pipe.input, owner)
        opened.failure?.let { throw CallAudioException(it) }
        return object : SpeechSession {
            private var sent = 0L

            override suspend fun write(pcm: ByteArray) {
                pipe.output.write(pcm)
                sent += pcm.size
            }

            override suspend fun finish(): AudioFailure? {
                pipe.output.close()
                return withContext(Dispatchers.IO) { sessions.awaitEnd(opened.session, sent) }
            }

            override fun close() {
                sessions.close(opened.session)
                pipe.output.close()
            }
        }
    }

    override suspend fun measure(side: CaptureSide, route: CaptureRoute, millis: Int): Measurement =
        withContext(Dispatchers.IO) { sessions.measure(side, route, millis, 16_000, owner) }
}

private class ArchiveLedger : AudioLedger {
    val begun = CopyOnWriteArrayList<Pair<RecordingGrant, FileRef>>()
    val told = CopyOnWriteArrayList<String>()

    override suspend fun begin(grant: RecordingGrant, audio: FileRef, startedAt: Instant): AudioEntry {
        begun += grant to audio
        return object : AudioEntry {
            override suspend fun finished(duration: Duration) {
                told += "finished"
            }

            override suspend fun interrupted(duration: Duration, failure: AudioFailure) {
                told += "interrupted $failure"
            }

            override suspend fun discard() {
                told += "discarded"
            }
        }
    }
}

class BinderToArchiveTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val phone = OnCallPhone()
    private val service = InProcessService(CallAudioSessions(phone))
    private val calls = FakeCalls()
    private val server = MutableStateFlow<String?>(SERVER)
    private val setups = setups(server = server)
    private val store = results()
    private val capabilities = capabilities(store, calls = calls, setups = setups)
    private val files by lazy { EncryptedMediaStore(folder.root, FakeKeyWrapper()) }
    private val ledger = ArchiveLedger()

    private val recorder by lazy {
        CallRecorder(
            PrivilegedCallCapture(
                service,
                calls,
                capabilities.routes,
                listOf(CaptureSide.Caller, CaptureSide.Own),
                TestTimeSource(TestCoroutineScheduler()),
            ),
            listOf(AudioSide.Them, AudioSide.Me),
            files,
            ledger,
            TestTimeSource(TestCoroutineScheduler()),
            AppDispatchers(Dispatchers.Default, Dispatchers.IO, Dispatchers.Default),
            MediaKind.Recording,
            16_000,
        )
    }

    private val injector = PrivilegedCallInjector(
        SpeechPlayer(service, calls, FakeMute(), FakeFocus(), setups),
        calls,
        capabilities.routes,
        true,
        MutableStateFlow(null),
    )

    /** Asks the real rules to record the call, which need the notice spoken first. */
    private suspend fun CoroutineScope.ask(): Pair<NoticeRecordingController, RecordingState> {
        val controller = NoticeRecordingController(injector, FakeNoticeAudio(), this) {
            FakeConnectedAt.plusSeconds(10)
        }
        controller.update(CALL, callConditions(EVERYONE_NUMBER))
        controller.start(CALL, NoticeOccasion.Recording)
        val state = controller.state(CALL).first {
            it is RecordingState.Recording || it is RecordingState.NoticeFailed || it is RecordingState.Blocked
        }
        return controller to state
    }

    private fun onACall(test: suspend CoroutineScope.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        try {
            withTimeout(20_000) { scope.test() }
        } finally {
            scope.cancel()
        }
    }

    private suspend fun awaitSound(file: () -> FileRef?) {
        while (file()?.let { java.io.File(folder.root, it.value).length() > 100_000 } != true) delay(5)
    }

    @Test
    fun aProvenCallIsToldThenRecordedIntoTheSealedArchive() = onACall {
        store.prove()
        val (controller, state) = ask()
        val grant = (state as RecordingState.Recording).grant
        assertEquals(listOf(SpeechRoute.Redirect), phone.played.toList())
        val result = async { recorder.record(grant) }
        awaitSound { ledger.begun.firstOrNull()?.second }
        controller.stop(CALL)
        val saved = result.await() as RecordingResult.Saved

        assertEquals(grant to saved.audio, ledger.begun.single())
        assertEquals(listOf("finished"), ledger.told.toList())
        assertTrue(files.isWhole(saved.audio))
        files.recording(saved.audio)!!.use {
            assertEquals(2, it.channels)
            val sample = FloatArray(1)
            it.read(0, 0, sample, 1)
            assertEquals(0x0101 / 32_768f, sample[0])
            it.read(1, 0, sample, 1)
            assertEquals(0x0202 / 32_768f, sample[0])
        }
        while (phone.released.size < 2) delay(5)
    }

    @Test
    fun aProofFromAnotherConfigurationGivesNoGrantAndTouchesNothing() = onACall {
        store.prove(call = ordinaryCall(bearer = CallBearer.WifiCalling))
        store.prove(call = ordinaryCall(account = "sim-account-2"))
        // Even if whoever asks believes the notice can be spoken.
        val (_, state) = ask()
        assertTrue(state !is RecordingState.Recording)
        assertTrue(phone.played.isEmpty())
        assertTrue(phone.recorded.isEmpty())
        assertTrue(folder.root.list().orEmpty().isEmpty())
    }

    @Test
    fun aGrantDoesNotCarryOverToAChangedCall() = onACall {
        store.prove()
        val grant = (ask().second as RecordingState.Recording).grant
        calls.change { it.copy(bearer = CallBearer.ThirdGeneration) }
        assertEquals(RecordingResult.Nothing(AudioFailure.NotProven), recorder.record(grant))
        assertTrue(phone.recorded.isEmpty())
        assertEquals(listOf("discarded"), ledger.told.toList())
        assertTrue(folder.root.list().orEmpty().isEmpty())
    }

    @Test
    fun aChangeDuringRecordingKeepsWhatCameBeforeAndMarksIt() = onACall {
        store.prove()
        val grant = (ask().second as RecordingState.Recording).grant
        val result = async { recorder.record(grant) }
        awaitSound { ledger.begun.firstOrNull()?.second }
        server.value = "uid 2000, api 13.6, app 1200"
        val cut = result.await() as RecordingResult.Incomplete

        assertEquals(AudioFailure.NotProven, cut.failure)
        assertEquals(listOf("interrupted NotProven"), ledger.told.toList())
        assertTrue(files.isWhole(cut.audio))
        while (phone.released.size < 2) delay(5)
    }
}
