package dev.smartdialer.platform.audio.capture

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.AudioSide
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.audioBlocker
import dev.smartdialer.platform.audio.capability.CallSetup
import dev.smartdialer.platform.audio.capability.ProvenRoutes
import dev.smartdialer.platform.audio.privileged.CAPTURE_RATE
import dev.smartdialer.platform.audio.privileged.CaptureRoute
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
 * in a call configuration that a test proved, and ends when the grant or the call does, or when the
 * configuration becomes one that does not prove the same routes. Every side is needed: when one
 * fails, the whole capture fails.
 */
internal class PrivilegedCallCapture(
    private val provider: PrivilegedAudioProvider,
    private val calls: LiveAudioCalls,
    private val proven: ProvenRoutes,
    private val sides: List<CaptureSide>,
    private val time: TimeSource,
    private val autoFallback: Boolean = false,
) : CallAudioCapture {
    override fun capture(call: CallId, grant: RecordingGrant): Flow<CallAudioChunk> = channelFlow {
        if (grant.call != call) throw CallAudioException(AudioFailure.GrantForOtherCall)
        if (!grant.isActive) return@channelFlow
        val first = usableCall(call) ?: return@channelFlow
        val allowAutoRoute = !grant.keeps || autoFallback
        val setup = proven.setup(first)
        if (setup == null && !allowAutoRoute) throw CallAudioException(AudioFailure.NotProven)
        val audio = provider.connect()
        val open = mutableListOf<Pair<CaptureSide, CaptureSession>>()
        val activeRoutes = mutableListOf<Pair<CaptureSide, CaptureRoute>>()
        try {
            for (side in sides) {
                if (!grant.isActive) return@channelFlow
                val now = usableCall(call) ?: return@channelFlow
                val provenRoute = setup?.let { proven.captureRoute(side, it) }
                val candidates = when {
                    provenRoute != null -> listOf(provenRoute)
                    allowAutoRoute -> autoRoutesFor(side)
                    else -> throw CallAudioException(AudioFailure.NotProven)
                }
                if (!allowAutoRoute && !stillProven(now, activeRoutes + (side to candidates.first()))) {
                    throw CallAudioException(AudioFailure.NotProven)
                }
                var opened: Pair<CaptureRoute, CaptureSession>? = null
                var lastFailure: CallAudioException? = null
                for (route in candidates) {
                    try {
                        opened = route to audio.openCapture(side, route, CAPTURE_RATE)
                        break
                    } catch (e: CallAudioException) {
                        lastFailure = e
                    }
                }
                val (chosenRoute, session) = opened ?: throw (lastFailure ?: CallAudioException(AudioFailure.Failed))
                activeRoutes += side to chosenRoute
                open += side to session
            }
            move(call, grant, setup, activeRoutes, open, allowAutoRoute)
        } finally {
            open.forEach { it.second.close() }
        }
    }

    /** The call, or null when it is simply over or held. */
    private fun usableCall(call: CallId): AudioCall? {
        val now = calls.calls.value
        val blocker = now.audioBlocker(call) ?: return now.first { it.id == call }
        if (blocker.isOrdinaryEnd()) return null
        throw CallAudioException(blocker)
    }

    private fun AudioFailure.isOrdinaryEnd() = this == AudioFailure.CallEnded || this == AudioFailure.CallNotConnected

    /** Whether the configuration [call] is in now proves exactly the [routes] that are in use. */
    private fun stillProven(call: AudioCall, routes: List<Pair<CaptureSide, CaptureRoute>>): Boolean {
        val setup = proven.setup(call) ?: return false
        return routes.all { (side, route) -> proven.captureRoute(side, setup) == route }
    }

    /** Waits until the grant or the call no longer allows capturing by [routes]. */
    private suspend fun over(
        call: CallId,
        grant: RecordingGrant,
        routes: List<Pair<CaptureSide, CaptureRoute>>,
        allowAutoRoute: Boolean,
    ): End = combine(grant.active, calls.calls, proven.server) { active, now, _ ->
        val blocker = now.audioBlocker(call)
        when {
            !active -> End(null)

            blocker != null -> End(blocker.takeUnless { it.isOrdinaryEnd() })

            // The SIM, network, device or Shizuku became one that no test covers.
            !allowAutoRoute && !stillProven(now.first { it.id == call }, routes) -> End(AudioFailure.NotProven)

            else -> null
        }
    }.first { it != null }!!

    private suspend fun ProducerScope<CallAudioChunk>.move(
        call: CallId,
        grant: RecordingGrant,
        setup: CallSetup?,
        routes: List<Pair<CaptureSide, CaptureRoute>>,
        open: List<Pair<CaptureSide, CaptureSession>>,
        allowAutoRoute: Boolean,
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
                            val ordinary = withTimeoutOrNull(END_GRACE_MILLIS) {
                                over(call, grant, routes, allowAutoRoute)
                            }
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
                        val now = calls.calls.value
                        val blocker = now.audioBlocker(call)
                        if (blocker != null) {
                            ending.complete(End(blocker.takeUnless { it.isOrdinaryEnd() }))
                            break
                        }
                        // Asked at the last moment: nothing passes on after the configuration changed.
                        if (!allowAutoRoute && !stillProven(now.first { it.id == call }, routes)) {
                            ending.complete(End(AudioFailure.NotProven))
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
            launch { ending.complete(over(call, grant, routes, allowAutoRoute)) }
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
                if (failure == AudioFailure.RouteNotTelephony && setup != null) disprove(setup)
                throw CallAudioException(failure)
            }
        }
    }

    private fun disprove(setup: CallSetup) {
        // The side is not told, so each captured side has to be tested again.
        sides.forEach {
            val ability = if (it == CaptureSide.Caller) AudioAbility.HearCaller else AudioAbility.CaptureOwn
            proven.disprove(ability, setup, AudioFailure.RouteNotTelephony)
        }
    }

    private companion object {
        fun autoRoutesFor(side: CaptureSide): List<CaptureRoute> = when (side) {
            CaptureSide.Caller -> listOf(
                CaptureRoute.Direct,
                CaptureRoute.Redirect,
                CaptureRoute.CommunicationLoopback,
            )

            CaptureSide.Own -> listOf(
                CaptureRoute.Direct,
                CaptureRoute.CommunicationLoopback,
            )
        }
    }
}

private fun CaptureSide.audioSide() = if (this == CaptureSide.Caller) AudioSide.Them else AudioSide.Me
