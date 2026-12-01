package dev.smartdialer.platform.audio

import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.store.EncryptedMediaStore
import dev.smartdialer.platform.audio.store.PlayableSound
import dev.smartdialer.platform.audio.store.SidesWriter
import dev.smartdialer.testing.recording.grantRecording
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder

@OptIn(ExperimentalCoroutinesApi::class)
class PlaybackTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun pcm(vararg samples: Int): ByteArray {
        val bytes = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { bytes.putShort(it.toShort()) }
        return bytes.array()
    }

    private fun PlayableSound.all(step: Int): ByteArray {
        val out = ByteArray(size.toInt())
        var at = 0
        while (true) {
            val read = read(at.toLong(), out, at, minOf(step, out.size - at))
            if (read <= 0) break
            at += read
        }
        assertEquals(out.size, at)
        assertEquals(-1, read(size, ByteArray(1), 0, 1))
        return out
    }

    @Test
    fun aRecordingPlaysAsOneWavWithBothSidesMixed() {
        val store = EncryptedMediaStore(folder.root, FakeKeyWrapper())
        val file = store.newFile(MediaKind.Recording)
        SidesWriter(store.write(file), listOf(AudioSide.Them, AudioSide.Me), 16_000).use {
            it.add(CallAudioChunk(pcm(100, 30_000, -30_000), 16_000, side = AudioSide.Them))
            it.add(CallAudioChunk(pcm(1, 30_000, -30_000), 16_000, side = AudioSide.Me))
        }
        for (step in listOf(1, 3, 7, 4_096)) {
            val wav = checkNotNull(store.playable(file)).use { it.all(step) }
            val header = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(wav.size - 8, header.getInt(4))
            assertEquals(1, header.getShort(22).toInt())
            assertEquals(16_000, header.getInt(24))
            assertEquals(6, header.getInt(40))
            assertArrayEquals(pcm(101, 32_767, -32_768), wav.copyOfRange(44, wav.size))
        }
    }

    @Test
    fun theTapHearsOnlyWhileTheGrantStands() = runTest {
        val call = CallId("a")
        val allowed = grantRecording(call)
        val chunk = CallAudioChunk(ByteArray(2), 16_000, side = AudioSide.Them)
        val heard = mutableListOf<CallAudioChunk>()
        val capture = object : CallAudioCapture {
            override fun capture(call: CallId, grant: RecordingGrant) = flowOf(chunk)
        }
        tapped(capture) { heard += it }.capture(call, allowed.grant).toList()
        assertEquals(1, heard.size)
        allowed.controller.stop(call)
        tapped(capture) { heard += it }.capture(call, allowed.grant).toList()
        assertEquals(1, heard.size)
    }
}
