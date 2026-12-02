/*
 * The guided test of what this phone does with the audio of a call (docs/planning/call-audio.md,
 * Probe plan). The user runs it during a real call, one step for each tap.
 *
 * It keeps no sound: while listening, only loudness comes back from the user service. It is the only
 * code that can say a phone is able to hear a call or to speak into it, and it says so only for the
 * configuration of the call it tested (capability/CallSetup.kt).
 */
package dev.smartdialer.platform.audio.probe

import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.model.CallId
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.LiveAudioCalls
import dev.smartdialer.platform.audio.MicrophoneMute
import dev.smartdialer.platform.audio.audioBlocker
import dev.smartdialer.platform.audio.capability.CallSetup
import dev.smartdialer.platform.audio.capability.CallSetups
import dev.smartdialer.platform.audio.privileged.CaptureRoute
import dev.smartdialer.platform.audio.privileged.CaptureSide
import dev.smartdialer.platform.audio.privileged.Measurement
import dev.smartdialer.platform.audio.privileged.PrivilegedAudio
import dev.smartdialer.platform.audio.privileged.PrivilegedAudioProvider
import dev.smartdialer.platform.audio.privileged.SpeechRoute
import dev.smartdialer.platform.audio.privileged.captureRoutes
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.speech.SpeechPlayer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.random.Random

/** How long each listening measurement lasts. */
internal const val LISTEN_MILLIS = 6_000
private const val MEASURE_TIMEOUT_MILLIS = LISTEN_MILLIS + 10_000L

/** Someone speaking is at least this loud, in decibels below full scale. */
internal const val LOUD_DB = -45.0

/** A side is told apart from the other when it is this much louder while its own person speaks. */
internal const val SEPARATION_DB = 10.0

private val SHORTEST_TEST_SPEECH = Duration.ofSeconds(1)
private const val CODE_DIGITS = 3

/** Both must be true, answered by the user for this call. */
data class ProbeConfirmation(
    /** The other end is the user's own second phone, or someone who agreed to this recording test. */
    val otherPersonAgreed: Boolean,
    val notAnEmergencyNumber: Boolean,
)

/** What the user is asked to do before tapping, and what the app then does. */
enum class ProbeStep {
    /** The other person counts aloud while the user stays silent, until the step ends. */
    TheySpeak,

    /** The user counts aloud while the other person stays silent, until the step ends. */
    YouSpeak,

    /** The app speaks into the call. The other person listens and repeats the numbers. */
    Speech,
}

sealed interface ProbeState {
    data object Idle : ProbeState

    /** Waiting for the user to start [step]. */
    data class Waiting(val step: ProbeStep) : ProbeState

    data class Running(val step: ProbeStep) : ProbeState

    /**
     * The speech was sent. Ask which numbers the other person heard, and whether anything came from
     * this phone. The numbers are not shown here: only the other person can know them.
     */
    data object Asking : ProbeState

    /** [step] could not be finished for a reason that says nothing about the phone. It can be run again. */
    data class Interrupted(val step: ProbeStep, val failure: AudioFailure) : ProbeState

    data class Finished(val results: List<AbilityResult>) : ProbeState
}

/** What the user answers after the speech step. */
data class SpeechAnswer(
    /** The numbers the other person repeated. Anything but digits is ignored. */
    val theyRepeated: String,
    /** Anything at all was heard from this phone's speaker or earpiece. */
    val heardFromThisPhone: Boolean,
)

/** What can be told without a call. A null answer means it is not known. */
data class SetupReport(
    val shizuku: ShizukuState,
    val shell: Boolean? = null,
    val permissions: Map<String, Boolean> = emptyMap(),
    val interceptable: Boolean? = null,
    val telephonyInput: Boolean? = null,
    val telephonyOutput: Boolean? = null,
    val failure: AudioFailure? = null,
)

/** The values of a report of the tests. */
data class ProbeReport(
    val build: String,
    val securityPatch: String,
    /** The Shizuku server that is running, or null when it is not known. */
    val server: String?,
    /** What the last check without a call found, if there was one. */
    val setup: SetupReport?,
    /** Oldest first. */
    val results: List<ReportedResult>,
)

/** One result. It [counts] only while the system and Shizuku are those it was tested with. */
data class ReportedResult(val result: AbilityResult, val counts: Boolean)

/** Makes the sound of the test sentence, with the app's voice. */
fun interface ProbeVoice {
    fun say(text: String): Flow<CallAudioChunk>
}

/** The sentence spoken into the test call. */
internal fun testSentence(code: String): String =
    "This is a sound test. Please say these numbers back: ${code.toList().joinToString(". ")}."

/** Whether a failure says that the phone cannot do it, rather than that the test was disturbed. */
internal fun AudioFailure.isAboutThePhone(): Boolean = this in setOf(
    AudioFailure.PermissionMissing,
    AudioFailure.NoTelephonyDevice,
    AudioFailure.Unsupported,
    AudioFailure.OpenFailed,
    AudioFailure.RouteNotTelephony,
    AudioFailure.Silenced,
    AudioFailure.OnlySilence,
    AudioFailure.Stalled,
)

/**
 * Null when a side is proven: heard while its person spoke, and clearly quieter while the other one
 * did. A microphone recorded in place of the caller fails the second part. Software playback
 * loopback ([CaptureRoute.CommunicationLoopback] on [CaptureSide.Caller]) is already verified by
 * [CapturePump] to come from `TYPE_REMOTE_SUBMIX` rather than the microphone, so [requireSeparation]
 * is false for it.
 */
internal fun judge(
    whileSpeaking: Measurement,
    whileSilent: Measurement,
    requireSeparation: Boolean = true,
): AudioFailure? =
    whileSpeaking.failure ?: whileSilent.failure ?: when {
        whileSpeaking.loudDb < LOUD_DB -> AudioFailure.NoSound
        requireSeparation && whileSpeaking.loudDb - whileSilent.loudDb < SEPARATION_DB -> AudioFailure.SidesNotSeparate
        else -> null
    }

private typealias Listening = Map<Pair<CaptureSide, CaptureRoute>, Measurement>

/** Ends a step without a result. */
private class Disturbed(val failure: AudioFailure) : Exception(failure.name)

/** The test. One call at a time; its functions are meant to be called from the screen showing it. */
class AudioProbe internal constructor(
    private val provider: PrivilegedAudioProvider,
    private val calls: LiveAudioCalls,
    private val player: SpeechPlayer,
    private val results: ProbeResults,
    private val shizuku: StateFlow<ShizukuState>,
    private val mute: MicrophoneMute?,
    private val time: TimeSource,
    private val setups: CallSetups,
    private val random: Random = Random.Default,
) {
    /** One test, of one call in one configuration. */
    private class Run(val call: CallId, val setup: CallSetup, val voice: ProbeVoice) {
        var theySpoke: Listening = emptyMap()
        val found = mutableListOf<AbilityResult>()
        var route = 0
        var code = ""
        var lastSpeechFailure: AudioFailure? = null

        /** Completed when the user stops the test. */
        val stopped = CompletableDeferred<Unit>()
    }

    private val current = MutableStateFlow<ProbeState>(ProbeState.Idle)
    private val running = Mutex()

    @Volatile
    private var run: Run? = null

    private var setup: SetupReport? = null

    val state: StateFlow<ProbeState> = current.asStateFlow()

    /** Looks at Shizuku, the shell's permissions and the phone's telephony audio. Needs no call. */
    suspend fun checkSetup(): SetupReport {
        val report = try {
            val check = provider.connect().check()
            SetupReport(
                shizuku.value,
                check.shell,
                check.permissions,
                check.interceptable,
                check.telephonyInput,
                check.telephonyOutput,
            )
        } catch (failed: CallAudioException) {
            SetupReport(shizuku.value, failure = failed.failure)
        }
        setup = report
        return report
    }

    /**
     * Starts a test of the connected [call]. Null when it began, else why it did not. A call with an
     * unknown part in its configuration is not tested: no result could count for it.
     */
    fun begin(call: CallId, confirmation: ProbeConfirmation, voice: ProbeVoice): AudioFailure? {
        if (!confirmation.otherPersonAgreed || !confirmation.notAnEmergencyNumber) return AudioFailure.NotProven
        if (running.isLocked) return AudioFailure.Busy
        val now = calls.calls.value
        now.audioBlocker(call)?.let { return it }
        if (setups.server.value == null) return AudioFailure.ShizukuUnavailable
        val setup = setups.of(now.first { it.id == call }) ?: return AudioFailure.UnknownSetup
        run = Run(call, setup, voice)
        current.value = ProbeState.Waiting(ProbeStep.TheySpeak)
        return null
    }

    /** Ends the test. What was already found stays saved. */
    fun stop() {
        run?.stopped?.complete(Unit)
        run = null
        current.value = ProbeState.Idle
    }

    /** Runs the step the test is waiting on, or again the one that was interrupted. */
    suspend fun runStep() {
        val test = run ?: return
        val step = when (val now = current.value) {
            is ProbeState.Waiting -> now.step
            is ProbeState.Interrupted -> now.step
            else -> return
        }
        if (!running.tryLock()) return
        try {
            show(test, ProbeState.Running(step))
            val next = try {
                guarded(test) {
                    when (step) {
                        ProbeStep.TheySpeak -> theySpeak(test)
                        ProbeStep.YouSpeak -> youSpeak(test)
                        ProbeStep.Speech -> speech(test)
                    }
                }
            } catch (cancelled: CancellationException) {
                show(test, ProbeState.Interrupted(step, AudioFailure.Failed))
                throw cancelled
            } catch (disturbed: Disturbed) {
                ProbeState.Interrupted(step, disturbed.failure)
            } catch (failed: CallAudioException) {
                ProbeState.Interrupted(step, failed.failure)
            } catch (_: Exception) {
                ProbeState.Interrupted(step, AudioFailure.StorageFailed)
            }
            show(test, next)
        } finally {
            running.unlock()
        }
    }

    /** Only the run being shown may change what is shown. */
    private fun show(test: Run, state: ProbeState) {
        if (run === test) current.value = state
    }

    /** Runs [step] for as long as the call stays fit for it and the user does not stop. */
    private suspend fun guarded(test: Run, step: suspend () -> ProbeState): ProbeState = coroutineScope {
        check(test)
        val disturbed = CompletableDeferred<AudioFailure>()
        val watcher = launch {
            val changes = combine(calls.calls, setups.server) { _, _ -> blocker(test) }
            changes.filterNotNull().first().let(disturbed::complete)
        }
        val work = async { step() }
        val result = select {
            test.stopped.onAwait {
                work.cancel()
                ProbeState.Idle
            }
            disturbed.onAwait {
                work.cancel()
                throw Disturbed(it)
            }
            work.onAwait { it }
        }
        watcher.cancel()
        result
    }

    private fun blocker(test: Run): AudioFailure? {
        val now = calls.calls.value
        now.audioBlocker(test.call)?.let { return it }
        val current = now.first { it.id == test.call }
        return when {
            current.output != test.setup.output -> AudioFailure.RouteChanged
            setups.of(current) != test.setup -> AudioFailure.SetupChanged
            else -> null
        }
    }

    private fun check(test: Run) {
        blocker(test)?.let { throw Disturbed(it) }
    }

    /** Measures both sides, the caller's by each of its ways in turn. */
    private suspend fun listen(test: Run): Listening {
        val audio = provider.connect()
        // Connecting may have found another Shizuku.
        check(test)
        val found = LinkedHashMap<Pair<CaptureSide, CaptureRoute>, Measurement>()
        val callerRoutes = captureRoutes(CaptureSide.Caller)
        coroutineScope {
            val own = async {
                captureRoutes(CaptureSide.Own).map { route ->
                    route to measure(audio, CaptureSide.Own, route)
                }
            }
            for (route in callerRoutes) found[CaptureSide.Caller to route] = measure(audio, CaptureSide.Caller, route)
            for ((route, measurement) in own.await()) found[CaptureSide.Own to route] = measurement
        }
        check(test)
        return found
    }

    private suspend fun measure(audio: PrivilegedAudio, side: CaptureSide, route: CaptureRoute): Measurement {
        val measured = withTimeoutOrNull(MEASURE_TIMEOUT_MILLIS) { audio.measure(side, route, LISTEN_MILLIS) }
            ?: Measurement(AudioFailure.Stalled)
        val failure = measured.failure
        if (failure != null && !failure.isAboutThePhone()) throw Disturbed(failure)
        return measured
    }

    private suspend fun theySpeak(test: Run): ProbeState {
        test.theySpoke = listen(test)
        return ProbeState.Waiting(ProbeStep.YouSpeak)
    }

    private suspend fun youSpeak(test: Run): ProbeState {
        // A muted microphone would make the user's side look broken.
        val muted = mute?.takeIf { it.muted }
        muted?.setMuted(false)
        val youSpoke = try {
            listen(test)
        } finally {
            muted?.setMuted(true)
        }
        conclude(test, AudioAbility.HearCaller, CaptureSide.Caller, speaking = test.theySpoke, silent = youSpoke)
        conclude(test, AudioAbility.CaptureOwn, CaptureSide.Own, speaking = youSpoke, silent = test.theySpoke)
        return ProbeState.Waiting(ProbeStep.Speech)
    }

    private fun conclude(test: Run, ability: AudioAbility, side: CaptureSide, speaking: Listening, silent: Listening) {
        val judged = captureRoutes(side).map { route ->
            val requireSeparation = !(side == CaptureSide.Caller && route == CaptureRoute.CommunicationLoopback)
            route to judge(speaking.getValue(side to route), silent.getValue(side to route), requireSeparation)
        }
        val working = judged.firstOrNull { it.second == null }
        val failure = if (working != null) {
            null
        } else {
            judged.firstOrNull { it.second != AudioFailure.Unsupported }?.second ?: judged.first().second
        }
        save(test, ability, working?.first?.name, failure)
    }

    private fun save(test: Run, ability: AudioAbility, route: String?, failure: AudioFailure?) {
        val result = AbilityResult(ability, test.setup, route != null, route, failure, time.now())
        results.save(result)
        test.found.removeAll { it.ability == ability }
        test.found += result
    }

    /** Speaks by the next way the phone accepts. */
    private suspend fun speech(test: Run): ProbeState {
        while (test.route < SpeechRoute.entries.size) {
            val route = SpeechRoute.entries[test.route]
            test.code = List(CODE_DIGITS) { random.nextInt(10) }.joinToString("")
            var length = Duration.ZERO
            var whole = false
            val audio = test.voice.say(testSentence(test.code))
                .onStart {
                    length = Duration.ZERO
                    whole = false
                }
                .onEach { length += it.duration }
                .onCompletion { whole = it == null }
            val failure = player.play(test.call, test.setup, route, audio, muteMicrophone = true)
            if (failure == null) {
                // Too short to have held the sentence: the voice failed, not the phone.
                if (!whole || length < SHORTEST_TEST_SPEECH) throw Disturbed(AudioFailure.BadAudio)
                return ProbeState.Asking
            }
            if (!failure.isAboutThePhone()) throw Disturbed(failure)
            test.lastSpeechFailure = failure
            test.route++
        }
        save(test, AudioAbility.SpeakToCaller, null, test.lastSpeechFailure ?: AudioFailure.NotHeard)
        return ProbeState.Finished(test.found.toList())
    }

    /** The user's report of the speech step. Speaking counts as working only after a right answer. */
    fun answer(answer: SpeechAnswer) {
        val test = run ?: return
        if (current.value != ProbeState.Asking) return
        val route = SpeechRoute.entries[test.route]
        val next = try {
            when {
                // Nothing else is tried: this phone put call speech where others can hear it.
                answer.heardFromThisPhone -> {
                    save(test, AudioAbility.SpeakToCaller, null, AudioFailure.PlayedAloud)
                    ProbeState.Finished(test.found.toList())
                }

                answer.theyRepeated.filter { it.isDigit() } == test.code -> {
                    save(test, AudioAbility.SpeakToCaller, route.name, null)
                    ProbeState.Finished(test.found.toList())
                }

                else -> {
                    test.lastSpeechFailure = AudioFailure.NotHeard
                    test.route++
                    if (test.route < SpeechRoute.entries.size) {
                        ProbeState.Waiting(ProbeStep.Speech)
                    } else {
                        save(test, AudioAbility.SpeakToCaller, null, AudioFailure.NotHeard)
                        ProbeState.Finished(test.found.toList())
                    }
                }
            }
        } catch (_: Exception) {
            ProbeState.Interrupted(ProbeStep.Speech, AudioFailure.StorageFailed)
        }
        show(test, next)
    }

    /** What a report to keep or share holds. It has no phone number, name or sound. The app words it. */
    fun report(): ProbeReport = ProbeReport(
        build = setups.system.build,
        securityPatch = setups.system.securityPatch,
        server = setups.server.value,
        setup = setup,
        results = results.all.value.sortedBy { it.testedAt }.map { ReportedResult(it, setups.current(it.setup)) },
    )
}
