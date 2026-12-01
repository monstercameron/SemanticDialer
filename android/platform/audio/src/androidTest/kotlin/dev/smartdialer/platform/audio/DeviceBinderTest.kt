/*
 * The binder between the app and the user service, over real Android pipes and bundles. The service
 * runs in the test's own process, so there is no Shizuku, no call and no call audio: a stand-in
 * writes made-up bytes where the service would write sound. Compiled with the build; run only on a
 * test device.
 */
package dev.smartdialer.platform.audio

import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.platform.AppDispatchers
import dev.smartdialer.domain.platform.SystemTimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.model.CallBearer
import dev.smartdialer.model.CallId
import dev.smartdialer.model.FileRef
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.capability.PhoneAudioCapabilities
import dev.smartdialer.platform.audio.capability.SystemIdentity
import dev.smartdialer.platform.audio.capture.PrivilegedCallCapture
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.probe.AbilityResult
import dev.smartdialer.platform.audio.probe.AudioAbility
import dev.smartdialer.platform.audio.probe.ProbeFile
import dev.smartdialer.platform.audio.probe.ProbeResults
import dev.smartdialer.platform.audio.record.AudioEntry
import dev.smartdialer.platform.audio.record.AudioLedger
import dev.smartdialer.platform.audio.record.CallRecorder
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.platform.audio.service.CallAudioUserService
import dev.smartdialer.platform.audio.service.ICallAudioService
import dev.smartdialer.platform.audio.service.Opened
import dev.smartdialer.platform.audio.service.Wire
import dev.smartdialer.platform.audio.shizuku.BinderPrivilegedAudio
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.KeystoreAudioKeyWrapper
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

private val CALL = CallId("device-test")

/** Sends [PIECES] pieces for each capture and then ends it well. */
private class StandInService : ICallAudioService.Stub() {
    private val writers = ConcurrentHashMap<Int, Thread>()
    private var last = 0

    override fun destroy() = Unit

    override fun check(): Bundle = Bundle()

    @Synchronized
    override fun openCapture(
        side: Int,
        route: Int,
        sampleRate: Int,
        sink: ParcelFileDescriptor,
        client: IBinder,
    ): Bundle {
        // In one process the app closes its end of the pipe, so the stand-in needs its own.
        val own = ParcelFileDescriptor.AutoCloseOutputStream(sink.dup())
        val id = ++last
        writers[id] = thread {
            own.use { stream -> repeat(PIECES) { stream.write(ByteArray(PIECE) { (side + 1).toByte() }) } }
        }
        return Wire.opened(Opened(id))
    }

    override fun openSpeech(
        route: Int,
        sampleRate: Int,
        channels: Int,
        source: ParcelFileDescriptor,
        client: IBinder,
    ): Bundle = Wire.opened(Opened(0, AudioFailure.Unsupported))

    override fun awaitEnd(session: Int, expectedBytes: Long): String {
        writers[session]?.join()
        return ""
    }

    override fun close(session: Int) = Unit

    override fun measure(side: Int, route: Int, millis: Int, client: IBinder): Bundle =
        Wire.measurement(AudioFailure.Unsupported)

    companion object {
        const val PIECES = 20
        const val PIECE = 640
    }
}

@RunWith(AndroidJUnit4::class)
class DeviceBinderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun theRealServiceRefusesEverythingOutsideTheShell() = runTest {
        val audio = BinderPrivilegedAudio(CallAudioUserService(context), Binder(), Dispatchers.IO)
        assertEquals(false, audio.check().shell)
        val refused = runCatching { audio.openCapture(CaptureSide.Caller, CaptureRoute.Direct, 16_000) }
        assertEquals(AudioFailure.NotShell, (refused.exceptionOrNull() as CallAudioException).failure)
        assertEquals(AudioFailure.NotShell, audio.measure(CaptureSide.Caller, CaptureRoute.Direct, 100).failure)
    }

    @Test
    fun soundOverTheBinderReachesTheSealedArchiveUnderAGrant() = runTest {
        val audio = BinderPrivilegedAudio(StandInService(), Binder(), Dispatchers.IO)
        val call = AudioCall(CALL, connected = true, account = "test-sim", bearer = CallBearer.Lte)
        val calls = object : LiveAudioCalls {
            override val calls = MutableStateFlow(listOf(call))
        }
        val setups = CallSetups(SystemIdentity("test/build", "2026-11-05"), MutableStateFlow("test server"))
        val results = ProbeResults(
            object : ProbeFile {
                override fun read(): String? = null

                override fun write(text: String) = Unit
            },
            CoroutineScope(Dispatchers.Unconfined),
        )
        listOf(AudioAbility.HearCaller, AudioAbility.CaptureOwn).forEach {
            val setup = checkNotNull(setups.of(call))
            results.save(AbilityResult(it, setup, true, CaptureRoute.Direct.name, null, Instant.EPOCH))
        }
        val capabilities = PhoneAudioCapabilities(results, MutableStateFlow(ShizukuState.Ready), setups, calls)
        val time = SystemTimeSource()
        val directory = File(context.cacheDir, "binder-test")
        val files = EncryptedMediaStore(directory, KeystoreAudioKeyWrapper("smartdialer.audio.test"))
        var file: FileRef? = null
        val ledger = AudioLedger { _, made, _ ->
            file = made
            object : AudioEntry {
                override suspend fun finished(duration: Duration) = Unit

                override suspend fun interrupted(duration: Duration, failure: AudioFailure) = Unit

                override suspend fun discard() = Unit
            }
        }
        val provider = PrivilegedAudioProvider { audio }
        val recorder = CallRecorder(
            PrivilegedCallCapture(
                provider,
                calls,
                capabilities.routes,
                listOf(CaptureSide.Caller, CaptureSide.Own),
                time,
            ),
            listOf(AudioSide.Them, AudioSide.Me),
            files,
            ledger,
            time,
            AppDispatchers(Dispatchers.Default, Dispatchers.IO, Dispatchers.Default),
            MediaKind.Recording,
            16_000,
        )
        try {
            // The streams end while the call goes on, which a capture reports as a failure.
            val result = recorder.record(grantRecording(CALL).grant)
            assertTrue(result is RecordingResult.Incomplete)
            files.recording(checkNotNull(file))!!.use {
                assertEquals(2, it.channels)
                assertTrue(it.frameCount > 0)
            }
        } finally {
            file?.let(files::delete)
        }
    }
}
