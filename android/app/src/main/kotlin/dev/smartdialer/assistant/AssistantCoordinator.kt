// Between the phone and the assistant: it starts the assistant on ringing calls as the user's rules
// and message settings say, passes the buttons to it, and keeps the app's own ringing, the
// foreground service and recording in step with it. It decides nothing about consent.
//
// Whatever goes wrong here, a call is left ringing or comes back to the user.

package dev.smartdialer.assistant

import android.util.Log
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantPhase
import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.AssistantTask
import dev.smartdialer.domain.assistant.CallAssistant
import dev.smartdialer.domain.assistant.CallerFacts
import dev.smartdialer.domain.assistant.MessageTrigger
import dev.smartdialer.domain.assistant.NotStartedReason
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.RingReason
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypeResult
import dev.smartdialer.domain.assistant.TypeToSpeak
import dev.smartdialer.domain.assistant.TypedLine
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.speech.ScreeningReplyRanker
import dev.smartdialer.feature.calls.assistant.LiveAssistant
import dev.smartdialer.model.CallAudio
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.LineId
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.models.KeepAlive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.time.Duration

private const val TAG = "SmartDialerAssistant"

/** The longest the app's ringing waits to hear whether the assistant takes a call. */
internal val RING_HOLD: Duration = Duration.ofSeconds(2)

/** The longest it stays quiet while the assistant has a call that still rings. */
internal val RING_HOLD_TAKEN: Duration = Duration.ofSeconds(18)

/** How long the rules may take about a new call before it is left alone. */
internal val JUDGE_LIMIT: Duration = Duration.ofSeconds(8)

/** How long a pressed button waits for what must be known about the caller. */
internal val ASK_LIMIT: Duration = Duration.ofSeconds(3)

/** What is known about a ringing caller, and what the rules say. */
internal data class Judgement(val caller: CallerFacts, val decision: RuleDecision)

/** Asks the rules and the phone about a ringing call. */
internal fun interface CallLookup {
    /** Null when it cannot be told. */
    suspend fun judge(call: PhoneCall): Judgement?
}

/** The two ends of the Screen action on a ringing notification. */
internal interface NotificationScreening {
    fun offersScreening(call: CallId): Boolean

    fun screenFromNotification(call: CallId)
}

/** What the coordinator works with. */
internal class AssistantWorld(
    val calls: StateFlow<List<PhoneCall>>,
    val audio: StateFlow<CallAudio>,
    val lookup: CallLookup,
    /** An emergency call, or one that may be a call back after one. In doubt, true. */
    val emergency: (PhoneCall) -> Boolean,
    val feature: (FeatureId) -> CapabilityState,
    val takeMessage: () -> TakeMessageSettings,
    /** Held while the assistant has a call. */
    val keepAlive: KeepAlive,
    /** Which calls the app's own ringing should leave out may have changed. */
    val ringingChanged: () -> Unit,
    /** Which call the assistant has may have changed. */
    val ownershipChanged: () -> Unit,
    val screeningAllowed: (CallId) -> Boolean,
)

/** Make it and call it on the main thread, with a [scope] on that thread. [start] once. */
internal class AssistantCoordinator(
    private val assistant: CallAssistant,
    private val typing: TypeToSpeak,
    private val world: AssistantWorld,
    private val scope: CoroutineScope,
    /** Told of failures; it is given nothing about anyone. */
    private val log: (String) -> Unit = { Log.w(TAG, it) },
    /** Live Jev-Style-2B ranker for screening follow-up pills (coexists with live STT). */
    private val replyRanker: (() -> ScreeningReplyRanker)? = null,
) : LiveAssistant,
    AssistantControls,
    NotificationScreening {
    /** The calls seen to exist. */
    private val known = HashSet<CallId>()

    /** The calls that have been seen ringing. */
    private val arrived = HashSet<CallId>()
    private val facts = HashMap<CallId, Judgement>()
    private val judging = HashMap<CallId, Job>()
    private val asking = HashSet<CallId>()

    /** Ringing calls that are quiet until it is known whether the assistant takes them. */
    private val deciding = HashSet<CallId>()
    private var owned: CallId? = null
    private var overdue: CallId? = null
    private var watchdog: Job? = null
    private var rankingJob: Job? = null
    private var lastRankedText: String = ""
    private var started = false

    private val _suggestedReplies = MutableStateFlow<List<Reply>>(Reply.entries)
    private val _liveSpamHint = MutableStateFlow(false)

    override val state: StateFlow<AssistantState?> get() = assistant.state
    override val typed: StateFlow<List<TypedLine>> get() = typing.lines
    override val suggestedReplies: StateFlow<List<Reply>> = _suggestedReplies.asStateFlow()
    override val liveSpamHint: StateFlow<Boolean> = _liveSpamHint.asStateFlow()

    fun start() {
        if (started) return
        started = true
        scope.launch {
            assistant.state.collect { now ->
                quietly { ownership() }
                updateReplyRanking(now)
            }
        }
        scope.launch { world.calls.collect { calls -> quietly { follow(calls) } } }
        scope.launch {
            var muted = world.audio.value.muted
            world.audio.map { it.muted }.collect { now ->
                val turnedOn = muted && !now
                muted = now
                if (turnedOn) {
                    scope.launch {
                        // The audio of a call that is going is heard of before the call itself.
                        yield()
                        if (!world.audio.value.muted) quietly { onUnmute() }
                    }
                }
            }
        }
    }

    fun owns(call: CallId): Boolean = assistant.owns(call)

    /** Whether the assistant keeps the microphone off: it has a call that it has not left to the user. */
    fun holdsMicrophone(): Boolean {
        val now = assistant.state.value ?: return false
        return assistant.owns(now.call) && now.phase != AssistantPhase.RingingUser(RingReason.Emergency)
    }

    /** Whether the app's own ringing leaves [call] out for now. */
    fun holdsRinging(call: CallId): Boolean {
        val target = ringing(call) ?: return false
        if (target.emergencyUndecided || isEmergency(target)) return false
        return call in deciding || (assistant.owns(call) && call != overdue)
    }

    // ---- The calls ------------------------------------------------------------------------------

    private fun updateReplyRanking(now: AssistantState?) {
        val ranker = replyRanker?.invoke() ?: return
        if (now == null || now.isOver || now.mode != AssistantMode.Screening) {
            rankingJob?.cancel()
            rankingJob = null
            lastRankedText = ""
            _suggestedReplies.value = Reply.entries
            _liveSpamHint.value = false
            return
        }
        val callerText = now.lines
            .filter { it.speaker == Speaker.Them }
            .joinToString("\n") { it.text.trim() }
            .trim()
        if (callerText.isEmpty() || callerText == lastRankedText) return
        if (!ranker.isInstalled()) return
        lastRankedText = callerText
        rankingJob?.cancel()
        rankingJob = scope.launch {
            delay(650L)
            try {
                val ranked = ranker.rankReplies(callerText)
                if (assistant.state.value?.call == now.call && assistant.state.value?.isOver == false) {
                    _suggestedReplies.value = ranked.ordered
                    _liveSpamHint.value = ranked.likelySpam
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep default/previous reply pills if live ranking fails.
            }
        }
    }

    private fun ringing(id: CallId): PhoneCall? = world.calls.value.firstOrNull {
        it.id == id &&
            it.state == CallState.Ringing &&
            it.direction == CallDirection.Incoming &&
            !it.isConference &&
            it.parent == null
    }

    private fun isEmergency(call: PhoneCall): Boolean = try {
        world.emergency(call)
    } catch (_: RuntimeException) {
        true
    }

    private fun follow(calls: List<PhoneCall>) {
        val present = calls.map { it.id }.toSet()
        (known - present).forEach { gone ->
            judging.remove(gone)?.cancel()
            facts.remove(gone)
            release(gone)
            typing.forget(gone)
        }
        known.retainAll(present)
        arrived.retainAll(present)
        for (call in calls) {
            known.add(call.id)
            if (call.id in deciding && call.state != CallState.Ringing) release(call.id)
            // Start only after clearance, which can come later when Telecom supplies the account.
            if (call.emergencyUndecided || ringing(call.id) == null || isEmergency(call)) continue
            if (arrived.add(call.id)) arrive(call)
        }
    }

    /** A call has started ringing. An emergency call or callback is never touched. */
    private fun arrive(call: PhoneCall) {
        if (isEmergency(call)) return
        val id = call.id
        if (mayAct()) {
            deciding.add(id)
            world.ringingChanged()
            scope.launch {
                delay(RING_HOLD.toMillis())
                release(id)
            }
        }
        judging[id] = scope.launch {
            try {
                // Heard of in the middle of the call service adding the call, which goes first.
                yield()
                val judged = judge(call, JUDGE_LIMIT) ?: return@launch
                val now = ringing(id) ?: return@launch
                if (isEmergency(now)) return@launch
                facts[id] = judged
                if (!assistant.owns(id)) assistant.incoming(id, allowed(judged.caller), allowed(judged.decision))
                if (id !in deciding) world.ringingChanged()
            } finally {
                release(id)
            }
        }
    }

    private fun mayAct(): Boolean {
        if (assistant.state.value?.isOver == false) return false
        val state = world.feature(FeatureId.TakeMessage)
        // Not yet checked, as in a process the call has only just started, may still turn out well.
        return state == CapabilityState.Available ||
            (state as? CapabilityState.Paused)?.reason == dev.smartdialer.domain.capability.PauseReason.Unknown
    }

    private fun release(call: CallId) {
        if (deciding.remove(call)) world.ringingChanged()
    }

    /** [caller] without the wish for automatic screening where that cannot be used. */
    private fun allowed(caller: CallerFacts): CallerFacts = if (caller.screening == PersonScreening.Automatic &&
        world.feature(FeatureId.AutoScreening) != CapabilityState.Available
    ) {
        caller.copy(screening = null)
    } else {
        caller
    }

    /** [decision] without automatic screening where that cannot be used: the phone then rings. */
    private fun allowed(decision: RuleDecision): RuleDecision = if (decision.action == RuleAction.Screen &&
        world.feature(FeatureId.AutoScreening) != CapabilityState.Available
    ) {
        decision.copy(
            action = RuleAction.Allow,
            reason = dev.smartdialer.domain.rules.RuleReason.ContactsUnavailable,
        )
    } else {
        decision
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun judge(call: PhoneCall, limit: Duration): Judgement? = try {
        withTimeoutOrNull(limit.toMillis()) { world.lookup.judge(call) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        log("A caller could not be looked up: ${e.javaClass.simpleName}")
        null
    }

    private fun ownership() {
        val state = assistant.state.value
        val now = state?.takeUnless { it.isOver }?.call
        if (now == owned) return
        val before = owned
        owned = now
        watchdog?.cancel()
        overdue = null
        if (before == null) quietly { world.keepAlive.begin() }
        if (now == null) quietly { world.keepAlive.end() }
        if (now != null) {
            watchdog = scope.launch {
                delay(RING_HOLD_TAKEN.toMillis())
                if (ringing(now) != null) {
                    overdue = now
                    world.ringingChanged()
                }
            }
        }
        quietly { world.ownershipChanged() }
        quietly { world.ringingChanged() }
    }

    // ---- The call controls ----------------------------------------------------------------------

    override fun onAnswer(call: CallId): Boolean = assistant.owns(call) && assistant.takeOver(call)

    override fun onHangUp(call: CallId): Boolean = assistant.owns(call) && assistant.hangUp(call)

    override fun onDecline(call: CallId): Boolean {
        val target = ringing(call) ?: return onHangUp(call)
        val declining = assistant.state.value?.task == AssistantTask.TakeMessage(MessageTrigger.Declined)
        if (assistant.owns(call)) {
            // Declining again, or where no message is to be taken, ends the call.
            if (declining || !takesDeclined(target)) return assistant.hangUp(call)
        } else if (!takesDeclined(target)) {
            return false
        }
        val caller = facts[call]?.caller ?: return false
        val refused = assistant.takeMessage(call, caller, MessageTrigger.Declined)
        if (refused == NotStartedReason.Busy && assistant.owns(call)) return assistant.hangUp(call)
        // The assistant declines a call it cannot take. Should it still ring unowned, the phone is asked.
        return assistant.owns(call) || ringing(call) == null
    }

    private fun takesDeclined(call: PhoneCall): Boolean {
        val caller = facts[call.id]?.caller ?: return false
        return world.takeMessage().onDeclined &&
            world.feature(FeatureId.TakeMessage) == CapabilityState.Available &&
            !caller.possibleEmergencyCallback &&
            !isEmergency(call)
    }

    override fun onUnmute(): Boolean {
        val now = assistant.state.value ?: return false
        if (!holdsMicrophone()) return false
        // While the call is being answered the microphone has only just been asked to go off.
        if (now.phase == AssistantPhase.Preparing || now.phase == AssistantPhase.Answering) return false
        val call = world.calls.value.firstOrNull { it.id == now.call } ?: return false
        if (call.state != CallState.Active || isEmergency(call)) return false
        return assistant.takeOver(now.call)
    }

    // ---- What the call screens ask --------------------------------------------------------------

    override fun offersScreening(call: CallId): Boolean = facts[call]?.let { offersScreening(call, it) } == true

    private fun offersScreening(call: CallId, judged: Judgement): Boolean = ringing(call) != null &&
        world.calls.value.none { it.emergencyUndecided || isEmergency(it) } &&
        judged.decision.action != RuleAction.Block &&
        world.feature(FeatureId.ManualScreening) == CapabilityState.Available &&
        world.screeningAllowed(call) &&
        assistant.canScreen(call, judged.caller)

    /** A notification can outlive its eligibility, so check again before taking the call. */
    override fun screenFromNotification(call: CallId) {
        if (!asking.add(call)) return
        scope.launch {
            try {
                if (!offersScreening(call)) return@launch
                val target = ringing(call) ?: return@launch
                val judged = judge(target, ASK_LIMIT)
                if (ringing(call) == null) return@launch
                if (judged == null) {
                    facts.remove(call)
                } else {
                    facts[call] = judged
                    if (offersScreening(call, judged)) assistant.screen(call, judged.caller)
                }
            } finally {
                asking.remove(call)
                world.ringingChanged()
            }
        }
    }

    override fun screen(call: CallId) = ask(call) { assistant.screen(call, it) }

    override fun takeMessage(call: CallId) = ask(call) { assistant.takeMessage(call, it, MessageTrigger.Rule) }

    /** A pressed button. What is not known about the caller counts as a possible emergency callback. */
    private fun ask(call: CallId, act: (CallerFacts) -> Unit) {
        if (!asking.add(call)) return
        scope.launch {
            try {
                var caller = facts[call]?.caller
                val target = ringing(call)
                if (caller == null && target != null) {
                    caller = judge(target, ASK_LIMIT)?.also { facts[call] = it }?.caller
                }
                val now = ringing(call)
                val unsure = caller == null || (now != null && isEmergency(now))
                val known = caller ?: CallerFacts()
                quietly { act(if (unsure) known.copy(possibleEmergencyCallback = true) else known) }
            } finally {
                asking.remove(call)
            }
        }
    }

    override fun answer(call: CallId) {
        assistant.takeOver(call)
    }

    override fun hangUp(call: CallId) {
        assistant.hangUp(call)
    }

    override fun reportSpam(call: CallId) {
        assistant.reportSpam(call)
    }

    override fun reply(call: CallId, reply: Reply) {
        assistant.reply(call, reply)
    }

    override fun sayCustom(call: CallId, text: String): Boolean = assistant.sayCustom(call, text)

    override fun typingRefusal(call: CallId): TypeRefusal? = typing.unavailable(call)

    override fun type(call: CallId, text: String): TypeResult = typing.say(call, text)

    override fun cancelTyped(line: LineId) {
        typing.cancel(line)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun quietly(action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            log("The assistant's wiring failed: ${e.javaClass.simpleName}")
        }
    }
}
