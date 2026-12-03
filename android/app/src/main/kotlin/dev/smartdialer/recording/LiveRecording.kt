// Recording and live captions on real calls. It tells the recording controller what is true about
// each call, asks it for permission where the user's choices, the Record button or the captions
// button say so, and captures sound only while the controller's grant lasts. It decides nothing
// about consent: that is the controller's. A grant asked for captions alone saves nothing.

package dev.smartdialer.recording

import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.callTag
import dev.smartdialer.domain.location.located
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.recording.CallAudioCapture
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.LocationConsentPolicy
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingController
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
import dev.smartdialer.domain.recording.captureWhileGranted
import dev.smartdialer.domain.telecom.membersOf
import dev.smartdialer.domain.telecom.separateCalls
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.captions.LiveCaptions
import dev.smartdialer.feature.calls.recording.CallRecorder
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentAction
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
import dev.smartdialer.platform.audio.CallAudioException
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.platform.audio.record.RecordingResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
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

    /** Whether a live transcription model is imported, or null while that is not known. */
    val captionModel: StateFlow<Boolean?>

    suspend fun party(number: PhoneNumber): PartyFacts

    suspend fun locate(places: Reading<List<Place>>): PlaceFinding
}

/** Saves the sound of a call for as long as the grant lasts. */
internal fun interface GrantRecorder {
    /** [tap] is given the sound as it is captured. [call] is what to save about the call. */
    suspend fun record(grant: RecordingGrant, call: SavedCall, tap: (CallAudioChunk) -> Unit): RecordingResult
}

/** Whoever follows the sound of a call as it happens, for the live transcript and captions. */
internal interface RecordingListener {
    /** A recording's grant is about to be captured. The result takes its sound, on any thread. */
    fun begin(grant: RecordingGrant, connectedAt: java.time.Instant, save: Boolean): (CallAudioChunk) -> Unit

    /**
     * A grant asked for captions alone is about to be captured. The result takes the other person's
     * sound, on any thread. It is written down at once and nothing of it is saved. [lost] is called,
     * on any thread, when no more words can be written.
     */
    fun caption(grant: RecordingGrant, connectedAt: java.time.Instant, lost: () -> Unit): (CallAudioChunk) -> Unit

    /** The user wants to read [call] along, also while it is recorded. */
    fun open(call: CallId)

    /** The user turned captions off: the words heard for captions alone are no longer kept. */
    fun closeCaptions(call: CallId)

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
 * The [CallRecorder] and [LiveCaptions] of real calls. Every function is for the main thread, which
 * [scope] runs on; capturing runs on [work].
 *
 * The one controller gives a call one grant at a time, asked for either a recording or captions
 * alone, which [keeps][RecordingGrant.keeps] nothing. A recording comes first: asking for it ends a
 * captions grant, and begins with a notice of its own. While there is a recording, captions show its
 * words.
 */
internal class LiveRecording(
    private val calls: StateFlow<List<PhoneCall>>,
    private val audio: StateFlow<List<AudioCall>>,
    private val controller: RecordingController,
    private val world: RecordingWorld,
    private val recorder: GrantRecorder,
    /** The other person's sound, for captions that save nothing. */
    private val captioner: CallAudioCapture,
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
) : CallRecorder,
    LiveCaptions {
    /** What the controller was last asked for on a call. */
    private enum class Purpose { Recording, Captions }

    private class Tracked(val id: CallId) {
        var call: PhoneCall? = null
        var conditions: CallConditions? = null
        var screeningAllowed = false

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
        var purpose = Purpose.Recording

        /** What the screen said of recording when the controller was turned over to captions. */
        var beforeCaptions: RecordingUi = RecordingUi.Off

        /** The user has captions on. */
        var captions = false

        /** Permission for captions is still to be asked for. */
        var captionsDue = false

        /** Captions stopped by themselves. */
        var captionsLost = false

        /** Why captions alone cannot be used now, or null. */
        var captionsPause: CaptionsUi? = null
    }

    private val tracked = LinkedHashMap<CallId, Tracked>()
    private val everRecorded = LinkedHashSet<CallId>()
    private val busy = HashSet<CallId>()
    private val shown = MutableStateFlow<Map<CallId, RecordingUi>>(emptyMap())
    private val captionsShown = MutableStateFlow<Map<CallId, CaptionsUi>>(emptyMap())
    private val screenable = MutableStateFlow<Set<CallId>>(emptySet())
    private val consentPolicy = LocationConsentPolicy()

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
    override val captions: StateFlow<Map<CallId, CaptionsUi>> = captionsShown.asStateFlow()

    /** Calls whose current consent facts allow the screening notice. This does not grant recording. */
    val screeningAllowed: StateFlow<Set<CallId>> = screenable.asStateFlow()

    init {
        scope.launch {
            val facts = combine(calls, audio, world.saved, world.phone, world.testing) { _, _, _, _, _ -> }
            combine(facts, world.captionModel) { _, _ -> }.collect { refresh() }
        }
    }

    override fun toggle(call: CallId) {
        val state = tracked[call] ?: return
        if (assistantHas(call)) return
        if (running(state)) {
            state.stoppedByUser = true
            state.asked = false
            // Stop means stop listening: captions do not ask again unprompted.
            closeCaptions(state)
            controller.stop(call)
        } else {
            state.stoppedByUser = false
            state.cutShort = null
            state.asked = true
            refresh()
        }
        publish(state)
    }

    override fun toggleCaptions(call: CallId) {
        val state = tracked[call] ?: return
        if (assistantHas(call)) return
        if (state.captions) {
            closeCaptions(state)
            if (state.purpose == Purpose.Captions) controller.stop(call)
        } else {
            // Nothing is heard of a call that has not been answered.
            if (state.call?.state == CallState.Ringing) return
            state.captions = true
            state.captionsDue = true
            state.captionsLost = false
            listener.open(call)
            refresh()
        }
        publish(state)
    }

    private fun closeCaptions(state: Tracked) {
        if (!state.captions) return
        state.captions = false
        state.captionsDue = false
        state.captionsLost = false
        listener.closeCaptions(state.id)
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
            screenable.value = emptySet()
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
        screenable.value = standing.filterTo(HashSet()) { tracked[it]?.screeningAllowed == true }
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
        state.screeningAllowed = false
        val sound = heard.firstOrNull { it.id == call.id }
        val output = sound?.output
        val pause = if (emergency || saved == null || output == null) {
            null
        } else {
            recordingPause(saved, world.phoneNow, output, world.testing.value)
        }
        state.captionsPause = if (emergency || saved == null || output == null) {
            null
        } else {
            captionsBlocker(saved, output)
        }
        val assisted = assistantHas(call.id)
        if (assisted) {
            // What was asked before the assistant took the call no longer stands.
            state.asked = false
            state.started = false
            state.assistantHad = true
            state.purpose = Purpose.Recording
            closeCaptions(state)
        }
        val captioning = state.purpose == Purpose.Captions
        val blocked = if (captioning) state.captionsPause != null else pause != null
        if (!assisted && blocked && controllerRuns(state.id)) {
            // No notice is given and nothing is captured. It may start again once it can.
            if (captioning) state.captionsDue = state.captions else state.started = false
            controller.stop(state.id)
        }
        state.pause = pause
        // Nothing is asked of a call until it is known whether it may be an emergency callback.
        if (call.emergencyUndecided) {
            publish(state)
            return
        }
        // A call that was used for the test is not recorded without being asked afterwards.
        if (pause == RecordingPause.Testing) {
            state.stoppedByUser = true
            closeCaptions(state)
        }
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
        if (call.state == CallState.Ringing && !world.testing.value) {
            val screening = conditions.consent.copy(occasion = NoticeOccasion.Screening)
            state.screeningAllowed = consentPolicy.evaluate(screening).action == ConsentAction.Announce
        }
        val connected = conditions.phase == CallPhase.Connected && conditions.connectedAt != null
        val over = call.state == CallState.Disconnecting || call.state == CallState.Disconnected
        if (emergency) {
            state.asked = false
            state.captionsDue = false
        } else if (!assisted && !over) {
            if (pause == null) {
                if (state.asked) {
                    state.asked = false
                    start(state)
                } else if (connected && !state.stoppedByUser && automatic(call, all, saved)) {
                    // A call that was refused is asked again only when what it was refused for changed.
                    val again = refused(state) && before?.consent != conditions.consent
                    if (!state.started || again) start(state)
                }
            }
            if (state.captionsDue) askForCaptions(state)
        }
        publish(state)
    }

    private fun askForCaptions(state: Tracked) {
        if (running(state)) {
            // They show the recording's words. Should it end, nothing is asked again unprompted.
            state.captionsDue = false
        } else if (state.captionsPause == null) {
            startCaptions(state)
        }
    }

    /** Whether the rules refused the last recording asked for. */
    private fun refused(state: Tracked) = if (state.purpose == Purpose.Captions) {
        state.beforeCaptions is RecordingUi.Blocked
    } else {
        controller.state(state.id).value is RecordingState.Blocked
    }

    private fun start(state: Tracked) {
        // Where captions have the controller, it ends their permission and gives a new notice.
        state.purpose = Purpose.Recording
        state.started = true
        state.captionsDue = false
        state.captionsLost = false
        controller.start(state.id, NoticeOccasion.Recording)
    }

    /** Asks for captions alone, under the same rules and with the same notice as a recording. */
    private fun startCaptions(state: Tracked) {
        if (state.purpose == Purpose.Recording) state.beforeCaptions = recordingOutcome(state)
        state.purpose = Purpose.Captions
        state.captionsDue = false
        state.captionsLost = false
        controller.start(state.id, NoticeOccasion.Recording, keeping = false)
    }

    private fun captionsBlocker(saved: SavedFacts, output: CallOutput): CaptionsUi? =
        captionsPause(saved, world.phoneNow, output, world.testing.value, world.captionModel.value)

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
        output: CallOutput?,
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
            canSpeakNotice = output != null &&
                (output in world.phoneNow.speak || world.phoneNow.shizuku == ShizukuState.Ready),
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
                    raw.grant.isActive &&
                    !assistantHas(state.id) &&
                    !raw.grant.isAssistants()
                ) {
                    if (raw.grant.keeps) capture(state, raw.grant) else caption(state, raw.grant)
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
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // An earlier recording of this call lets go of the audio first.
            previous?.join()
            if (!grant.isActive) return@launch
            // Live captions are for real-time viewing only; persisted call transcripts come from
            // the higher-quality offline after-call pass over the recorded audio.
            val tap = listener.begin(grant, saved.startedAt, save = false)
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

    /** Captures the other person under a grant asked for captions alone. Nothing is saved. */
    private fun caption(state: Tracked, grant: RecordingGrant) {
        state.grant = grant
        state.captionsLost = false
        val previous = state.capturing
        val connectedAt = state.call?.connectedAt ?: time.now()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            // An earlier capture of this call lets go of the audio first.
            previous?.join()
            if (!grant.isActive) return@launch
            val lost = CompletableDeferred<Unit>()
            val tap = listener.caption(grant, connectedAt) { lost.complete(Unit) }
            val failure = try {
                withContext(work) { hear(grant, tap, lost) }
            } finally {
                listener.end(grant)
            }
            captionsOver(state, grant, failure)
        }
        state.capturing = job
        job.invokeOnCompletion { scope.launch { noteUse(state) } }
        keepPlaceFresh()
        job.start()
    }

    /** Gives [tap] the sound while [grant] lasts, or until [lost]. Returns why it failed, or null. */
    private suspend fun hear(
        grant: RecordingGrant,
        tap: (CallAudioChunk) -> Unit,
        lost: CompletableDeferred<Unit>,
    ): AudioFailure? = try {
        coroutineScope {
            val hearing = launch { captioner.captureWhileGranted(grant).collect { tap(it) } }
            val givingUp = launch {
                lost.await()
                hearing.cancel()
            }
            hearing.join()
            givingUp.cancel()
        }
        AudioFailure.Failed.takeIf { lost.isCompleted }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failed: CallAudioException) {
        failed.failure
    } catch (_: Exception) {
        AudioFailure.Failed
    }

    /** Captioning ended. If the grant still stands, nothing is being heard, and that is said. */
    private suspend fun captionsOver(state: Tracked, grant: RecordingGrant, failure: AudioFailure?) {
        if (!stillStands(state, grant, failure)) return
        val output = audio.value.firstOrNull { it.id == state.id }?.output
        val saved = world.saved.value
        val pause = if (saved == null || output == null) null else captionsBlocker(saved, output)
        if (pause == null) {
            // Not started again by itself: that would give the notice over and over.
            state.captionsLost = true
        } else {
            state.captionsPause = pause
            state.captionsDue = state.captions
        }
        controller.stop(state.id)
        publish(state)
    }

    /** Whether [grant] still stands once there has been time to hear of an ordinary end. */
    private suspend fun stillStands(state: Tracked, grant: RecordingGrant, failure: AudioFailure?): Boolean {
        if (failure == null || failure in ORDINARY_ENDS) {
            withTimeoutOrNull(END_GRACE_MILLIS) { grant.active.first { !it } }
        }
        return grant.isActive && tracked[state.id] === state
    }

    /** Capturing ended. If the grant still stands, nothing is being recorded, and that is said. */
    private suspend fun settle(state: Tracked, grant: RecordingGrant, failure: AudioFailure?) {
        if (!stillStands(state, grant, failure)) return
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
        captionsShown.update { it - id }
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

    /** Whether a recording is asked for or under way. */
    private fun running(state: Tracked) =
        state.asked || (state.purpose == Purpose.Recording && controllerRuns(state.id))

    private fun publish(state: Tracked) {
        if (tracked[state.id] !== state) return
        val ui = shownFor(state)
        shown.update { it + (state.id to ui) }
        val words = captionsFor(state)
        captionsShown.update { it + (state.id to words) }
    }

    private fun shownFor(state: Tracked): RecordingUi {
        if (state.emergency) return RecordingUi.Blocked(ConsentReason.EmergencyCall)
        val own = state.purpose == Purpose.Recording
        val raw = controller.state(state.id).value
        if (own && raw is RecordingState.Recording) {
            return RecordingUi.On(raw.grant.consent is ConsentRecord.NoticeGiven)
        }
        if (own && raw is RecordingState.GivingNotice) return RecordingUi.Telling
        state.cutShort?.let { return RecordingUi.CutShort(it) }
        state.pause?.let { return RecordingUi.Paused(it) }
        if (state.asked) return RecordingUi.Waiting
        return if (own) recordingOutcome(state) else state.beforeCaptions
    }

    /** What to say of a recording that is neither being made nor announced. */
    private fun recordingOutcome(state: Tracked): RecordingUi = when (val raw = controller.state(state.id).value) {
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

    private fun captionsFor(state: Tracked): CaptionsUi {
        if (!state.captions) return CaptionsUi.Off
        if (state.emergency) return CaptionsUi.Blocked(ConsentReason.EmergencyCall)
        val raw = controller.state(state.id).value
        if (raw is RecordingState.Recording) {
            return CaptionsUi.On(
                recording = state.purpose == Purpose.Recording,
                noticeGiven = raw.grant.consent is ConsentRecord.NoticeGiven,
            )
        }
        if (raw is RecordingState.GivingNotice) return CaptionsUi.Telling
        if (state.captionsLost) return CaptionsUi.Stopped
        state.captionsPause?.let { return it }
        if (state.captionsDue || state.asked) return CaptionsUi.Waiting
        return when (raw) {
            RecordingState.Waiting -> CaptionsUi.Waiting
            is RecordingState.Blocked -> CaptionsUi.Blocked(raw.decision.reason)
            RecordingState.NoticeFailed -> CaptionsUi.NoticeFailed
            else -> CaptionsUi.Stopped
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
