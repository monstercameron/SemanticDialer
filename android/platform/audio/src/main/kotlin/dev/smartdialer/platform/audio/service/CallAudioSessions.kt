package dev.smartdialer.platform.audio.service

import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.ServiceCheck
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal val SAMPLE_RATES = 8_000..48_000
internal const val MAX_MEASURE_MILLIS = 15_000
internal const val MEASURE_GRACE_MILLIS = 5_000L
private const val CHUNKS_PER_SECOND = 50

/** The id of a session, or why none was opened. */
internal data class Opened(val session: Int, val failure: AudioFailure? = null)

private fun refused(failure: AudioFailure) = Opened(0, failure)

/**
 * The sessions of the user service. There is at most one capture of each side and one speech at a
 * time. Every session belongs to an owner, the client process, and ends with it.
 */
internal class CallAudioSessions(
    private val platform: CallAudioPlatform,
    private val clock: PumpClock = PumpClock.Real,
    private val measureGraceMillis: Long = MEASURE_GRACE_MILLIS,
    private val launch: (Runnable) -> Unit = { Thread(it, "call-audio").start() },
) {
    /** What is exclusive: one capture per side, one speech. */
    private enum class Slot { Caller, Own, Speech }

    private class Session(val slot: Slot, val owner: Any, val stop: () -> Unit) {
        val done = CountDownLatch(1)

        @Volatile
        var failure: AudioFailure? = null

        @Volatile
        var bytes = 0L
    }

    private val lock = Any()
    private val sessions = HashMap<Int, Session>()
    private var lastId = 0

    fun check(): ServiceCheck = if (platform.isShell()) platform.check() else ServiceCheck(shell = false)

    private fun blocker(sampleRate: Int): AudioFailure? = when {
        !platform.isShell() -> AudioFailure.NotShell
        sampleRate !in SAMPLE_RATES -> AudioFailure.BadAudio
        platform.audioMode() !in CALL_AUDIO_MODES -> AudioFailure.WrongAudioMode
        else -> null
    }

    private fun captureBlocker(sampleRate: Int, route: CaptureRoute): AudioFailure? {
        val mode = platform.audioMode()
        return when {
            !platform.isShell() -> AudioFailure.NotShell
            sampleRate !in SAMPLE_RATES -> AudioFailure.BadAudio
            mode !in CALL_AUDIO_MODES && mode != COMMUNICATION_AUDIO_MODE -> AudioFailure.WrongAudioMode
            mode !in route.allowedAudioModes() -> AudioFailure.Unsupported
            else -> null
        }
    }

    private fun slotOf(side: CaptureSide) = if (side == CaptureSide.Caller) Slot.Caller else Slot.Own

    /** A slot is free again as soon as its session has ended, collected or not. */
    private fun busy(slot: Slot) = sessions.values.any { it.slot == slot && it.done.count > 0 }

    /** [sink] is closed when the session ends, or at once when none is opened. */
    fun openCapture(side: CaptureSide, route: CaptureRoute, sampleRate: Int, sink: OutputStream, owner: Any): Opened =
        synchronized(lock) {
            val slot = slotOf(side)
            val blocker = captureBlocker(sampleRate, route) ?: AudioFailure.Busy.takeIf { busy(slot) }
            if (blocker != null) return@synchronized refused(blocker).also { sink.closeQuietly() }
            val recorder = try {
                platform.recorder(side, route, sampleRate)
            } catch (failed: Exception) {
                sink.closeQuietly()
                return@synchronized refused(failureOf(failed))
            }
            val pump = CapturePump(
                platform = platform,
                recorder = recorder,
                sink = sink,
                chunkBytes = chunkBytes(sampleRate),
                clock = clock,
                allowedModes = route.allowedAudioModes(),
                acceptsDevice = { route.acceptsDevice(side, it) },
            )
            start(slot, owner, stop = { pump.requestStop() }) { session ->
                try {
                    session.failure = pump.run()
                } finally {
                    sink.closeQuietly()
                }
            }
        }

    /** [source] is closed when the session ends, or at once when none is opened. */
    fun openSpeech(route: SpeechRoute, sampleRate: Int, channels: Int, source: InputStream, owner: Any): Opened =
        synchronized(lock) {
            val blocker = blocker(sampleRate)
                ?: AudioFailure.BadAudio.takeIf { channels !in 1..2 }
                ?: AudioFailure.Busy.takeIf { busy(Slot.Speech) }
            if (blocker != null) return@synchronized refused(blocker).also { source.closeQuietly() }
            val player = try {
                platform.player(route, sampleRate, channels)
            } catch (failed: Exception) {
                source.closeQuietly()
                return@synchronized refused(failureOf(failed))
            }
            val pump = SpeechPump(platform, player, source, clock)
            start(Slot.Speech, owner, stop = { pump.requestStop() }) { session ->
                try {
                    session.failure = pump.run()
                    session.bytes = pump.bytesTaken
                } finally {
                    source.closeQuietly()
                }
            }
        }

    private fun start(slot: Slot, owner: Any, stop: () -> Unit, work: (Session) -> Unit): Opened {
        val session = Session(slot, owner, stop)
        val id = ++lastId
        sessions[id] = session
        launch {
            try {
                work(session)
            } catch (_: Throwable) {
                session.failure = AudioFailure.Failed
            } finally {
                session.done.countDown()
            }
        }
        return Opened(id)
    }

    /**
     * Waits for the end of a session and forgets it. Speech counts as played only if all
     * [expectedBytes] arrived, so that a client that stopped half way is not told it succeeded.
     * A session that was stopped from outside is unknown by then, which is a failure.
     */
    fun awaitEnd(id: Int, expectedBytes: Long): AudioFailure? {
        val session = synchronized(lock) { sessions[id] } ?: return AudioFailure.Failed
        session.done.await()
        synchronized(lock) { sessions.remove(id) }
        return session.failure
            ?: AudioFailure.Failed.takeIf { session.slot == Slot.Speech && session.bytes != expectedBytes }
    }

    fun close(id: Int) {
        val session = synchronized(lock) { sessions.remove(id) } ?: return
        session.stop()
    }

    fun closeOwner(owner: Any) = stopAll { it.owner == owner }

    fun closeAll() = stopAll { true }

    private fun stopAll(which: (Session) -> Boolean) {
        val found = synchronized(lock) {
            val matching = sessions.filterValues(which)
            matching.keys.toList().forEach(sessions::remove)
            matching.values.toList()
        }
        found.forEach { it.stop() }
    }

    /** Listens for [millis] and answers with the level only. */
    fun measure(side: CaptureSide, route: CaptureRoute, millis: Int, sampleRate: Int, owner: Any): Measurement {
        require(millis in 1..MAX_MEASURE_MILLIS) { "A measurement is short." }
        var pump: CapturePump? = null
        val meter = LevelMeter(sampleRate, millis) { pump?.requestStop() }
        var started: Session? = null
        val opened = synchronized(lock) {
            val slot = slotOf(side)
            val blocker = captureBlocker(sampleRate, route) ?: AudioFailure.Busy.takeIf { busy(slot) }
            if (blocker != null) return@synchronized refused(blocker)
            val recorder = try {
                platform.recorder(side, route, sampleRate)
            } catch (failed: Exception) {
                return@synchronized refused(failureOf(failed))
            }
            val made = CapturePump(
                platform = platform,
                recorder = recorder,
                sink = meter,
                chunkBytes = chunkBytes(sampleRate),
                clock = clock,
                allowedModes = route.allowedAudioModes(),
                acceptsDevice = { route.acceptsDevice(side, it) },
            )
            pump = made
            start(slot, owner, stop = { made.requestStop() }) { it.failure = made.run() }
                .also { started = sessions[it.session] }
        }
        val session = started ?: return Measurement(opened.failure ?: AudioFailure.Failed)
        val ended = session.done.await(millis + measureGraceMillis, TimeUnit.MILLISECONDS)
        if (!ended) session.stop()
        synchronized(lock) { sessions.remove(opened.session) }
        val failure = session.failure ?: when {
            !ended -> AudioFailure.Stalled
            !meter.full -> AudioFailure.CallEnded
            else -> null
        }
        return if (failure == null) Measurement(null, meter.loudDb()) else Measurement(failure)
    }

    private fun chunkBytes(sampleRate: Int) = sampleRate / CHUNKS_PER_SECOND * 2

    private fun Closeable.closeQuietly() {
        runCatching { close() }
    }
}

/** What an exception from opening a stream means. */
internal fun failureOf(failed: Exception): AudioFailure =
    when (val root = (failed as? InvocationTargetException)?.targetException ?: failed) {
        is CallAudioException -> root.failure
        is SecurityException -> AudioFailure.PermissionMissing
        is UnsupportedOperationException, is ReflectiveOperationException -> AudioFailure.Unsupported
        else -> AudioFailure.OpenFailed
    }
