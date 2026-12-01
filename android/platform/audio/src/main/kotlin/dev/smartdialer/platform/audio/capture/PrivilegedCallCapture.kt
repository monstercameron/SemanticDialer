package dev.smartdialer.platform.audio.capture

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.audioBlocker
import dev.smartdialer.platform.audio.capability.ProvenRoutes
import dev.smartdialer.platform.audio.privileged.CAPTURE_RATE
import dev.smartdialer.platform.audio.privileged.CaptureSession
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.probe.AudioAbility
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** A side that gives nothing for this long has stopped. */
internal val CAPTURE_STALL: Duration = Duration.ofSeconds(5)

/** Exact digital silence on every side for this long is a failure; a pause in speech is not. */
internal val SILENCE_LIMIT: Duration = Duration.ofSeconds(15)

private const val WATCH_MILLIS = 500L

/** How long a stream that ended waits for the news that the call or the permission ended. */
private const val END_GRACE_MILLIS = 1_500L

/** Why capturing stops. A null [failure] is the ordinary end: permission withdrawn or call over. */
private data class End(val failure: AudioFailure?)

/**
 * The sound of a call through the user service. It starts only with an active grant for that call,
 * on an output that a test proved, and ends when the grant or the call does. Every side is needed:
 * when one fails, the whole capture fails.
 */
internal class PrivilegedCallCapture(
    private val provider: PrivilegedAudioProvider,
    private val calls: LiveAudioCalls,
    private val proven: ProvenRoutes,
    private val sides: List<CaptureSide>,
    private val time: TimeSource,
) : CallAudioCapture {
    override fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk> = channelFlow {
        if (grant.call != call) throw CallAudioException(AudioFailure.GrantForOtherCall)
        if (!grant.isActive) return@channelFlow
        val output = usableOutput(call) ?: return@channelFlow
        val routes = sides.map { side ->
            side to (proven.captureRoute(side, output) ?: throw CallAudioException(AudioFailure.NotProven))
        }
        val audio = provider.connect()
        val open = mutableListOf<Pair<CaptureSide, CaptureSession>>()
        try {
            for ((side, route) in routes) {
                // Asked before each side: both can change while the service answers.
                if (!grant.isActive || usableOutput(call) == null) return@channelFlow
                open += side to audio.openCapture(side, route, CAPTURE_RATE)
            }
            move(call, grant, output, open)
        } finally {
            open.forEach { it.second.close() }
        }
    }

    /** The call's output, or null when the call is simply over or held. */
    private fun usableOutput(call: CallId): CallOutput? {
        val now = calls.calls.value
        val blocker = now.audioBlocker(call) ?: return now.first { it.id == call }.output
        if (blocker.isOrdinaryEnd()) return null
        throw CallAudioException(blocker)
    }

    private fun AudioFailure.isOrdinaryEnd() = this == AudioFailure.CallEnded || this == AudioFailure.CallNotConnected

    /** Waits until the grant or the call no longer allows capturing on [output]. */
    private suspend fun over(call: CallId, grant: RecordingGrant, output: CallOutput): End =
        combine(grant.active, calls.calls) { active, now ->
            val blocker = now.audioBlocker(call)
            when {
                !active -> End(null)

                blocker != null -> End(blocker.takeUnless { it.isOrdinaryEnd() })

                // Moved to an output that no test covers.
                now.first { it.id == call }.output.let { it != output && sides.any { side -> unproven(side, it) } } ->
                    End(AudioFailure.NotProven)

                else -> null
            }
        }.first { it != null }!!

    private fun unproven(side: CaptureSide, output: CallOutput) = proven.captureRoute(side, output) == null

    private suspend fun ProducerScope<CallAudioChunk>.move(
        call: CallId,
        grant: RecordingGrant,
        output: CallOutput,
        open: List<Pair<CaptureSide, CaptureSession>>,
    ) {
        val ending = CompletableDeferred<End>()
        // When each side began waiting for sound, or null while it is not waiting.
        val waitingSince = arrayOfNulls<Duration>(open.size)
        val silentSamples = LongArray(open.size)
        val silenceLimit = SILENCE_LIMIT.seconds * CAPTURE_RATE
        coroutineScope {
            open.forEachIndexed { index, (side, session) ->
                launch {
                    val buffer = ByteArray(CAPTURE_RATE / 50 * 2)
                    // The first half of a sample that was split between two reads.
                    var half: Byte? = null
                    while (!ending.isCompleted) {
                        waitingSince[index] = time.elapsed()
                        val read = session.read(buffer)
                        waitingSince[index] = null
                        if (read < 0) {
                            val why = session.failure()
                            // The service often notices the end of a call before the app is told.
                            val ordinary = withTimeoutOrNull(END_GRACE_MILLIS) { over(call, grant, output) }
                            ending.complete(ordinary ?: End(why ?: AudioFailure.Failed))
                            break
                        }
                        if (read == 0) continue
                        val joined = half?.let { byteArrayOf(it) + buffer.copyOf(read) } ?: buffer.copyOf(read)
                        // Whole samples only.
                        val whole = joined.size - joined.size % 2
                        half = joined.getOrNull(whole)
                        if (whole == 0) continue
                        if (!grant.isActive) {
                            ending.complete(End(null))
                            break
                        }
                        val blocker = calls.calls.value.audioBlocker(call)
                        if (blocker != null) {
                            ending.complete(End(blocker.takeUnless { it.isOrdinaryEnd() }))
                            break
                        }
                        val pcm = joined.copyOf(whole)
                        silentSamples[index] = if (pcm.all { it == 0.toByte() }) {
                            silentSamples[index] + whole / 2
                        } else {
                            0
                        }
                        if (silentSamples.all { it >= silenceLimit }) {
                            ending.complete(End(AudioFailure.OnlySilence))
                            break
                        }
                        send(CallAudioChunk(pcm, CAPTURE_RATE, side = side.audioSide()))
                    }
                }
            }
            launch { ending.complete(over(call, grant, output)) }
            launch {
                while (true) {
                    delay(WATCH_MILLIS)
                    val now = time.elapsed()
                    if (waitingSince.any { it != null && now - it >= CAPTURE_STALL }) {
                        ending.complete(End(AudioFailure.Stalled))
                    }
                }
            }
            val end = ending.await()
            // Closing first wakes the sides that are waiting for sound.
            open.forEach { it.second.close() }
            coroutineContext.cancelChildren()
            end.failure?.let { failure ->
                if (failure == AudioFailure.RouteNotTelephony) disprove(output)
                throw CallAudioException(failure)
            }
        }
    }

    private fun disprove(output: CallOutput) {
        // The side is not told, so each captured side has to be tested again.
        sides.forEach {
            val ability = if (it == CaptureSide.Caller) AudioAbility.HearCaller else AudioAbility.CaptureOwn
            proven.disprove(ability, output, AudioFailure.RouteNotTelephony)
        }
    }
}

private fun CaptureSide.audioSide() = if (this == CaptureSide.Caller) AudioSide.Them else AudioSide.Me
