/*
 * Take a Message, manual screening and automatic screening (BUILD-LIST B15 to B17). Type-to-speak
 * (B18) is TypeToSpeak.
 *
 * HOW THE APP CONNECTS IT
 *
 * 1. Make one SpeechTurns. Give NoticeRecordingController `turns.taking(injector)` and an
 *    AssistantNoticeAudio, AssistantPorts `turns.taking(injector)`, and TypeToSpeak
 *    `turns.taking(typedInjector)`. Both assistant objects share one CallOpenings.
 * 2. Run CallAssistant and TypeToSpeak on Dispatchers.Main.immediate, in a scope with a
 *    SupervisorJob that lives as long as the process, and call them only from the main thread. Hold
 *    a foreground service while `owns` is true for some call.
 * 3. Recorder: keep calling RecordingController.update and end for every call, the assistant's
 *    included. While `owns(call)`, never call start, stop or toggle for it, and run neither the
 *    call recorder nor live transcription on it: the assistant has the one capture. Check `owns`
 *    before the first start of a call. The assistant stops its recording when it leaves a call;
 *    after a takeover the app may record again by its own rules, with a new notice.
 * 4. New ringing call: run the rules, then `incoming`. ScreenNow and TakeMessageNow mean the
 *    assistant has the call, so do not ring. Any other answer means ring as usual; the assistant
 *    takes a message by itself after AssistantLimits.missedAfter if that is switched on.
 * 5. Buttons: Screen = `screen`. Take message = `takeMessage(.., Rule)`. Decline with Take a
 *    Message on declined calls = `takeMessage(.., Declined)`, which rejects the call itself if no
 *    message can be taken. While `owns(call)`, every Answer, unmute and Hang up control (screen,
 *    notification, lock screen, headset) goes to `takeOver` or `hangUp`.
 * 6. Pages draw `state`. NotStarted(Paused) explains why; the call goes on ringing.
 * 7. Ports. CallOwnership: true only once the call is on disk as the assistant's, written off the
 *    main thread; otherwise the call is not answered and goes on ringing. AssistantAbilities: the feature switch, proven speech into and capture from this call,
 *    imported voice and live transcription models; anything unproven is a blocker. AssistantArchive:
 *    an encrypted VoiceMessage with `grant.consent`, unfinished until finished. AssistantHistory:
 *    the call log entry. UserAlert: quiet-answer hand-back where it works, otherwise our own
 *    ringtone and full-screen notification, until stopped or the call is gone. TranscriptRepository
 *    is the real one. `capture` is the caller-only capture.
 * 8. CallerFacts.possibleEmergencyCallback is true whenever an emergency number was called within
 *    the rules' callback window.
 */

package dev.smartdialer.domain.assistant

import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.rules.RuleDecision
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.isOver
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.RuleAction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The assistant. It has at most one call at a time. */
class CallAssistant(private val ports: AssistantPorts, private val scope: CoroutineScope) {
    private val shown = MutableStateFlow<AssistantState?>(null)
    private var current: AssistantSession? = null
    private val missed = HashMap<CallId, Job>()

    /** The call the assistant has or had last, or null before the first one. */
    val state: StateFlow<AssistantState?> = shown.asStateFlow()

    /** Whether the assistant has [call] now. */
    fun owns(call: CallId): Boolean = current?.let { it.call == call && !it.isOver } == true

    /**
     * A call started ringing and the rules have decided about it. Returns what the assistant is
     * doing: on [AutomaticChoice.Ring] and [AutomaticChoice.OfferScreening] the app rings.
     */
    fun incoming(call: CallId, caller: CallerFacts, decision: RuleDecision): AutomaticChoice {
        if (decision.action == RuleAction.Block) return AutomaticChoice.Ring
        val party = find(call)?.party ?: return AutomaticChoice.Ring
        val choice = automaticChoice(party, caller, decision, ports.screening.value.value)
        val refused = when (choice) {
            AutomaticChoice.ScreenNow -> screen(call, caller, automatic = true)
            AutomaticChoice.TakeMessageNow -> takeMessage(call, caller, MessageTrigger.Rule)
            AutomaticChoice.OfferScreening, AutomaticChoice.Ring -> null
        }
        watchForMissed(call, caller)
        return if (refused == null) choice else AutomaticChoice.Ring
    }

    /** Screens a ringing call. Null when the assistant has taken it on. */
    fun screen(call: CallId, caller: CallerFacts, automatic: Boolean = false): NotStartedReason? =
        start(call, caller, AssistantTask.Screen(automatic))

    /** Whether manual screening can be offered. Starting it checks these gates again. */
    fun canScreen(call: CallId, caller: CallerFacts): Boolean =
        current?.isOver != false && refusalFor(find(call), caller, AssistantTask.Screen(automatic = false)) == null

    /** Takes a message on a ringing call. Null when the assistant has taken it on. */
    fun takeMessage(call: CallId, caller: CallerFacts, trigger: MessageTrigger): NotStartedReason? =
        start(call, caller, AssistantTask.TakeMessage(trigger))

    /** Takes a message if [call] is still ringing after the limit and the user wants that. */
    fun watchForMissed(call: CallId, caller: CallerFacts) {
        if (call in missed) return
        val waiting = scope.launch(start = CoroutineStart.LAZY) {
            delay(ports.limits.missedAfter.toMillis())
            missed.remove(call)
            if (ports.takeMessage.value.value.onMissed && find(call)?.state == CallState.Ringing && !owns(call)) {
                takeMessage(call, caller, MessageTrigger.Missed)
            }
        }
        missed[call] = waiting
        waiting.start()
    }

    /** The user answers: the assistant stops at once. False when it does not have [call]. */
    fun takeOver(call: CallId): Boolean = session(call)?.takeOver() == true

    fun hangUp(call: CallId): Boolean = session(call)?.hangUp() == true

    /** Ends the call and remembers the caller as spam. */
    fun reportSpam(call: CallId): Boolean = session(call)?.reportSpam() == true

    /** A reply button. False when replies are not possible now. */
    fun reply(call: CallId, reply: Reply): Boolean = session(call)?.reply(reply) == true

    /** Custom typed TTS reply during screening. False when replies are not possible now or text is blank. */
    fun sayCustom(call: CallId, text: String): Boolean = session(call)?.sayCustom(text) == true

    private fun session(call: CallId) = current?.takeIf { it.call == call }

    private fun find(call: CallId): PhoneCall? = ports.telecom.calls.value.firstOrNull { it.id == call }

    private fun start(call: CallId, caller: CallerFacts, task: AssistantTask): NotStartedReason? {
        val declined = task == AssistantTask.TakeMessage(MessageTrigger.Declined)
        val running = current?.takeUnless { it.isOver }
        if (running != null) {
            // Declining a call the assistant is still preparing for replaces what it was going to do.
            val replaceable = declined && running.call == call && !running.answerSent && running.task != task
            if (!replaceable) {
                if (declined && running.call != call) reject(call)
                return NotStartedReason.Busy
            }
        }
        val target = find(call)
        val refusal = refusalFor(target, caller, task)
        if (refusal != null) {
            if (declined) reject(call)
            if (running == null) {
                val mode = if (task is AssistantTask.Screen) {
                    AssistantMode.Screening
                } else {
                    AssistantMode.TakingMessage
                }
                val over = AssistantPhase.Over(AssistantOutcome.NotStarted(refusal))
                shown.value = AssistantState(call, task, mode, over)
            }
            return refusal
        }
        // Only now: replacing it earlier would reject the call it was preparing for.
        running?.replaced()
        val party = target?.party ?: Party.Hidden
        val session = AssistantSession(ports, call, party, caller, task, scope, shown)
        current = session
        session.start()
        return null
    }

    private fun reject(call: CallId) {
        if (find(call)?.state == CallState.Ringing) ports.telecom.send(call, CallAction.Reject)
    }

    private fun refusalFor(target: PhoneCall?, caller: CallerFacts, task: AssistantTask): NotStartedReason? {
        if (target == null ||
            target.direction != CallDirection.Incoming ||
            target.state != CallState.Ringing ||
            target.isConference ||
            target.parent != null
        ) {
            return NotStartedReason.NotRingingIncoming
        }
        val calls = ports.telecom.calls.value
        if (caller.possibleEmergencyCallback || calls.any { ports.emergency.involves(it) }) {
            return NotStartedReason.Emergency
        }
        if (calls.any { it.id != target.id && it.state != CallState.Ringing && !it.state.isOver }) {
            return NotStartedReason.Busy
        }
        if (task == AssistantTask.Screen(automatic = true) &&
            !mayBeScreenedAutomatically(target.party, caller.contact)
        ) {
            return NotStartedReason.Contact
        }
        // Never means not by hand either; Ring only stops the assistant acting by itself.
        val screeningAsked = task as? AssistantTask.Screen
        if (screeningAsked != null) {
            val choice = caller.screening
            val refused = choice == PersonScreening.Never ||
                (screeningAsked.automatic && choice == PersonScreening.Ring)
            if (refused) return NotStartedReason.NeverScreened
        }
        val mode = if (task is AssistantTask.Screen) AssistantMode.Screening else AssistantMode.TakingMessage
        val blocker = try {
            ports.abilities.blocker(target.id, mode)
        } catch (_: RuntimeException) {
            PauseReason.Unknown
        }
        return blocker?.let { NotStartedReason.Paused(it) }
    }
}
