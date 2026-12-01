package dev.smartdialer.feature.calls.recording

import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.domain.telecom.membersOf
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the recording rules need that the calls themselves do not say. */
data class RecordingFacts(
    val settings: RecordingRuleSettings,
    /** The saved places the user is at. */
    val here: List<Place>,
    /**
     * The region the user set for each number, null where none. A number that is missing has not
     * been looked up yet, and its call waits.
     */
    val regions: Map<PhoneNumber, RegionCode?>,
    /** True only where speech is known to reach the other person. */
    val canSpeakNotice: Boolean,
)

/**
 * Keeps [controller] told about the [calls] and asks it to record each call that connects. It
 * decides nothing about consent itself.
 *
 * A call is started once: after the user stops it, only the Record button asks again. Use it from
 * the main thread.
 */
class ControlledRecorder(
    private val controller: RecordingController,
    private val calls: StateFlow<List<PhoneCall>>,
    private val facts: StateFlow<RecordingFacts?>,
    private val scope: CoroutineScope,
) : CallRecorder {
    private class Tracked {
        var conditions: CallConditions? = null
        var occasion: NoticeOccasion = NoticeOccasion.Recording
        var started = false
        var stopped = false
        var recorded = false
    }

    private val tracked = HashMap<CallId, Tracked>()
    private val shown = MutableStateFlow<Map<CallId, RecordingUi>>(emptyMap())

    override val absent: RecordingUi = RecordingUi.Off
    override val states: StateFlow<Map<CallId, RecordingUi>> = shown.asStateFlow()

    init {
        combine(calls, facts) { _, _ -> }.onEach { refresh() }.launchIn(scope)
    }

    override fun toggle(call: CallId) {
        val state = tracked[call] ?: return
        if (shown.value[call]?.isRunning == true) {
            state.stopped = true
            controller.stop(call)
        } else {
            state.stopped = false
            state.started = true
            controller.start(call, state.occasion)
        }
    }

    override fun assist(call: CallId, occasion: NoticeOccasion) {
        val state = track(call)
        state.occasion = occasion
        if (state.started && !state.stopped) controller.start(call, occasion)
    }

    override fun wasRecorded(call: CallId): Boolean {
        val ended = controller.state(call).value as? RecordingState.Ended
        return ended?.recorded ?: (tracked[call]?.recorded == true)
    }

    override fun refresh() {
        val all = calls.value
        val present = all.map { it.id }.toSet()
        tracked.keys.filterNot { it in present }.forEach(controller::end)
        val known = facts.value ?: return
        val standing = separateCalls(all).map { it.id }.toSet()
        for (call in all) {
            if (call.id in standing) {
                report(call, all, known)
            } else {
                // A member of a conference is recorded, if at all, as part of the conference. It
                // may be split off again, so its session is held and not ended.
                val member = tracked[call.id]?.conditions ?: continue
                send(call.id, member.copy(phase = CallPhase.Held))
            }
        }
    }

    private fun report(call: PhoneCall, all: List<PhoneCall>, known: RecordingFacts) {
        val conditions = conditions(call, all, known) ?: return
        val state = track(call.id)
        val before = state.conditions
        send(call.id, conditions)
        val connected = conditions.phase == CallPhase.Connected && conditions.connectedAt != null
        if (!connected || state.stopped) return
        // A call that was refused is asked again only when what it was refused for has changed.
        val retry = controller.state(call.id).value is RecordingState.Blocked && before?.consent != conditions.consent
        if (!state.started || retry) {
            state.started = true
            controller.start(call.id, state.occasion)
        }
    }

    private fun send(call: CallId, conditions: CallConditions) {
        val state = tracked.getValue(call)
        if (state.conditions == conditions) return
        state.conditions = conditions
        controller.update(call, conditions)
    }

    private fun track(call: CallId): Tracked = tracked.getOrPut(call) {
        Tracked().also {
            // Undispatched, so the current state is shown before this returns.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                controller.state(call).collect { raw ->
                    if (raw is RecordingState.Recording) tracked[call]?.recorded = true
                    val ui = recordingUi(raw, tracked[call]?.recorded == true)
                    shown.update { map -> map + (call to ui) }
                }
            }
        }
    }

    /** The facts of [call], or null while one of its numbers has not been looked up. */
    private fun conditions(call: PhoneCall, all: List<PhoneCall>, known: RecordingFacts): CallConditions? {
        val parties = if (call.isConference) membersOf(call, all).map { it.party } else listOf(call.party)
        val others = parties.map { party ->
            val number = (party as? Party.Known)?.number
            if (number != null && number !in known.regions) return null
            RemoteParty(party, Reading.Value(number?.let(known.regions::get)))
        }
        val phase = when (call.state) {
            CallState.Active -> CallPhase.Connected
            CallState.Holding -> CallPhase.Held
            else -> CallPhase.Connecting
        }
        return CallConditions(
            phase,
            call.connectedAt,
            ConsentInput(
                others = others,
                whereabouts = Reading.Value(Whereabouts(known.here)),
                settings = Reading.Value(known.settings),
                emergency = call.emergencyCallback,
                canSpeakNotice = known.canSpeakNotice,
            ),
        )
    }
}
