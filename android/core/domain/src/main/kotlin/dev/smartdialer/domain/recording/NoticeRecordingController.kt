package dev.smartdialer.domain.recording

import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

/** Less sound than this cannot hold the notice. */
internal val SHORTEST_NOTICE: Duration = Duration.ofSeconds(1)

/** The only implementation of [RecordingGrant]. Private to this file. */
private class IssuedGrant(
    override val call: CallId,
    override val consent: ConsentRecord,
    override val keeps: Boolean,
) : RecordingGrant {
    private val state = MutableStateFlow(true)
    override val active: StateFlow<Boolean> = state.asStateFlow()

    /** Held while something is being committed, so that a withdrawal waits for it. */
    private val gate = Any()
    private var withdrawn = false

    override fun commitWhileActive(commit: () -> Unit): Boolean = synchronized(gate) {
        if (withdrawn) {
            false
        } else {
            commit()
            true
        }
    }

    fun withdraw() {
        synchronized(gate) { withdrawn = true }
        // Outside the gate: what watches this may run at once.
        state.value = false
    }
}

/**
 * The recording state machine. The rules are always [LocationConsentPolicy]; they cannot be swapped,
 * so no caller can obtain a grant under looser ones.
 *
 * The notice runs in [scope]. [now] is the clock that call times are measured with.
 */
class NoticeRecordingController(
    private val injector: CallAudioInjector,
    private val noticeAudio: NoticeAudio,
    private val scope: CoroutineScope,
    private val now: () -> Instant,
) : RecordingController {
    private val policy: ConsentPolicy = LocationConsentPolicy()
    private val lock = Any()
    private val calls = HashMap<CallId, Session>()

    /** What a notice or a grant was given for. When it changes, both are void. */
    private data class Basis(
        // By number only, so that matching a number to a contact is no change. Counted, so that one
        // more withheld number (null) is still a change.
        val parties: Map<PhoneNumber?, Int>,
        val places: Set<PlaceId>,
        val sides: Set<ConsentSide>,
        val action: ConsentAction,
    )

    private class Attempt(val occasion: NoticeOccasion) {
        lateinit var job: Job
    }

    private class Session(val call: CallId) {
        val state = MutableStateFlow<RecordingState>(RecordingState.Idle)
        var conditions: CallConditions? = null

        /** Set while recording is asked for. */
        var wanted: NoticeOccasion? = null

        /** Whether what is asked for may keep what it hears. */
        var keeps = true
        var basis: Basis? = null
        var attempt: Attempt? = null
        var grant: IssuedGrant? = null
        val consents = mutableListOf<ConsentRecord>()
        var ended = false
    }

    private fun session(call: CallId) = calls.getOrPut(call) { Session(call) }

    override fun state(call: CallId): StateFlow<RecordingState> = synchronized(lock) {
        session(call).state.asStateFlow()
    }

    override fun update(call: CallId, conditions: CallConditions): Unit = synchronized(lock) {
        val session = session(call)
        if (session.ended) return
        session.conditions = conditions
        if (session.wanted != null) reconcile(session)
    }

    override fun start(call: CallId, occasion: NoticeOccasion, keeping: Boolean): Unit = synchronized(lock) {
        val session = session(call)
        if (session.ended) return
        val running = session.attempt != null || session.grant != null
        val sameKind = session.keeps == keeping
        if (running && sameKind && occasion == NoticeOccasion.Recording) return
        session.wanted = occasion
        session.keeps = keeping
        // A notice or grant of the other kind counts for nothing here.
        if (!sameKind) invalidate(session)
        if (!session.ended) reconcile(session)
    }

    override fun stop(call: CallId): Unit = synchronized(lock) {
        val session = session(call)
        if (session.ended) return
        session.wanted = null
        invalidate(session)
        if (!session.ended && session.wanted == null) session.state.value = RecordingState.Stopped
    }

    override fun end(call: CallId): Unit = synchronized(lock) {
        val session = session(call)
        if (session.ended) return
        session.ended = true
        session.wanted = null
        session.conditions = null
        invalidate(session)
        session.state.value = RecordingState.Ended(session.consents.toList())
    }

    /** Cancels any notice and withdraws any grant. */
    private fun invalidate(session: Session) {
        val attempt = session.attempt
        val grant = session.grant
        session.attempt = null
        session.grant = null
        session.basis = null
        // Cleared first: both calls below can run other code at once, which may come back here.
        grant?.withdraw()
        attempt?.job?.cancel()
    }

    /** Brings what is happening into line with what is wanted and what is now true. */
    private fun reconcile(session: Session) {
        val wanted = session.wanted ?: return
        val conditions = session.conditions
        if (conditions == null || conditions.phase != CallPhase.Connected || conditions.connectedAt == null) {
            invalidate(session)
            if (session.wanted != null && session.conditions === conditions) {
                session.state.value = RecordingState.Waiting
            }
            return
        }
        val decision = policy.evaluate(conditions.consent.copy(occasion = wanted))
        // Ephemeral live captions (keeps == false) save zero audio and zero text; only emergency
        // calls block them, and no spoken recording notice is required.
        val ephemeralCaptions = !session.keeps && !conditions.consent.emergency
        if (!ephemeralCaptions && decision.action == ConsentAction.Off) {
            session.wanted = null
            invalidate(session)
            if (!session.ended && session.wanted == null) session.state.value = RecordingState.Blocked(decision)
            return
        }
        val basis = basisOf(conditions, decision)
        val running = session.attempt != null || session.grant != null
        if (running && session.basis == basis) return
        invalidate(session)
        // Withdrawing can run code that stops, ends or updates this call; that call then decides.
        if (session.wanted != wanted || session.conditions !== conditions) return
        if (session.attempt != null || session.grant != null) return
        session.basis = basis
        // Checked again here: without a notice, every single side has to be one-party (unless
        // this is an ephemeral captions-only grant that keeps nothing).
        val silent = ephemeralCaptions || (
            decision.action == ConsentAction.Quiet &&
                decision.sides.isNotEmpty() &&
                decision.sides.all { it.rule == ConsentRule.One }
            )
        if (silent) {
            issue(session, ConsentRecord.NoNotice(elapsed(conditions.connectedAt), decision.sides), decision)
        } else {
            giveNotice(session, wanted, decision)
        }
    }

    private fun basisOf(conditions: CallConditions, decision: ConsentDecision) = Basis(
        parties = conditions.consent.others
            .groupingBy { (it.party as? Party.Known)?.number?.normalized() }
            .eachCount(),
        places = (conditions.consent.whereabouts as? Reading.Value)?.value?.places.orEmpty().map { it.id }.toSet(),
        sides = decision.sides.toSet(),
        action = decision.action,
    )

    private fun giveNotice(session: Session, occasion: NoticeOccasion, decision: ConsentDecision) {
        val attempt = Attempt(occasion)
        attempt.job = scope.launch(start = CoroutineStart.LAZY) {
            val heard = speak(session.call, occasion)
            noticeOver(session, attempt, heard)
        }
        session.attempt = attempt
        // Covers a notice that is cancelled from outside, or that never got to run.
        attempt.job.invokeOnCompletion { noticeOver(session, attempt, heard = false) }
        if (session.attempt !== attempt) return
        session.state.value = RecordingState.GivingNotice(decision)
        if (session.attempt === attempt) attempt.job.start()
    }

    /** True only when the whole notice was taken by the injector and played to its end. */
    private suspend fun speak(call: CallId, occasion: NoticeOccasion): Boolean = try {
        var length = Duration.ZERO
        var whole = false
        val audio = noticeAudio.audio(call, occasion, RECORDING_NOTICE)
            .onStart {
                length = Duration.ZERO
                whole = false
            }
            .onEach { length += it.duration }
            .onCompletion { failure -> whole = failure == null }
        val result = injector.play(call, audio)
        result == InjectResult.Played && whole && length >= SHORTEST_NOTICE
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun noticeOver(session: Session, attempt: Attempt, heard: Boolean): Unit = synchronized(lock) {
        // A cancelled or replaced notice counts for nothing, however it finished.
        if (session.attempt !== attempt) return
        session.attempt = null
        val conditions = session.conditions
        val connectedAt = conditions?.connectedAt
        if (!heard) {
            session.wanted = null
            session.basis = null
            session.state.value = RecordingState.NoticeFailed
            return
        }
        val wanted = session.wanted
        val decision = if (conditions != null && wanted != null) {
            policy.evaluate(conditions.consent.copy(occasion = wanted))
        } else {
            null
        }
        // Permission only if the call is still up and nothing the notice was given for has changed.
        if (conditions?.phase == CallPhase.Connected &&
            connectedAt != null &&
            decision?.action == ConsentAction.Announce &&
            basisOf(conditions, decision) == session.basis
        ) {
            val record = ConsentRecord.NoticeGiven(elapsed(connectedAt), attempt.occasion, decision.sides)
            issue(session, record, decision)
        } else {
            session.basis = null
            reconcile(session)
        }
    }

    private fun issue(session: Session, record: ConsentRecord, decision: ConsentDecision) {
        val grant = IssuedGrant(session.call, record, session.keeps)
        session.grant = grant
        if (grant.keeps) session.consents += record
        session.state.value = RecordingState.Recording(grant, decision)
    }

    private fun elapsed(since: Instant): Duration = Duration.between(since, now()).coerceAtLeast(Duration.ZERO)
}
