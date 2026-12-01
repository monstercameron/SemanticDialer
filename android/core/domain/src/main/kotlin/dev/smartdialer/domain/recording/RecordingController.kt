package dev.smartdialer.domain.recording

import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import kotlinx.coroutines.flow.StateFlow
import java.time.Instant

/**
 * Permission to record one call. Only the recording controller in this package makes one: the
 * interface is sealed and its implementation is private. It exists only after the notice finished
 * with the call still up, or, with no notice, where every side is one-party.
 *
 * It is withdrawn, for good, when recording is stopped, the call is held or ends, or who is on the
 * call or where they are changes.
 */
sealed interface RecordingGrant {
    val call: CallId

    /** Why recording was allowed. It never says that anyone agreed. */
    val consent: ConsentRecord

    /**
     * False for a permission asked only to hear the call, as for live captions. The rules and the
     * notice are the same, and nothing heard under it may be saved, the [consent] record included.
     */
    val keeps: Boolean

    /** False once withdrawn. Nothing may be captured or kept after that. */
    val active: StateFlow<Boolean>

    val isActive: Boolean get() = active.value

    /**
     * Runs [commit], the step that makes something saved under this permission durable, only while
     * the permission stands. A withdrawal asked for meanwhile, from another thread, takes effect
     * once [commit] has returned, so nothing becomes durable after a withdrawal. False, without
     * running it, once withdrawn. [commit] must be short and must not call the controller.
     */
    fun commitWhileActive(commit: () -> Unit): Boolean
}

/** Where a call stands, as far as recording cares. An ended call is reported with [RecordingController.end]. */
enum class CallPhase {
    /** Ringing or dialing. */
    Connecting,

    /** Both sides can hear, including while the assistant has the call. */
    Connected,
    Held,
}

/** The facts about a call that recording depends on. */
data class CallConditions(
    val phase: CallPhase,
    /** When the call connected. Without it nothing is recorded. */
    val connectedAt: Instant?,
    val consent: ConsentInput,
)

/** What recording is doing on a call. */
sealed interface RecordingState {
    /** Nobody has asked to record. */
    data object Idle : RecordingState

    /** Asked for, and waiting for the call to be connected. */
    data object Waiting : RecordingState

    /** The notice is being spoken. Nothing is recorded. */
    data class GivingNotice(val decision: ConsentDecision) : RecordingState

    data class Recording(val grant: RecordingGrant, val decision: ConsentDecision) : RecordingState

    /** The rules do not allow it. It takes another start to try again. */
    data class Blocked(val decision: ConsentDecision) : RecordingState

    /** The notice did not play to its end. Nothing was recorded for it. */
    data object NoticeFailed : RecordingState

    /** The user stopped it, which cancels a notice in progress. */
    data object Stopped : RecordingState

    /** The call is over. [consent] has one entry for each time recording was allowed to start and keep. */
    data class Ended(val consent: List<ConsentRecord>) : RecordingState {
        val recorded: Boolean get() = consent.isNotEmpty()
    }
}

/** Decides, for each call, when recording may happen. It can be called from any thread. */
interface RecordingController {
    fun state(call: CallId): StateFlow<RecordingState>

    /**
     * Reports the current facts. Call it for every change of the call, its participants, the user's
     * place, the settings or what the phone can do.
     */
    fun update(call: CallId, conditions: CallConditions)

    /**
     * Asks for recording, by hand, by a rule or for the assistant. A notice already being spoken
     * and a recording already running are left alone, unless the assistant takes over a recording
     * that was made without a notice.
     *
     * With [keeping] false the permission asked for only hears the call
     * ([RecordingGrant.keeps]). One kind of permission is never turned into the other: asking for the
     * other kind ends what is running, and begins again with its own notice.
     */
    fun start(call: CallId, occasion: NoticeOccasion = NoticeOccasion.Recording, keeping: Boolean = true)

    /** Stops recording, or cancels the notice. Starting again begins with a new notice. */
    fun stop(call: CallId)

    /** The call is over. Nothing more happens for this id. */
    fun end(call: CallId)
}
