package dev.smartdialer.platform.audio

import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.service.COMMUNICATION_AUDIO_MODE
import dev.smartdialer.platform.audio.service.CallAudioPlatform
import dev.smartdialer.platform.audio.service.CallAudioSessions
import dev.smartdialer.platform.audio.service.CapturePump
import dev.smartdialer.platform.audio.service.LevelMeter
import dev.smartdialer.platform.audio.service.PlatformPlayer
import dev.smartdialer.platform.audio.service.PlatformRecorder
import dev.smartdialer.platform.audio.service.PumpClock
import dev.smartdialer.platform.audio.service.REMOTE_SUBMIX_DEVICE
import dev.smartdialer.platform.audio.service.SpeechPump
import dev.smartdialer.platform.audio.service.TELEPHONY_DEVICE
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val SPEAKER = 2
private const val MICROPHONE = 15
private const val IN_CALL = 2
private const val NORMAL = 0

private class Clock : PumpClock {
    var now = 0L

    override fun millis(): Long = now.also { now += 1 }

    override fun sleep(millis: Long) {
        now += millis
    }
}

/** Gives [reads] pieces, each filled with its number, then asks to be stopped. */
private class Recorder(private val reads: Int = 3) : PlatformRecorder {
    var route: (Int) -> Int? = { TELEPHONY_DEVICE }
    var silencedFrom = Int.MAX_VALUE
    var count = 0
    var started = false
    var released = false
    var onEnd: () -> Unit = {}

    override fun start() {
        started = true
    }

    override fun read(into: ByteArray): Int {
        count++
        if (count > reads) {
            onEnd()
            return 0
        }
        into.fill(count.toByte())
        return into.size
    }

    override fun routedDeviceType(): Int? = route(count)

    override fun silenced(): Boolean = count >= silencedFrom

    override fun stop() = Unit

    override fun release() {
        released = true
    }
}

private class Player : PlatformPlayer {
    override val chunkBytes = 4
    override val frameBytes = 2
    var route: (Int) -> Int? = { TELEPHONY_DEVICE }
    var writes = 0

    /** Every piece handed over, with the route there was when it was. */
    val written = mutableListOf<Pair<ByteArray, Int?>>()
    var stopped = false
    var released = false
    var stuck = false

    override fun start() = Unit

    override fun write(data: ByteArray, offset: Int, length: Int): Int {
        writes++
        written += data.copyOfRange(offset, offset + length) to route(writes - 1)
        return length
    }

    override fun routedDeviceType(): Int? = route(writes)

    override fun playedFrames(): Long = if (stuck) 0 else written.sumOf { it.first.size } / 2L

    override fun stopNow() {
        stopped = true
    }

    override fun release() {
        released = true
    }

    /** The speech, which the tests make of bytes that are not zero. */
    fun speech() = written.flatMap { it.first.toList() }.filter { it != 0.toByte() }.toByteArray()
}

private class Platform : CallAudioPlatform {
    var shell = true
    var mode = IN_CALL
    var recorder: () -> PlatformRecorder = { Recorder() }
    var player: () -> PlatformPlayer = { Player() }
    var opened = 0

    override fun isShell() = shell

    override fun check() = ServiceCheck(shell)

    override fun audioMode() = mode

    override fun recorder(side: CaptureSide, route: CaptureRoute, sampleRate: Int): PlatformRecorder {
        opened++
        return recorder.invoke()
    }

    override fun player(route: SpeechRoute, sampleRate: Int, channels: Int): PlatformPlayer {
        opened++
        return player.invoke()
    }
}

class CapturePumpTest {
    private val platform = Platform()
    private val sink = ByteArrayOutputStream()

    private fun run(recorder: Recorder, to: OutputStream = sink): AudioFailure? {
        val pump = CapturePump(platform, recorder, to, 4, Clock())
        recorder.onEnd = { pump.requestStop() }
        return pump.run()
    }

    @Test
    fun passesTelephonySoundOnUntilStopped() {
        val recorder = Recorder(reads = 2)
        assertNull(run(recorder))
        assertArrayEquals(byteArrayOf(1, 1, 1, 1, 2, 2, 2, 2), sink.toByteArray())
        assertTrue(recorder.released)
    }

    @Test
    fun passesNothingWhenTheAudioComesFromTheMicrophone() {
        val recorder = Recorder().apply { route = { MICROPHONE } }
        assertEquals(AudioFailure.RouteNotTelephony, run(recorder))
        assertEquals(0, sink.size())
    }

    @Test
    fun holdsBackSoundUntilTheRouteIsKnown() {
        val recorder = Recorder(reads = 3).apply { route = { if (it < 2) null else TELEPHONY_DEVICE } }
        assertNull(run(recorder))
        assertArrayEquals(byteArrayOf(2, 2, 2, 2, 3, 3, 3, 3), sink.toByteArray())
    }

    @Test
    fun givesUpWhenTheRouteIsNeverKnown() {
        val recorder = Recorder(reads = Int.MAX_VALUE).apply { route = { null } }
        assertEquals(AudioFailure.RouteNotTelephony, run(recorder))
        assertEquals(0, sink.size())
    }

    @Test
    fun dropsThePieceReadAsTheRouteMoved() {
        val recorder = Recorder().apply { route = { if (it >= 2) MICROPHONE else TELEPHONY_DEVICE } }
        assertEquals(AudioFailure.RouteChanged, run(recorder))
        assertArrayEquals(byteArrayOf(1, 1, 1, 1), sink.toByteArray())
    }

    @Test
    fun stopsWhenAndroidSilencesTheCapture() {
        val recorder = Recorder().apply { silencedFrom = 2 }
        assertEquals(AudioFailure.Silenced, run(recorder))
        assertEquals(4, sink.size())
    }

    @Test
    fun doesNotStartOutsideACall() {
        platform.mode = NORMAL
        val recorder = Recorder()
        assertEquals(AudioFailure.WrongAudioMode, run(recorder))
        assertTrue(!recorder.started && recorder.released)
    }

    @Test
    fun stopsWhenTheCallModeEnds() {
        val recorder = Recorder(reads = Int.MAX_VALUE).apply {
            route = {
                if (it == 2) platform.mode = NORMAL
                TELEPHONY_DEVICE
            }
        }
        assertEquals(AudioFailure.WrongAudioMode, run(recorder))
        assertEquals(8, sink.size())
    }

    @Test
    fun endsQuietlyWhenTheReaderLeaves() {
        val broken = object : OutputStream() {
            override fun write(b: Int) = throw IOException("Closed.")
        }
        assertNull(run(Recorder(reads = Int.MAX_VALUE), broken))
    }
}

class SpeechPumpTest {
    private val platform = Platform()
    private val player = Player()
    private val words = ByteArray(16) { (it + 1).toByte() }

    private fun pump(source: ByteArray = words) = SpeechPump(platform, player, ByteArrayInputStream(source), Clock())

    @Test
    fun playsEverythingIntoTheCall() {
        val pump = pump()
        assertNull(pump.run())
        assertEquals(words.size.toLong(), pump.bytesTaken)
        assertArrayEquals(words, player.speech())
        assertTrue(player.released)
    }

    @Test
    fun neverSendsSpeechToALoudspeaker() {
        player.route = { SPEAKER }
        assertEquals(AudioFailure.RouteNotTelephony, pump().run())
        assertEquals(0, player.speech().size)
        assertTrue(player.stopped)
    }

    @Test
    fun writesOnlySilenceUntilTheRouteIsKnown() {
        player.route = { if (it < 3) null else TELEPHONY_DEVICE }
        assertNull(pump().run())
        assertTrue(player.written.filter { it.second == null }.all { piece -> piece.first.all { it == 0.toByte() } })
        assertArrayEquals(words, player.speech())
    }

    @Test
    fun sendsNoSpeechWhenTheRouteIsNeverKnown() {
        player.route = { null }
        assertEquals(AudioFailure.RouteNotTelephony, pump().run())
        assertEquals(0, player.speech().size)
    }

    @Test
    fun stopsTheMomentTheRouteMoves() {
        player.route = { if (it >= 3) SPEAKER else TELEPHONY_DEVICE }
        assertEquals(AudioFailure.RouteChanged, pump().run())
        assertTrue(player.written.all { piece -> piece.second == TELEPHONY_DEVICE })
        assertTrue(player.speech().size < words.size)
        assertTrue(player.stopped)
    }

    @Test
    fun stopsWhenTheCallModeEndsPartWay() {
        player.route = {
            if (it == 3) platform.mode = NORMAL
            TELEPHONY_DEVICE
        }
        assertEquals(AudioFailure.CallEnded, pump().run())
        assertTrue(player.speech().size < words.size)
        assertTrue(player.stopped)
    }

    @Test
    fun doesNotClaimSuccessUntilTheSoundHasPlayed() {
        player.stuck = true
        assertEquals(AudioFailure.Stalled, pump().run())
    }

    @Test
    fun stopsOnRequest() {
        val pump = pump()
        pump.requestStop()
        assertEquals(AudioFailure.CallEnded, pump.run())
        assertEquals(0, player.written.size)
    }

    @Test
    fun doesNotSpeakOutsideACall() {
        platform.mode = NORMAL
        assertEquals(AudioFailure.WrongAudioMode, pump().run())
        assertEquals(0, player.written.size)
    }
}

class CallAudioSessionsTest {
    private val platform = Platform()
    private val queued = mutableListOf<Runnable>()
    private val held = CallAudioSessions(platform, Clock()) { queued += it }
    private val owner = Any()

    private fun capture(side: CaptureSide = CaptureSide.Caller, sink: OutputStream = ByteArrayOutputStream()) =
        held.openCapture(side, CaptureRoute.Direct, 16_000, sink, owner)

    private fun speak(bytes: ByteArray = ByteArray(8) { 1 }) =
        held.openSpeech(SpeechRoute.Redirect, 16_000, 1, ByteArrayInputStream(bytes), owner)

    @Test
    fun refusesEverythingUnlessItRunsAsTheShell() {
        platform.shell = false
        assertEquals(AudioFailure.NotShell, capture().failure)
        assertEquals(AudioFailure.NotShell, speak().failure)
        assertEquals(
            AudioFailure.NotShell,
            held.measure(CaptureSide.Own, CaptureRoute.Direct, 100, 16_000, owner).failure,
        )
        assertEquals(0, platform.opened)
        assertEquals(false, held.check().shell)
    }

    @Test
    fun opensNothingOutsideACall() {
        platform.mode = NORMAL
        assertEquals(AudioFailure.WrongAudioMode, capture().failure)
        assertEquals(0, platform.opened)
    }

    @Test
    fun allowsOneCaptureOfEachSideAndOneSpeech() {
        assertNull(capture().failure)
        assertEquals(AudioFailure.Busy, capture().failure)
        assertNull(capture(CaptureSide.Own).failure)
        assertNull(speak().failure)
        assertEquals(AudioFailure.Busy, speak().failure)
    }

    @Test
    fun saysWhyARouteCannotBeOpenedAndClosesTheStream() {
        platform.recorder = { throw NoSuchMethodException("hidden") }
        var closed = false
        val sink = object : ByteArrayOutputStream() {
            override fun close() {
                closed = true
            }
        }
        assertEquals(AudioFailure.Unsupported, capture(sink = sink).failure)
        assertTrue(closed)
    }

    @Test
    fun speechSucceedsOnlyWhenAllOfItArrived() {
        val whole = speak()
        queued.removeAt(0).run()
        assertNull(held.awaitEnd(whole.session, 8))
        val short = speak()
        queued.removeAt(0).run()
        assertEquals(AudioFailure.Failed, held.awaitEnd(short.session, 20))
    }

    @Test
    fun aDeadClientsSessionsStop() {
        val player = Player()
        platform.player = { player }
        val opened = speak()
        held.closeOwner(owner)
        queued.forEach { it.run() }
        assertTrue(player.stopped)
        assertEquals(0, player.written.size)
        assertEquals(AudioFailure.Failed, held.awaitEnd(opened.session, 8))
    }

    @Test
    fun aStoppedSideCanBeOpenedAgain() {
        val first = capture()
        held.close(first.session)
        assertNull(capture().failure)
    }

    @Test
    fun measuringGivesALevelAndNoSound() {
        platform.recorder = {
            Recorder(reads = Int.MAX_VALUE)
        }
        val sessions = CallAudioSessions(platform, Clock())
        val measured = sessions.measure(CaptureSide.Caller, CaptureRoute.Redirect, 100, 8_000, owner)
        assertNull(measured.failure)
        assertTrue(measured.loudDb > Measurement.SILENT_DB)
    }

    @Test
    fun aMeasurementThatHearsNothingEnds() {
        val release = CountDownLatch(1)
        platform.recorder = {
            object : PlatformRecorder by Recorder() {
                override fun read(into: ByteArray): Int {
                    release.await(5, TimeUnit.SECONDS)
                    return -1
                }

                override fun stop() = release.countDown()
            }
        }
        val sessions = CallAudioSessions(platform, Clock(), measureGraceMillis = 20)
        val measured = sessions.measure(CaptureSide.Caller, CaptureRoute.Direct, 10, 8_000, owner)
        assertNotNull(measured.failure)
        assertEquals(AudioFailure.Stalled, measured.failure)
    }

    @Test
    fun communicationLoopbackWorksInCommunicationModeAndRejectsMicForCaller() {
        platform.mode = COMMUNICATION_AUDIO_MODE
        val sessions = CallAudioSessions(platform, Clock())

        // PSTN routes report Unsupported (not WrongAudioMode) so the probe advances to CommunicationLoopback.
        assertEquals(
            AudioFailure.Unsupported,
            sessions.measure(CaptureSide.Caller, CaptureRoute.Redirect, 100, 8_000, owner).failure,
        )

        // Caller side requires REMOTE_SUBMIX_DEVICE; microphone is rejected.
        platform.recorder = { Recorder(reads = Int.MAX_VALUE).apply { route = { MICROPHONE } } }
        assertEquals(
            AudioFailure.RouteNotTelephony,
            sessions.measure(CaptureSide.Caller, CaptureRoute.CommunicationLoopback, 100, 8_000, owner).failure,
        )

        platform.recorder = { Recorder(reads = Int.MAX_VALUE).apply { route = { REMOTE_SUBMIX_DEVICE } } }
        val callerMeasured = sessions.measure(CaptureSide.Caller, CaptureRoute.CommunicationLoopback, 100, 8_000, owner)
        assertNull(callerMeasured.failure)
        assertTrue(callerMeasured.loudDb > Measurement.SILENT_DB)

        // Own side accepts microphone and rejects remote submix.
        platform.recorder = { Recorder(reads = Int.MAX_VALUE).apply { route = { MICROPHONE } } }
        val ownMeasured = sessions.measure(CaptureSide.Own, CaptureRoute.CommunicationLoopback, 100, 8_000, owner)
        assertNull(ownMeasured.failure)
        assertTrue(ownMeasured.loudDb > Measurement.SILENT_DB)
    }
}

class LevelMeterTest {
    private fun tone(amplitude: Int, samples: Int) = ByteArray(samples * 2) {
        val value = if (it / 2 % 2 == 0) amplitude else -amplitude
        (if (it % 2 == 0) value else value shr 8).toByte()
    }

    @Test
    fun measuresDecibelsBelowFullScale() {
        var full = 0
        val meter = LevelMeter(8_000, 500) { full++ }
        // Fed in uneven pieces, so that samples are split between them.
        val sound = tone(3_277, 6_000)
        var from = 0
        while (from < sound.size) {
            val take = minOf(333, sound.size - from)
            meter.write(sound, from, take)
            from += take
        }
        assertEquals(-20.0, meter.loudDb(), 0.1)
        assertTrue(meter.full)
        assertEquals(1, full)
    }

    @Test
    fun silenceIsTheBottomOfTheScale() {
        val meter = LevelMeter(8_000, 200) {}
        meter.write(ByteArray(3_200))
        assertEquals(Measurement.SILENT_DB, meter.loudDb(), 0.0)
    }
}
