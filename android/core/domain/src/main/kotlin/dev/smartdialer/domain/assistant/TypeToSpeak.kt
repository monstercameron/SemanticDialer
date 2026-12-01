// Type-to-speak (BUILD-LIST B18): typed lines said into a call, one at a time and in order. See
// CallAssistant for how the app connects it.

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.platform.IdSource
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.speech.EngineException
import dev.smartdialer.domain.speech.EngineProblem
import dev.smartdialer.domain.speech.Voice
import dev.smartdialer.domain.telecom.EmergencyNumbers
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration

/** The longest line that is accepted. */
const val LONGEST_TYPED_LINE = 500

/** Why a typed line was not spoken, or not all of it. */
sealed interface TypedFailure {
    /** This phone cannot speak into this call now. */
    data object Unavailable : TypedFailure

    /** Playback stopped early. Part of the line may have been heard. */
    data object Interrupted : TypedFailure

    data object PlaybackFailed : TypedFailure

    data object TimedOut : TypedFailure

    data object VoiceUnavailable : TypedFailure

    /** The voice cannot say [words]. Nothing was said. */
    data class UnsupportedWords(val words: List<String>) : TypedFailure

    data object CallEnded : TypedFailure

    data object CallNotConnected : TypedFailure

    data object Emergency : TypedFailure

    /** A line before this one failed, so this one was not said out of order. */
    data object EarlierLineFailed : TypedFailure
}

sealed interface TypedStatus {
    data object Waiting : TypedStatus

    data object Speaking : TypedStatus

    /** All of it was played into the call. */
    data object Spoken : TypedStatus

    /** The user stopped it, or the assistant took the call. */
    data object Cancelled : TypedStatus

    data class Failed(val reason: TypedFailure) : TypedStatus
}

data class TypedLine(val id: LineId, val call: CallId, val text: String, val status: TypedStatus)

/** Why a line is not accepted. The text box is then disabled, or the line stays in it. */
sealed interface TypeRefusal {
    data object Blank : TypeRefusal

    data object TooLong : TypeRefusal

    data object CallNotConnected : TypeRefusal

    data object Emergency : TypeRefusal

    data object AssistantHasCall : TypeRefusal

    /** The feature is paused. */
    data class Paused(val reason: PauseReason) : TypeRefusal
}

sealed interface TypeResult {
    data class Queued(val id: LineId) : TypeResult

    data class Refused(val reason: TypeRefusal) : TypeResult
}

/** Whether typed words can be spoken into a call: switched on, proven, with a voice. */
fun interface TypingAbility {
    fun blocker(call: CallId): PauseReason?
}

/** The queue of typed lines. Run it on the main dispatcher and call it from the main thread. */
class TypeToSpeak(
    private val telecom: TelecomGateway,
    private val voice: Voice,
    private val injector: CallAudioInjector,
    private val recorder: RecordingController,
    private val transcripts: TranscriptRepository,
    private val emergency: EmergencyNumbers,
    private val ability: TypingAbility,
    private val assistantOwns: (CallId) -> Boolean,
    private val chosenVoice: () -> VoiceId?,
    private val ids: IdSource,
    private val time: TimeSource,
    private val scope: CoroutineScope,
    private val limit: Duration = AssistantLimits().speech,
) {
    private class Running(val id: LineId, val job: Job)

    private val all = MutableStateFlow<List<TypedLine>>(emptyList())
    private var running: Running? = null

    /** The last line started, which may still be stopping. */
    private var last: Job? = null

    private val speaking = SupervisorJob(scope.coroutineContext[Job])
    private val speech = CoroutineScope(scope.coroutineContext + speaking)

    /** Every typed line of the calls not yet forgotten, oldest first. */
    val lines: StateFlow<List<TypedLine>> = all.asStateFlow()

    init {
        scope.launch { telecom.calls.collect { checkCalls() } }
    }

    /** Why nothing can be typed to [call] now, or null when it can. */
    fun unavailable(call: CallId): TypeRefusal? {
        val calls = telecom.calls.value
        val target = calls.firstOrNull { it.id == call }
        return when {
            target == null || target.state != CallState.Active -> TypeRefusal.CallNotConnected
            calls.any { emergency.involves(it) } -> TypeRefusal.Emergency
            assistantOwns(call) -> TypeRefusal.AssistantHasCall
            else -> blocker(call)?.let { TypeRefusal.Paused(it) }
        }
    }

    private fun blocker(call: CallId): PauseReason? = try {
        ability.blocker(call)
    } catch (_: RuntimeException) {
        PauseReason.Unknown
    }

    /** Queues [text] to be said into [call]. */
    fun say(call: CallId, text: String): TypeResult {
        val wanted = text.trim()
        val refusal = when {
            wanted.isEmpty() -> TypeRefusal.Blank
            wanted.length > LONGEST_TYPED_LINE -> TypeRefusal.TooLong
            else -> unavailable(call)
        }
        if (refusal != null) return TypeResult.Refused(refusal)
        val line = TypedLine(LineId(ids.newId()), call, wanted, TypedStatus.Waiting)
        all.update { it + line }
        next()
        return TypeResult.Queued(line.id)
    }

    /** Stops one line, whether it waits or is being said. False when it is already done. */
    fun cancel(id: LineId): Boolean = end(TypedStatus.Cancelled) { it.id == id }

    /** Stops everything typed to [call]. */
    fun stop(call: CallId) {
        end(TypedStatus.Cancelled) { it.call == call }
    }

    /** Stops and removes everything typed to [call]. */
    fun forget(call: CallId) {
        stop(call)
        all.update { lines -> lines.filter { it.call != call } }
    }

    private val TypedLine.isPending get() = status == TypedStatus.Waiting || status == TypedStatus.Speaking

    /** Gives every pending line that [which] picks its final [status]. True if there was one. */
    private fun end(status: TypedStatus, which: (TypedLine) -> Boolean): Boolean {
        val ending = all.value.filter { it.isPending && which(it) }.map { it.id }.toSet()
        if (ending.isEmpty()) return false
        all.update { lines -> lines.map { if (it.id in ending) it.copy(status = status) else it } }
        val current = running
        if (current != null && current.id in ending) {
            running = null
            speaking.cancelChildren()
            current.job.cancel()
        }
        next()
        return true
    }

    private fun checkCalls() {
        val calls = telecom.calls.value
        val urgent = calls.any { emergency.involves(it) }
        for (call in all.value.filter { it.isPending }.map { it.call }.distinct()) {
            val state = calls.firstOrNull { it.id == call }?.state
            val status = when {
                state == null || state == CallState.Disconnected || state == CallState.Disconnecting ->
                    TypedStatus.Failed(TypedFailure.CallEnded)

                urgent -> TypedStatus.Failed(TypedFailure.Emergency)

                assistantOwns(call) -> TypedStatus.Cancelled

                state != CallState.Active -> TypedStatus.Failed(TypedFailure.CallNotConnected)

                else -> continue
            }
            end(status) { it.call == call }
        }
    }

    private fun next() {
        if (running != null) return
        val line = all.value.firstOrNull { it.status == TypedStatus.Waiting } ?: return
        val before = last
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // So that two lines never play at once.
            if (before != null) withTimeoutOrNull(limit.toMillis()) { before.join() }
            val status = try {
                speak(line)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TypedStatus.Failed(TypedFailure.PlaybackFailed)
            }
            currentCoroutineContext().ensureActive()
            settle(line, status)
        }
        running = Running(line.id, job)
        last = job
        all.update { lines -> lines.map { if (it.id == line.id) it.copy(status = TypedStatus.Speaking) else it } }
        job.start()
    }

    private fun settle(line: TypedLine, status: TypedStatus) {
        if (running?.id != line.id) return
        running = null
        all.update { lines ->
            val at = lines.indexOfFirst { it.id == line.id }
            lines.mapIndexed { index, other ->
                when {
                    index == at -> other.copy(status = status)

                    status is TypedStatus.Failed &&
                        index > at &&
                        other.call == line.call &&
                        other.status == TypedStatus.Waiting ->
                        other.copy(status = TypedStatus.Failed(TypedFailure.EarlierLineFailed))

                    else -> other
                }
            }
        }
        next()
    }

    private suspend fun speak(line: TypedLine): TypedStatus {
        unavailable(line.call)?.let { return refused(it) }
        val grant = (recorder.state(line.call).value as? RecordingState.Recording)?.grant
        val connected = telecom.calls.value.firstOrNull { it.id == line.call }?.connectedAt
        val at = connected?.let { Duration.between(it, time.now()) }?.coerceAtLeast(Duration.ZERO) ?: Duration.ZERO
        var problem: EngineProblem? = null
        val audio = voice.callAudio(line.text, chosenVoice()).catch {
            problem = (it as? EngineException)?.problem ?: EngineProblem.Failed
            throw it
        }
        val result = speech.playWithin(limit, injector, line.call, audio)
        currentCoroutineContext().ensureActive()
        val broke = problem
        return when {
            broke is EngineProblem.UnsupportedWords ->
                TypedStatus.Failed(TypedFailure.UnsupportedWords(broke.words))

            broke != null -> TypedStatus.Failed(TypedFailure.VoiceUnavailable)

            result == InjectResult.Played -> {
                if (grant != null) save(line, at, grant)
                TypedStatus.Spoken
            }

            result == InjectResult.Interrupted -> TypedStatus.Failed(TypedFailure.Interrupted)

            result == InjectResult.Unavailable -> TypedStatus.Failed(TypedFailure.Unavailable)

            result == null -> TypedStatus.Failed(TypedFailure.TimedOut)

            else -> TypedStatus.Failed(TypedFailure.PlaybackFailed)
        }
    }

    private fun refused(why: TypeRefusal): TypedStatus = when (why) {
        TypeRefusal.AssistantHasCall -> TypedStatus.Cancelled
        TypeRefusal.CallNotConnected -> TypedStatus.Failed(TypedFailure.CallNotConnected)
        TypeRefusal.Emergency -> TypedStatus.Failed(TypedFailure.Emergency)
        else -> TypedStatus.Failed(TypedFailure.Unavailable)
    }

    /** Adds what was said to the transcript, if the call was being recorded all along. */
    private suspend fun save(line: TypedLine, at: Duration, grant: RecordingGrant) {
        // A permission for captions keeps nothing.
        if (!grant.isActive || !grant.keeps) return
        try {
            withTimeoutOrNull(limit.toMillis()) {
                val written = TranscriptLine(line.id, at, Speaker.Me, line.text)
                transcripts.append(line.call, written, TranscriptProof.LiveCall(grant))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // The line was still spoken.
        }
    }
}
