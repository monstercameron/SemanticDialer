// Recording on real calls. It tells the recording controller what is true about each call, asks it
// to record where the user's choices or the Record button say so, and captures sound only while the
// controller's grant lasts. It decides nothing about consent: that is the controller's.

package dev.smartdialer.recording

import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.callTag
import dev.smartdialer.domain.location.located
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.domain.telecom.membersOf
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.feature.calls.recording.CallRecorder
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.record.RecordingResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import kotlin.coroutines.CoroutineContext

/** What the app knows about the world that recording asks for. */
internal interface RecordingWorld {
    /** The saved choices, or null until they have been read. */
    val saved: StateFlow<SavedFacts?>
    val phone: StateFlow<PhoneAudioFacts>

    /** [phone] as it is this moment, which the flow may be about to say. */
    val phoneNow: PhoneAudioFacts get() = phone.value

    /** The call audio test is using a call. */
    val testing: StateFlow<Boolean>

    suspend fun party(number: PhoneNumber): PartyFacts

    suspend fun locate(places: Reading<List<Place>>): PlaceFinding
}

/** Saves the sound of a call for as long as the grant lasts. */
internal fun interface GrantRecorder {
    /** [tap] is given the sound as it is captured. [call] is what to save about the call. */
    suspend fun record(grant: RecordingGrant, call: SavedCall, tap: (CallAudioChunk) -> Unit): RecordingResult
}

/** Whoever follows the sound of a recording as it happens, for the live transcript. */
internal interface RecordingListener {
    /** A grant is about to be captured. The result takes its sound, on any thread. */
    fun begin(grant: RecordingGrant, connectedAt: java.time.Instant, save: Boolean): (CallAudioChunk) -> Unit

    /** Capturing for the grant is over. */
    fun end(grant: RecordingGrant)

    /** The call is gone. */
    fun forget(call: CallId)
}

/** How long a finding of the user's position is used for a new recording, and refreshed during one. */
private val PLACE_AGE: Duration = Duration.ofMinutes(2)

/** How long the position may take before the rules go on without it, which only makes them stricter. */
private const val LOCATE_MILLIS = 12_000L

/** How long a capture that ended on its own account waits to hear that the call or grant ended. */
private const val END_GRACE_MILLIS = 2_000L

/**
 * The [CallRecorder] of real calls. Every function is for the main thread, which [scope] runs on;
 * capturing runs on [work].
 */
internal class LiveRecording(
    private val calls: StateFlow<List<PhoneCall>>,
    private val audio: StateFlow<List<AudioCall>>,
    private val controller: RecordingController,
    private val world: RecordingWorld,
    private val recorder: GrantRecorder,
    private val listener: RecordingListener,
    /** Held while call audio is in use. */
    private val inUse: KeepAlive,
    /** A call that was recorded is over, after its recordings have been saved. */
    private val recordedCallOver: suspend (CallId, Duration) -> Unit,
    private val scope: CoroutineScope,
    private val work: CoroutineContext,
    private val time: TimeSource,
    /**
     * Whether the assistant has the call. Its facts are still reported, but it asks for recording,
     * and captures the sound, itself. Call [refresh] when this changes.
     */
    private val assistantHas: (CallId) -> Boolean = { false },
) : CallRecorder {
    private class Tracked(val id: CallId) {
        var call: PhoneCall? = null
        var conditions: CallConditions? = null

        /** Recording was asked for on this connection, by a choice of the user's. */
        var started = false
        var stoppedByUser = false

        /** The Record button was pressed and the facts are not all in yet. */
        var asked = false
        var recorded = false
        var assistantHad = false
        var emergency = false
        var pause: RecordingPause? = null
        var cutShort: RecordingPause? = null
        var grant: RecordingGrant? = null
        var watching: Job? = null
        var capturing: Job? = null
    }

    private val tracked = LinkedHashMap<CallId, Tracked>()
    private val everRecorded = LinkedHashSet<CallId>()
    private val busy = HashSet<CallId>()
    private val shown = MutableStateFlow<Map<CallId, RecordingUi>>(emptyMap())

    private val parties = HashMap<PhoneNumber, PartyFacts>()
    private val looking = HashSet<PhoneNumber>()
    private var factsOf: SavedFacts? = null

    private var finding: PlaceFinding? = null
    private var findingFor: Reading<List<Place>>? = null
    private var foundAt: Duration = Duration.ZERO
    private var locating: Job? = null
    private var locatingFor: Reading<List<Place>>? = null
    private var relocating: Job? = null

    override val absent: RecordingUi = RecordingUi.Off
    override val states: StateFlow<Map<CallId, RecordingUi>> = shown.asStateFlow()

    init {
        scope.launch {
            combine(calls, audio, world.saved, world.phone, world.testing) { _, _, _, _, _ -> }
                .collect { refresh() }
        }
    }

    override fun toggle(call: CallId) {
        val state = tracked[call] ?: return
        if (assistantHas(call)) return
        if (running(state)) {
            state.stoppedByUser = true
            state.asked = false
            controller.stop(call)
        } else {
            state.stoppedByUser = false
            state.cutShort = null
            state.asked = true
            refresh()
        }
        publish(state)
    }

    override fun assist(call: CallId, occasion: NoticeOccasion) {
        // Screening and taking a message are not enabled, so nothing asks for this yet.
    }

    override fun wasRecorded(call: CallId): Boolean = call in everRecorded

    override fun refresh() {
        val all = calls.value
        val present = all.map { it.id }.toSet()
        tracked.keys.filterNot { it in present }.forEach(::end)
        if (all.isEmpty()) {
            forgetFacts()
            return
        }
        val saved = world.saved.value
        if (saved != null) {
            lookUp(all, again = factsOf != null && factsOf != saved)
            factsOf = saved
            // An old position is not relied on: nothing new is decided until it is asked again.
            if (finding != null && time.elapsed() - foundAt > PLACE_AGE) finding = null
            if (finding == null || findingFor != saved.places) locate(saved.places)
        }
        val heard = audio.value
        val standing = separateCalls(all).map { it.id }.toSet()
        val emergency = heard.any { it.emergency } || all.any { it.emergencyCallback }
        for (call in all) {
            if (call.id in standing) {
                drive(track(call.id), call, all, heard, saved, emergency)
            } else {
                // A member of a conference is recorded, if at all, as part of the conference. It
                // may be split off again, so its session is held and not ended.
                val member = tracked[call.id] ?: continue
                member.conditions?.let { send(member, it.copy(phase = CallPhase.Held)) }
            }
        }
    }

    private fun drive(
        state: Tracked,
        call: PhoneCall,
        all: List<PhoneCall>,
        heard: List<AudioCall>,
        saved: SavedFacts?,
        emergency: Boolean,
    ) {
        state.call = call
        state.emergency = emergency
        val sound = heard.firstOrNull { it.id == call.id }
        val output = sound?.output
        val pause = if (emergency || saved == null || output == null) {
            null
        } else {
            recordingPause(saved, world.phoneNow, output, world.testing.value)
        }
        val assisted = assistantHas(call.id)
        if (assisted) {
            // What was asked before the assistant took the call no longer stands.
            state.asked = false
            state.started = false
            state.assistantHad = true
        }
        if (!assisted && pause != null && controllerRuns(state.id)) {
            // No notice is given and nothing is captured. It may start again once it can.
            state.started = false
            controller.stop(state.id)
        }
        state.pause = pause
        // Nothing is asked of a call until it is known whether it may be an emergency callback.
        if (call.emergencyUndecided) {
            publish(state)
            return
        }
        // A call that was used for the test is not recorded without being asked afterwards.
        if (pause == RecordingPause.Testing) state.stoppedByUser = true
        // Nothing is asked of a call until audio hears the same about it as the screen does.
        val behind = !emergency &&
            call.state != CallState.Disconnected &&
            (sound == null || sound.connected != (call.state == CallState.Active))
        val conditions = if (behind) null else conditions(call, all, saved, output, emergency)
        if (conditions == null) {
            publish(state)
            return
        }
        val before = state.conditions
        send(state, conditions)
        val connected = conditions.phase == CallPhase.Connected && conditions.connectedAt != null
        val over = call.state == CallState.Disconnecting || call.state == CallState.Disconnected
        if (emergency) {
            state.asked = false
        } else if (!assisted && pause == null && !over) {
            if (state.asked) {
                state.asked = false
                start(state)
            } else if (connected && !state.stoppedByUser && automatic(call, all, saved)) {
                // A call that was refused is asked again only when what it was refused for changed.
                val refused = controller.state(state.id).value is RecordingState.Blocked
                if (!state.started || (refused && before?.consent != conditions.consent)) start(state)
            }
        }
        publish(state)
    }

    private fun start(state: Tracked) {
        state.started = true
        controller.start(state.id, NoticeOccasion.Recording)
    }

    private fun send(state: Tracked, conditions: CallConditions) {
        if (state.conditions == conditions) return
        state.conditions = conditions
        controller.update(state.id, conditions)
    }

    private fun membersFor(call: PhoneCall, all: List<PhoneCall>): List<PhoneCall> =
        if (call.isConference) membersOf(call, all) else listOf(call)

    /** What is known of each of the others, or null while one of them is being looked up. */
    private fun others(call: PhoneCall, all: List<PhoneCall>): List<Pair<Party, PartyFacts>>? =
        membersFor(call, all).map { member ->
            when (val party = member.party) {
                is Party.Known -> party to (parties[party.number] ?: return null)
                Party.Hidden -> party to PartyFacts.Hidden
            }
        }

    private fun automatic(call: PhoneCall, all: List<PhoneCall>, saved: SavedFacts?): Boolean {
        val known = others(call, all) ?: return false
        return saved != null && recordsAutomatically(saved.settings, known.map { it.second })
    }

    /** The facts of [call], or null while something they need has not been found out. */
    private fun conditions(
        call: PhoneCall,
        all: List<PhoneCall>,
        saved: SavedFacts?,
        output: dev.smartdialer.platform.audio.CallOutput?,
        emergency: Boolean,
    ): CallConditions? {
        val phase = when (call.state) {
            CallState.Active -> CallPhase.Connected
            CallState.Holding, CallState.Disconnecting, CallState.Disconnected -> CallPhase.Held
            else -> CallPhase.Connecting
        }
        // Nothing has to be looked up to refuse an emergency call.
        if (emergency) {
            val input = ConsentInput(emptyList(), Reading.Unreadable, Reading.Unreadable, emergency = true)
            return CallConditions(phase, call.connectedAt, input)
        }
        if (saved == null) return null
        val known = others(call, all) ?: return null
        val place = finding?.takeIf { findingFor == saved.places } ?: return null
        val input = ConsentInput(
            others = known.map { (party, facts) -> RemoteParty(party, facts.region) },
            whereabouts = Reading.Value(Whereabouts()),
            settings = saved.rules,
            emergency = false,
            canSpeakNotice = output != null && output in world.phoneNow.speak,
        ).located(place.resolution, place.guess).withChosenPlace(saved.places, saved.chosen)
        return CallConditions(phase, call.connectedAt, input)
    }

    private fun lookUp(all: List<PhoneCall>, again: Boolean) {
        val numbers = all.mapNotNull { (it.party as? Party.Known)?.number }.toSet()
        for (number in numbers) {
            if ((number in parties && !again) || !looking.add(number)) continue
            scope.launch {
                val found = try {
                    world.party(number)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // A region that cannot be read stops recording.
                    PartyFacts(person = null, contact = false, name = null, region = Reading.Unreadable)
                }
                looking.remove(number)
                parties[number] = found
                refresh()
            }
        }
    }

    private fun locate(places: Reading<List<Place>>) {
        if (locating?.isActive == true && locatingFor == places) return
        locating?.cancel()
        locatingFor = places
        locating = scope.launch {
            found(places, position(places) ?: notFound(places))
            refresh()
        }
    }

    private suspend fun position(places: Reading<List<Place>>): PlaceFinding? = try {
        withTimeoutOrNull(LOCATE_MILLIS) { world.locate(places) }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private fun found(places: Reading<List<Place>>, place: PlaceFinding) {
        finding = place
        findingFor = places
        foundAt = time.elapsed()
    }

    /**
     * While something is recorded, the position is asked for again, and the answer counts at once.
     * Android may give none while the screen is off. The old position is then dropped, and the rules
     * go on as for a user whose place is not known, which is never looser.
     */
    private fun keepPlaceFresh() {
        if (relocating?.isActive == true) return
        relocating = scope.launch {
            while (true) {
                delay(PLACE_AGE.toMillis())
                if (busy.isEmpty()) continue
                val places = findingFor ?: continue
                val place = position(places) ?: notFound(places)
                if (places != findingFor) continue
                found(places, place)
                refresh()
            }
        }
    }

    private fun forgetFacts() {
        locating?.cancel()
        relocating?.cancel()
        finding = null
        findingFor = null
        parties.clear()
        factsOf = null
    }

    private fun track(id: CallId): Tracked = tracked[id] ?: Tracked(id).also { state ->
        tracked[id] = state
        // Undispatched, so the current state is shown before this returns.
        state.watching = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            controller.state(id).collect { raw ->
                if (raw is RecordingState.Recording &&
                    raw.grant !== state.grant &&
                    !assistantHas(state.id) &&
                    !raw.grant.isAssistants()
                ) {
                    capture(state, raw.grant)
                }
                noteUse(state)
                publish(state)
            }
        }
    }

    private fun capture(state: Tracked, grant: RecordingGrant) {
        state.grant = grant
        state.recorded = true
        state.cutShort = null
        everRecorded.add(state.id)
        while (everRecorded.size > REMEMBERED) everRecorded.remove(everRecorded.first())
        val previous = state.capturing
        val saved = describe(state)
        val transcribe = (world.saved.value?.settings as? Reading.Value)?.value?.transcribe == true
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // An earlier recording of this call lets go of the audio first.
            previous?.join()
            if (!grant.isActive) return@launch
            val tap = listener.begin(grant, saved.startedAt, transcribe)
            val result = try {
                withContext(work) { recorder.record(grant, saved, tap) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                RecordingResult.Nothing(AudioFailure.Failed)
            } finally {
                listener.end(grant)
            }
            settle(state, grant, result.failure)
        }
        state.capturing = job
        job.invokeOnCompletion { scope.launch { noteUse(state) } }
        keepPlaceFresh()
        job.start()
    }

    /** Capturing ended. If the grant still stands, nothing is being recorded, and that is said. */
    private suspend fun settle(state: Tracked, grant: RecordingGrant, failure: AudioFailure?) {
        if (failure == null || failure in ORDINARY_ENDS) {
            withTimeoutOrNull(END_GRACE_MILLIS) { grant.active.first { !it } }
        }
        if (!grant.isActive || tracked[state.id] !== state) return
        val output = audio.value.firstOrNull { it.id == state.id }?.output
        val saved = world.saved.value
        val pause = if (saved == null || output == null) {
            null
        } else {
            recordingPause(saved, world.phoneNow, output, world.testing.value)
        }
        if (pause == null) {
            state.cutShort = if (failure == AudioFailure.StorageFailed) {
                RecordingPause.StorageFailed
            } else {
                RecordingPause.CaptureFailed
            }
            // Not started again by itself: that would announce recording over and over.
            state.stoppedByUser = true
        } else {
            state.pause = pause
            state.started = false
        }
        controller.stop(state.id)
        publish(state)
    }

    private fun describe(state: Tracked): SavedCall {
        val call = checkNotNull(state.call)
        val party = call.party.takeUnless { call.isConference } ?: Party.Hidden
        val facts = (party as? Party.Known)?.let { parties[it.number] }
        val saved = world.saved.value
        val resolution = finding?.resolution
        val tag = if (saved == null || resolution == null) {
            null
        } else {
            val places = (saved.places as? Reading.Value)?.value.orEmpty()
            callTag(resolution, PlaceSettings(saved.tagging, saved.chosen), places)
        }
        return SavedCall(
            party = if (party is Party.Known) party.copy(person = facts?.person) else party,
            startedAt = call.connectedAt ?: time.now(),
            duration = Duration.ZERO,
            name = facts?.name,
            place = tag,
        )
    }

    private fun noteUse(state: Tracked) {
        val raw = controller.state(state.id).value
        val using = raw is RecordingState.GivingNotice ||
            raw is RecordingState.Recording ||
            state.capturing?.isActive == true
        val was = busy.isNotEmpty()
        if (using) busy.add(state.id) else busy.remove(state.id)
        if (!was && busy.isNotEmpty()) inUse.begin()
        if (was && busy.isEmpty()) inUse.end()
    }

    private fun end(id: CallId) {
        val state = tracked.remove(id) ?: return
        controller.end(id)
        state.watching?.cancel()
        shown.update { it - id }
        noteUse(state)
        val connectedAt = state.call?.connectedAt
        val ended = time.now()
        scope.launch {
            state.capturing?.join()
            listener.forget(id)
            if (state.recorded && connectedAt != null) {
                val lasted = Duration.between(connectedAt, ended).coerceAtLeast(Duration.ZERO)
                recordedCallOver(id, lasted)
            }
        }
    }

    private fun controllerRuns(id: CallId): Boolean {
        val raw = controller.state(id).value
        return raw is RecordingState.GivingNotice ||
            raw is RecordingState.Recording ||
            raw == RecordingState.Waiting
    }

    private fun running(state: Tracked) = state.asked || controllerRuns(state.id)

    private fun publish(state: Tracked) {
        if (tracked[state.id] !== state) return
        val ui = shownFor(state)
        shown.update { it + (state.id to ui) }
    }

    private fun shownFor(state: Tracked): RecordingUi {
        if (state.emergency) return RecordingUi.Blocked(ConsentReason.EmergencyCall)
        val raw = controller.state(state.id).value
        if (raw is RecordingState.Recording) {
            return RecordingUi.On(raw.grant.consent is ConsentRecord.NoticeGiven)
        }
        if (raw is RecordingState.GivingNotice) return RecordingUi.Telling
        state.cutShort?.let { return RecordingUi.CutShort(it) }
        state.pause?.let { return RecordingUi.Paused(it) }
        if (state.asked) return RecordingUi.Waiting
        return when (raw) {
            RecordingState.Waiting -> RecordingUi.Waiting

            is RecordingState.Blocked -> RecordingUi.Blocked(raw.decision.reason)

            RecordingState.NoticeFailed -> RecordingUi.NoticeFailed

            // The assistant's own stop is not one the user asked for.
            RecordingState.Stopped -> if (state.assistantHad && !state.stoppedByUser && !state.recorded) {
                RecordingUi.Off
            } else {
                RecordingUi.Stopped(state.recorded)
            }

            else -> RecordingUi.Off
        }
    }

    private companion object {
        const val REMEMBERED = 32
        val ORDINARY_ENDS = setOf(AudioFailure.CallEnded, AudioFailure.CallNotConnected, AudioFailure.GrantInactive)
    }
}

/**
 * A permission given for screening or taking a message. Only the assistant captures under it, also
 * when this hears of it after the assistant has let the call go.
 */
private fun RecordingGrant.isAssistants(): Boolean {
    val occasion = (consent as? ConsentRecord.NoticeGiven)?.occasion
    return occasion == NoticeOccasion.Screening || occasion == NoticeOccasion.TakingMessage
}

private val RecordingResult.failure: AudioFailure?
    get() = when (this) {
        is RecordingResult.Saved -> null
        is RecordingResult.Incomplete -> failure
        is RecordingResult.Nothing -> failure
    }
