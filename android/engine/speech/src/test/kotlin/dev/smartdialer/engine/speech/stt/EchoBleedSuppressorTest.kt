package dev.smartdialer.engine.speech.stt

import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

private class ArrayAudio(private val data: FloatArray, override val sampleRate: Int = 16_000) : RecordingAudio {
    override val frameCount: Long = data.size.toLong()

    override fun read(firstFrame: Long, into: FloatArray, count: Int) {
        data.copyInto(into, 0, firstFrame.toInt(), firstFrame.toInt() + count)
    }

    override fun close() = Unit
}

class EchoBleedSuppressorTest {
    private fun rms(samples: FloatArray): Float {
        var sum = 0.0
        for (s in samples) sum += s * s
        return sqrt(sum / samples.size).toFloat()
    }

    @Test
    fun pureSpeakerphoneBleedIsSuppressedToSilence() {
        val n = 16_000 // 1 second
        val caller = FloatArray(n) { i ->
            (0.4 * sin(2 * PI * 310.0 * i / 16_000.0) + 0.25 * sin(2 * PI * 890.0 * i / 16_000.0)).toFloat()
        }
        val lag = 400 // 25 ms acoustic speakerphone delay
        val own = FloatArray(n) { i -> if (i >= lag) 0.35f * caller[i - lag] else 0f }

        val suppressed = EchoSuppressedRecordingAudio(ArrayAudio(own), ArrayAudio(caller))
        val out = FloatArray(n)
        suppressed.read(0, out, n)

        assertTrue("Expected bleed RMS < 0.01, was ${rms(out)}", rms(out) < 0.01f)
    }

    @Test
    fun userSpeakingAlonePassesThroughUntouched() {
        val n = 16_000
        val caller = FloatArray(n) // silence
        val own = FloatArray(n) { i -> (0.3 * sin(2 * PI * 220.0 * i / 16_000.0)).toFloat() }

        val suppressed = EchoSuppressedRecordingAudio(ArrayAudio(own), ArrayAudio(caller))
        val out = FloatArray(n)
        suppressed.read(0, out, n)

        assertEquals(rms(own), rms(out), 1e-5f)
    }

    @Test
    fun doubleTalkRemovesBleedAndPreservesUserVoice() {
        val n = 16_000
        val caller = FloatArray(n) { i -> (0.4 * sin(2 * PI * 300.0 * i / 16_000.0)).toFloat() }
        val user = FloatArray(n) { i -> (0.35 * sin(2 * PI * 670.0 * i / 16_000.0)).toFloat() }
        val lag = 320 // 20 ms
        val own = FloatArray(n) { i -> user[i] + if (i >= lag) 0.3f * caller[i - lag] else 0f }

        val suppressed = EchoSuppressedRecordingAudio(ArrayAudio(own), ArrayAudio(caller))
        val out = FloatArray(n)
        suppressed.read(0, out, n)

        // User voice should remain strong while bleed is cancelled
        assertTrue("Expected preserved user RMS > 0.15, was ${rms(out)}", rms(out) > 0.15f)
    }

    @Test
    fun transcriptFilterDropsOverlappingBleedAndKeepsRealReply() {
        val lines = listOf(
            TranscriptLine(LineId("t1"), Duration.ofSeconds(5), Speaker.Them, "Press two for telephone banking", length = Duration.ofSeconds(3)),
            TranscriptLine(LineId("m1"), Duration.ofSeconds(5).plusMillis(200), Speaker.Me, "for telephone banking", length = Duration.ofSeconds(2)),
            TranscriptLine(LineId("m2"), Duration.ofSeconds(9), Speaker.Me, "I need help with my checking account", length = Duration.ofSeconds(2)),
        )
        val cleaned = filterBleedDuplicates(lines)
        assertEquals(listOf(LineId("t1"), LineId("m2")), cleaned.map { it.id })
    }
}
