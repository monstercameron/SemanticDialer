package dev.smartdialer.testing.recording

import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.recording.captureWhileGranted
import dev.smartdialer.model.CallId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class CallAudioCaptureTest {
    private val call = CallId("call")

    private fun recording(scope: CoroutineScope): Pair<NoticeRecordingController, RecordingGrant> {
        val controller = NoticeRecordingController(
            FakeCallAudioInjector(InjectResult.Played),
            FakeNoticeAudio(),
            scope,
        ) { FakeConnectedAt }
        controller.update(call, callConditions())
        controller.start(call)
        return controller to (controller.state(call).value as RecordingState.Recording).grant
    }

    @Test
    fun soundStopsWhenPermissionIsWithdrawn() = runTest(UnconfinedTestDispatcher()) {
        val (controller, grant) = recording(backgroundScope)
        val capture = FakeCallAudioCapture()
        val heard = mutableListOf<CallAudioChunk>()
        val reading = launch { capture.captureWhileGranted(grant).collect { heard += it } }
        val before = silence(Duration.ofMillis(20))

        capture.hear(before)
        controller.stop(call)

        assertTrue(reading.isCompleted)
        assertEquals(0, capture.listeners)
        capture.hear(silence(Duration.ofMillis(20)))
        assertEquals(listOf(before), heard)
    }

    @Test
    fun aWithdrawnPermissionOpensNothing() = runTest(UnconfinedTestDispatcher()) {
        val (controller, grant) = recording(backgroundScope)
        controller.end(call)
        val capture = FakeCallAudioCapture()
        val heard = mutableListOf<CallAudioChunk>()

        capture.captureWhileGranted(grant).collect { heard += it }

        assertTrue(heard.isEmpty())
        assertTrue(capture.captured.isEmpty())
    }

    @Test
    fun aGrantIsForOneCallOnly() = runTest(UnconfinedTestDispatcher()) {
        val (_, grant) = recording(backgroundScope)
        assertThrows(IllegalArgumentException::class.java) {
            FakeCallAudioCapture().capture(CallId("another"), grant)
        }
    }

    @Test
    fun chunkLengthFollowsItsFormat() {
        assertEquals(Duration.ofSeconds(1), CallAudioChunk(ByteArray(32_000), 16_000).duration)
        assertEquals(Duration.ofMillis(500), CallAudioChunk(ByteArray(32_000), 16_000, channels = 2).duration)
        assertEquals(Duration.ofSeconds(2), silence(Duration.ofSeconds(2)).duration)
    }
}
