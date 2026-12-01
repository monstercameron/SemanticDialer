package dev.smartdialer.recording

import dev.smartdialer.domain.location.PlaceFinding
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.recording.CallAudioChunk
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.CallDirection
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneCall
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.SavedCall
import dev.smartdialer.models.KeepAlive
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.record.RecordingResult
import dev.smartdialer.platform.audio.shizuku.ShizukuState
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.testing.recording.EVERYONE_NUMBER
import dev.smartdialer.testing.recording.FakeCallAudioCapture
import dev.smartdialer.testing.recording.FakeCallAudioInjector
import dev.smartdialer.testing.recording.FakeConnectedAt
import dev.smartdialer.testing.recording.FakeNoticeAudio
import dev.smartdialer.testing.recording.ONE_PARTY_NUMBER
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private val ID = CallId("live:1")
private val HOME = Place(PlaceId("home"), "Home", region = RegionCode("US-TX"))

private fun call(
    number: String = EVERYONE_NUMBER,
    state: CallState = CallState.Active,
    id: CallId = ID,
    callback: Boolean = false,
) = PhoneCall(
    id,
    Party.Known(PhoneNumber(number)),
    state,
    CallDirection.Incoming,
    connectedAt = FakeConnectedAt.takeIf { state == CallState.Active || state == CallState.Holding },
    emergencyCallback = callback,
)

private val facts = SavedFacts(
    usable = true,
    rules = Reading.Value(RecordingRuleSettings()),
    settings = Reading.Value(RecordingSettings()),
    places = Reading.Value(listOf(HOME)),
)

private val proven = PhoneAudioFacts(
    ShizukuState.Ready,
    record = setOf(CallOutput.Earpiece),
    speak = setOf(CallOutput.Earpiece),
    hear = setOf(CallOutput.Earpiece),
)

@OptIn(ExperimentalCoroutinesApi::class)
class LiveRecordingTest {
    private class World : RecordingWorld {
        override val saved = MutableStateFlow<SavedFacts?>(facts)
        override val phone = MutableStateFlow(proven)
        override val testing = MutableStateFlow(false)
        override val captionModel = MutableStateFlow<Boolean?>(true)
        var contacts = emptySet<PhoneNumber>()
        var resolution: PlaceResolution = PlaceResolution.Certain(listOf(HOME))

        /** Held back until completed, when set. */
        var lookup: CompletableDeferred<Unit>? = null

        override suspend fun party(number: PhoneNumber): PartyFacts {
            lookup?.await()
            return PartyFacts(
                PersonId(number.raw),
                number in contacts,
                null,
                Reading.Value(null),
            )
        }

        var locateFails = false
        var located = 0

        override suspend fun locate(places: Reading<List<Place>>): PlaceFinding {
            located++
            if (locateFails) error("No position.")
            return PlaceFinding(resolution)
        }
    }

    /** Captures until the grant is withdrawn, or until told how it failed. */
    private class Recorder : GrantRecorder {
        val grants = mutableListOf<RecordingGrant>()
        val saved = mutableListOf<SavedCall>()
        var running = 0
        var failure = CompletableDeferred<RecordingResult>()

        override suspend fun record(
            grant: RecordingGrant,
            call: SavedCall,
            tap: (CallAudioChunk) -> Unit,
        ): RecordingResult {
            grants += grant
            saved += call
            running++
            try {
                val withdrawn = CompletableDeferred<Unit>()
                return kotlinx.coroutines.coroutineScope {
                    val watching = launch {
                        grant.active.first { !it }
                        withdrawn.complete(Unit)
                    }
                    val result = select {
                        withdrawn.onAwait { RecordingResult.Nothing(null) }
                        failure.onAwait { it }
                    }
                    watching.cancel()
                    result
                }
            } finally {
                running--
            }
        }
    }

    private class Listener : RecordingListener {
        val begun = mutableListOf<CallId>()
        val forgotten = mutableListOf<CallId>()

        /** The grants captions were captured under. */
        val captioned = mutableListOf<RecordingGrant>()
        val heard = mutableListOf<CallAudioChunk>()
        val closed = mutableListOf<CallId>()

        /** Says that no more words can be written. */
        var lose: () -> Unit = {}

        override fun caption(
            grant: RecordingGrant,
            connectedAt: java.time.Instant,
            lost: () -> Unit,
        ): (CallAudioChunk) -> Unit {
            captioned += grant
            lose = lost
            return { heard += it }
        }

        override fun open(call: CallId) = Unit

        override fun closeCaptions(call: CallId) {
            closed += call
        }

        override fun begin(
            grant: RecordingGrant,
            connectedAt: java.time.Instant,
            save: Boolean,
        ): (CallAudioChunk) -> Unit {
            begun += grant.call
            return {}
        }

        override fun end(grant: RecordingGrant) = Unit

        override fun forget(call: CallId) {
            forgotten += call
        }
    }

    private class Holds : KeepAlive {
        var held = 0

        override fun begin() {
            held++
        }

        override fun end() {
            held--
        }
    }

    private class Phone(test: TestScope) {
        val calls = MutableStateFlow<List<PhoneCall>>(emptyList())
        val audio = MutableStateFlow<List<AudioCall>>(emptyList())
        val world = World()
        val recorder = Recorder()
        val listener = Listener()
        val captioner = FakeCallAudioCapture()
        val holds = Holds()
        val injector = FakeCallAudioInjector()
        val notice = FakeNoticeAudio()
        val over = mutableListOf<Pair<CallId, Duration>>()
        val time = TestTimeSource(test.testScheduler, FakeConnectedAt.plusSeconds(10))
        private val scope = CoroutineScope(
            test.backgroundScope.coroutineContext + UnconfinedTestDispatcher(test.testScheduler),
        )
        val controller = NoticeRecordingController(injector, notice, scope, time::now)

        /** The calls the assistant has. */
        val assisted = mutableSetOf<CallId>()
        val recording by lazy {
            LiveRecording(
                calls,
                audio,
                controller,
                world,
                recorder,
                captioner,
                listener,
                holds,
                { call, lasted -> over += call to lasted },
                scope,
                UnconfinedTestDispatcher(test.testScheduler),
                time,
                assistantHas = { it in assisted },
            )
        }

        fun show(vararg now: PhoneCall, output: CallOutput = CallOutput.Earpiece) {
            audio.value = now.map {
                AudioCall(
                    it.id,
                    it.state == CallState.Active,
                    it.state == CallState.Holding,
                    it.emergencyCallback,
                    output,
                )
            }
            calls.value = now.toList()
        }

        val ui: RecordingUi? get() = recording.states.value[ID]
        val captions: CaptionsUi? get() = recording.captions.value[ID]
    }

    private fun TestScope.phone() = Phone(this).also { it.recording }

    @Test
    fun notificationScreeningConsentFollowsTheCurrentRecordingRules() = runTest {
        val phone = phone()
        val incoming = call(state = CallState.Ringing)
        phone.show(incoming)
        runCurrent()
        assertEquals(setOf(ID), phone.recording.screeningAllowed.value)
        assertTrue(phone.recorder.grants.isEmpty())

        val rulesOff = RecordingRuleSettings(everyone = ConsentAction.Off)
        phone.world.saved.value = facts.copy(rules = Reading.Value(rulesOff))
        runCurrent()
        assertTrue(phone.recording.screeningAllowed.value.isEmpty())

        phone.world.saved.value = facts
        phone.show(incoming.copy(emergencyCallback = true))
        runCurrent()
        assertTrue(phone.recording.screeningAllowed.value.isEmpty())
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun nothingIsRecordedUntilTheNoticeHasFinished() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Telling, phone.ui)
        assertTrue(phone.recorder.grants.isEmpty())
        assertEquals(1, phone.holds.held)

        phone.injector.playbacks.single().finish()
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = true), phone.ui)
        assertEquals(1, phone.recorder.running)
        assertTrue(phone.recording.wasRecorded(ID))
    }

    @Test
    fun aCallStillCheckedForAnEmergencyCallbackIsNotAskedToBeRecorded() = runTest {
        val phone = phone()
        phone.show(call().copy(emergencyUndecided = true))
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())

        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Telling, phone.ui)
    }

    @Test
    fun aSecondCallStillBeingCheckedDoesNotStopTheRecordingUnderWay() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()

        val waiting = call(state = CallState.Ringing, id = CallId("live:2")).copy(emergencyUndecided = true)
        phone.show(call(ONE_PARTY_NUMBER), waiting)
        runCurrent()

        assertEquals(RecordingUi.On(noticeGiven = false), phone.ui)
        assertEquals(1, phone.recorder.running)
    }

    @Test
    fun theAssistantsCallIsLeftToItAndRecordedAnewAfterATakeover() = runTest {
        val phone = phone()
        phone.assisted += ID
        phone.show(call(state = CallState.Ringing))
        phone.show(call())
        runCurrent()
        // Nothing of the app's own is asked for, though the choices would record this call.
        assertTrue(phone.injector.playbacks.isEmpty())

        // The assistant asks, with its own notice, and the app's facts let it.
        phone.controller.start(ID, NoticeOccasion.TakingMessage)
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        assertTrue(phone.controller.state(ID).value is RecordingState.Recording)
        phone.recording.toggle(ID)
        runCurrent()
        assertTrue(phone.controller.state(ID).value is RecordingState.Recording)
        assertTrue("The assistant has the one capture", phone.recorder.grants.isEmpty())
        assertTrue(phone.listener.begun.isEmpty())

        // The user takes over: the assistant stops its recording, and only then is the call let go.
        phone.controller.stop(ID)
        phone.assisted -= ID
        phone.recording.refresh()
        runCurrent()
        // The user's own choices start a recording of their own, with a new notice.
        assertEquals(RecordingUi.Telling, phone.ui)
        assertEquals(2, phone.injector.playbacks.size)
        phone.injector.playbacks.last().finish()
        runCurrent()
        assertEquals(1, phone.recorder.grants.size)
    }

    @Test
    fun aCallThatEndsDuringTheNoticeLeavesNothing() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        val playing = phone.injector.playbacks.single()

        phone.show()
        runCurrent()
        // Even a notice that reports success afterwards counts for nothing.
        playing.finish()
        runCurrent()
        assertTrue(playing.cancelled)
        assertTrue(phone.recorder.grants.isEmpty())
        assertTrue(phone.over.isEmpty())
        assertFalse(phone.recording.wasRecorded(ID))
        assertEquals(null, phone.ui)
        assertEquals(0, phone.holds.held)
    }

    @Test
    fun aNoticeThatFinishesAsTheCallIsHeldRecordsNothing() = runTest {
        val phone = phone()
        phone.injector.ignoresCancellation = true
        phone.show(call())
        runCurrent()
        phone.show(call(state = CallState.Holding))
        phone.injector.playbacks.first().finish()
        runCurrent()
        assertTrue(phone.recorder.grants.isEmpty())
        assertEquals(RecordingUi.Waiting, phone.ui)
    }

    @Test
    fun theEndOfARecordedCallStopsCaptureAndIsReported() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = false), phone.ui)

        phone.time.advanceBy(Duration.ofSeconds(50))
        phone.show()
        runCurrent()
        assertFalse(phone.recorder.grants.single().isActive)
        assertEquals(0, phone.recorder.running)
        assertEquals(listOf(ID to Duration.ofSeconds(60)), phone.over)
        assertEquals(listOf(ID), phone.listener.forgotten)
        assertEquals(0, phone.holds.held)
    }

    @Test
    fun theRecordButtonStopsTheNoticeAndStartsItOver() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(RecordingUi.Stopped(hadRecorded = false), phone.ui)
        assertTrue(phone.injector.playbacks.single().cancelled)

        // Nothing asks again by itself.
        phone.recording.refresh()
        runCurrent()
        assertEquals(1, phone.injector.playbacks.size)

        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(2, phone.injector.playbacks.size)
        assertEquals(RecordingUi.Telling, phone.ui)
    }

    @Test
    fun aContactIsRecordedOnlyByChoice() = runTest {
        val phone = phone()
        phone.world.contacts = setOf(PhoneNumber(EVERYONE_NUMBER))
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Off, phone.ui)
        assertTrue(phone.injector.playbacks.isEmpty())

        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(RecordingUi.Telling, phone.ui)
    }

    @Test
    fun selectedPeopleAndAllContactsAreRecorded() {
        val contact = PartyFacts(PersonId("ada"), contact = true, name = "Ada", region = Reading.Value(null))
        val stranger = PartyFacts(PersonId("x"), contact = false, name = null, region = Reading.Value(null))
        fun auto(settings: RecordingSettings, who: PartyFacts) =
            recordsAutomatically(Reading.Value(settings), listOf(who))

        val none = RecordingSettings(unknownNumbers = false)
        assertFalse(auto(none, contact))
        assertFalse(auto(none, stranger))
        assertTrue(auto(none.copy(allContacts = true), contact))
        assertTrue(auto(none.copy(selectedPeople = setOf(PersonId("ada"))), contact))
        assertTrue(auto(RecordingSettings(), PartyFacts.Hidden))
        assertFalse(recordsAutomatically(Reading.Unreadable, listOf(stranger)))
    }

    @Test
    fun anUntestedPhoneSaysSoAndSpeaksNothing() = runTest {
        val phone = phone()
        phone.world.phone.value = PhoneAudioFacts(ShizukuState.Ready)
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Paused(RecordingPause.NotTested), phone.ui)
        phone.recording.toggle(ID)
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun aPhoneThatCannotSpeakRecordsOnlyWithoutANotice() = runTest {
        val phone = phone()
        phone.world.phone.value = proven.copy(speak = emptySet())
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.CannotSpeakNotice), phone.ui)
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun anOutputThatWasNotTestedPauses() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        phone.show(call(ONE_PARTY_NUMBER), output = CallOutput.Speaker)
        runCurrent()
        assertEquals(RecordingUi.Paused(RecordingPause.OutputNotTested), phone.ui)
        assertFalse(phone.recorder.grants.single().isActive)

        // Back on the tested output it starts again, as a new recording.
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(2, phone.recorder.grants.size)
    }

    @Test
    fun shizukuStoppingWithdrawsTheGrant() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        phone.world.phone.value = PhoneAudioFacts(ShizukuState.NotRunning)
        runCurrent()
        assertEquals(RecordingUi.Paused(RecordingPause.ShizukuNotRunning), phone.ui)
        assertFalse(phone.recorder.grants.single().isActive)
        assertEquals(0, phone.recorder.running)
        assertEquals(0, phone.holds.held)
    }

    @Test
    fun theCallAudioTestHoldsRecordingBack() = runTest {
        val phone = phone()
        phone.world.testing.value = true
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Paused(RecordingPause.Testing), phone.ui)
        assertTrue(phone.injector.playbacks.isEmpty())
        // The test call is not recorded by itself afterwards.
        phone.world.testing.value = false
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
    }

    @Test
    fun aFailedCaptureStopsAndIsNotStartedAgain() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        phone.recorder.failure.complete(RecordingResult.Nothing(AudioFailure.Stalled))
        runCurrent()
        assertEquals(RecordingUi.CutShort(RecordingPause.CaptureFailed), phone.ui)
        assertFalse(phone.recorder.grants.single().isActive)
        phone.recording.refresh()
        runCurrent()
        assertEquals(1, phone.injector.playbacks.size)
        assertEquals(0, phone.holds.held)
    }

    @Test
    fun aCaptureThatEndsQuietlyIsNotShownAsRecording() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        phone.recorder.failure.complete(RecordingResult.Nothing(null))
        advanceTimeBy(2_001)
        runCurrent()
        assertEquals(RecordingUi.CutShort(RecordingPause.CaptureFailed), phone.ui)
    }

    @Test
    fun australiaIsNeverRecorded() = runTest {
        val phone = phone()
        phone.show(call("+61 2 5550 1234"))
        runCurrent()
        val ui = phone.ui as RecordingUi.Blocked
        assertTrue(ui.reason is ConsentReason.RecordingOffRegion)
        phone.recording.toggle(ID)
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun aNeverRecordPlaceIsHonoured() = runTest {
        val phone = phone()
        val clinic = Place(PlaceId("clinic"), "Clinic", region = RegionCode("US-TX"), neverRecord = true)
        phone.world.saved.value = facts.copy(places = Reading.Value(listOf(clinic)))
        phone.world.resolution = PlaceResolution.Uncertain(emptyList(), listOf(clinic))
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.NeverRecordPlace(clinic)), phone.ui)
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun aChosenNeverRecordPlaceIsHonoured() = runTest {
        val phone = phone()
        val clinic = Place(PlaceId("clinic"), "Clinic", region = RegionCode("US-TX"), neverRecord = true)
        phone.world.saved.value = facts.copy(places = Reading.Value(listOf(HOME, clinic)), chosen = clinic.id)
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.NeverRecordPlace(clinic)), phone.ui)
    }

    @Test
    fun unreadableChoicesStopRecording() = runTest {
        val phone = phone()
        phone.world.saved.value = facts.copy(rules = Reading.Unreadable)
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.Unreadable), phone.ui)
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun unreadablePlacesStopRecording() = runTest {
        val phone = phone()
        phone.world.saved.value = facts.copy(places = Reading.Unreadable)
        phone.world.resolution = PlaceResolution.Unavailable(
            dev.smartdialer.domain.location.LocationProblem.PlacesUnreadable,
        )
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.Unreadable), phone.ui)
    }

    @Test
    fun aFailedRefreshDropsTheOldPositionAndAsksAgainWithANotice() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = false), phone.ui)

        phone.world.locateFails = true
        advanceTimeBy(120_001)
        runCurrent()
        assertFalse(phone.recorder.grants.single().isActive)
        assertEquals(RecordingUi.Telling, phone.ui)
        assertEquals(1, phone.injector.playbacks.size)
    }

    @Test
    fun aRefreshWithNoPositionKeepsANeverRecordPlaceInForce() = runTest {
        val phone = phone()
        val clinic = Place(PlaceId("clinic"), "Clinic", region = RegionCode("US-TX"), neverRecord = true)
        phone.world.saved.value = facts.copy(places = Reading.Value(listOf(HOME, clinic)))
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = false), phone.ui)

        phone.world.resolution = PlaceResolution.Unavailable(
            dev.smartdialer.domain.location.LocationProblem.NoFix,
            listOf(HOME, clinic),
        )
        advanceTimeBy(120_001)
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.NeverRecordPlace(clinic)), phone.ui)
        assertFalse(phone.recorder.grants.single().isActive)
    }

    @Test
    fun anOldPositionIsAskedAgainBeforeItIsUsed() = runTest {
        val phone = phone()
        phone.world.contacts = setOf(PhoneNumber(ONE_PARTY_NUMBER))
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertEquals(1, phone.world.located)

        phone.world.locateFails = true
        advanceTimeBy(180_000)
        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(2, phone.world.located)
        // Where the user is, is not known now: a notice comes first.
        assertEquals(RecordingUi.Telling, phone.ui)
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun emergencyCallsAreNeverRecordedOrSpokenInto() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER, callback = true))
        runCurrent()
        assertEquals(RecordingUi.Blocked(ConsentReason.EmergencyCall), phone.ui)
        phone.recording.toggle(ID)
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun anEmergencyCallArrivingStopsARecording() = runTest {
        val phone = phone()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        phone.show(
            call(ONE_PARTY_NUMBER, CallState.Holding),
            call("112", id = CallId("live:2"), state = CallState.Dialing, callback = true),
        )
        runCurrent()
        assertFalse(phone.recorder.grants.single().isActive)
        assertEquals(RecordingUi.Blocked(ConsentReason.EmergencyCall), phone.ui)
    }

    @Test
    fun nothingStartsWhileACallerIsStillBeingLookedUp() = runTest {
        val phone = phone()
        phone.world.lookup = CompletableDeferred()
        phone.show(call(ONE_PARTY_NUMBER))
        runCurrent()
        assertTrue(phone.recorder.grants.isEmpty())
        phone.world.lookup?.complete(Unit)
        runCurrent()
        assertEquals(1, phone.recorder.grants.size)
    }

    @Test
    fun nothingStartsUntilAudioHearsOfTheCall() = runTest {
        val phone = phone()
        phone.calls.value = listOf(call())
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Telling, phone.ui)
    }

    @Test
    fun theRecordButtonWorksBeforeTheCallIsAnswered() = runTest {
        val phone = phone()
        phone.world.contacts = setOf(PhoneNumber(EVERYONE_NUMBER))
        phone.show(call(state = CallState.Dialing))
        runCurrent()
        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(RecordingUi.Waiting, phone.ui)
        assertTrue(phone.injector.playbacks.isEmpty())
        phone.show(call())
        runCurrent()
        assertEquals(RecordingUi.Telling, phone.ui)
    }

    /** A connected call that the choices do not record by themselves. */
    private fun TestScope.unrecorded(number: String = EVERYONE_NUMBER): Phone {
        val phone = phone()
        phone.world.contacts = setOf(PhoneNumber(number))
        phone.show(call(number))
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        return phone
    }

    @Test
    fun captionsHearNothingUntilTheNoticeHasFinishedAndSaveNothing() = runTest {
        val phone = unrecorded()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Telling, phone.captions)
        assertEquals(RecordingUi.Off, phone.ui)
        assertTrue(phone.captioner.captured.isEmpty())
        assertEquals(1, phone.holds.held)

        phone.injector.playbacks.single().finish()
        runCurrent()
        assertEquals(CaptionsUi.On(recording = false, noticeGiven = true), phone.captions)
        assertEquals(RecordingUi.Off, phone.ui)
        assertEquals(1, phone.captioner.listeners)
        assertFalse(phone.listener.captioned.single().keeps)
        phone.captioner.hear(CallAudioChunk(ByteArray(640), 16_000))
        runCurrent()
        assertEquals(1, phone.listener.heard.size)

        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Off, phone.captions)
        assertEquals(0, phone.captioner.listeners)
        assertFalse(phone.listener.captioned.single().isActive)
        assertEquals(listOf(ID), phone.listener.closed)
        assertEquals(0, phone.holds.held)
        phone.show()
        runCurrent()
        // Nothing was saved, and nothing follows the call.
        assertTrue(phone.recorder.grants.isEmpty())
        assertTrue(phone.listener.begun.isEmpty())
        assertFalse(phone.recording.wasRecorded(ID))
        assertTrue(phone.over.isEmpty())
    }

    @Test
    fun captionsNeedNoNoticeOnlyWhereEverySideIsOneParty() = runTest {
        val phone = unrecorded(ONE_PARTY_NUMBER)
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertTrue(phone.injector.playbacks.isEmpty())
        assertEquals(CaptionsUi.On(recording = false, noticeGiven = false), phone.captions)
        assertTrue(phone.recorder.grants.isEmpty())
    }

    @Test
    fun captionsAreRefusedWhereTheRulesRefuseRecording() = runTest {
        val phone = unrecorded()
        phone.world.resolution = PlaceResolution.Certain(
            listOf(Place(PlaceId("sydney"), "Sydney", region = RegionCode("AU"))),
        )
        // The place is asked for again when the choices about places change.
        phone.world.saved.value = facts.copy(places = Reading.Value(emptyList()))
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        val shown = phone.captions as CaptionsUi.Blocked
        assertTrue(shown.reason is ConsentReason.RecordingOffRegion)
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.captioner.captured.isEmpty())
    }

    @Test
    fun captionsAreRefusedOnAPhoneThatCannotSpeakTheNotice() = runTest {
        val phone = unrecorded()
        phone.world.phone.value = proven.copy(speak = emptySet())
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Blocked(ConsentReason.CannotSpeakNotice), phone.captions)
        assertTrue(phone.captioner.captured.isEmpty())
    }

    @Test
    fun anEmergencyCallbackIsNeverCaptioned() = runTest {
        val phone = phone()
        phone.show(call(callback = true))
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Blocked(ConsentReason.EmergencyCall), phone.captions)
        assertTrue(phone.injector.playbacks.isEmpty())
        assertTrue(phone.captioner.captured.isEmpty())
    }

    @Test
    fun aRingingCallCannotBeCaptioned() = runTest {
        val phone = phone()
        phone.show(call(state = CallState.Ringing))
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Off, phone.captions)
    }

    @Test
    fun aCaptionNoticeThatFailsHearsNothingAndCanBeTriedAgain() = runTest {
        val phone = unrecorded()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        phone.injector.playbacks.single().finish(InjectResult.Interrupted)
        runCurrent()
        assertEquals(CaptionsUi.NoticeFailed, phone.captions)
        assertTrue(phone.captioner.captured.isEmpty())

        phone.recording.toggleCaptions(ID)
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.Telling, phone.captions)
        assertEquals(2, phone.injector.playbacks.size)
    }

    @Test
    fun aHeldCallIsToldAgainBeforeCaptionsGoOn() = runTest {
        val phone = unrecorded()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        phone.show(call(state = CallState.Holding))
        runCurrent()
        assertEquals(CaptionsUi.Waiting, phone.captions)
        assertEquals(0, phone.captioner.listeners)

        phone.show(call())
        runCurrent()
        assertEquals(CaptionsUi.Telling, phone.captions)
        assertEquals(0, phone.captioner.listeners)
        assertEquals(2, phone.injector.playbacks.size)
    }

    @Test
    fun recordingWhileCaptionedBeginsWithItsOwnNotice() = runTest {
        val phone = unrecorded()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()

        phone.recording.toggle(ID)
        runCurrent()
        // The captions' permission is gone before anything is saved.
        assertFalse(phone.listener.captioned.single().isActive)
        assertEquals(0, phone.captioner.listeners)
        assertEquals(RecordingUi.Telling, phone.ui)
        assertEquals(CaptionsUi.Telling, phone.captions)
        assertTrue(phone.recorder.grants.isEmpty())

        phone.injector.playbacks.last().finish()
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = true), phone.ui)
        assertEquals(CaptionsUi.On(recording = true, noticeGiven = true), phone.captions)
        assertTrue(phone.recorder.grants.single() !== phone.listener.captioned.single())
        assertEquals(1, phone.captioner.captured.size)

        // Stop stops all listening.
        phone.recording.toggle(ID)
        runCurrent()
        assertEquals(CaptionsUi.Off, phone.captions)
        assertEquals(RecordingUi.Stopped(hadRecorded = true), phone.ui)
        assertEquals(0, phone.recorder.running)
        assertEquals(2, phone.injector.playbacks.size)
    }

    @Test
    fun captionsOfARecordedCallShareItsCapture() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.On(recording = true, noticeGiven = true), phone.captions)
        assertEquals(1, phone.injector.playbacks.size)
        assertTrue(phone.captioner.captured.isEmpty())

        // Turning captions off leaves the recording alone.
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(RecordingUi.On(noticeGiven = true), phone.ui)
        assertEquals(1, phone.recorder.running)
    }

    @Test
    fun aRecordingThatEndsByItselfDoesNotTurnIntoCaptionsUnasked() = runTest {
        val phone = phone()
        phone.show(call())
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()

        phone.recorder.failure.complete(RecordingResult.Nothing(AudioFailure.Stalled))
        runCurrent()
        phone.recording.refresh()
        runCurrent()
        assertEquals(CaptionsUi.Stopped, phone.captions)
        assertEquals(1, phone.injector.playbacks.size)
        assertTrue(phone.captioner.captured.isEmpty())
    }

    @Test
    fun captionsNeedOnlyToHearTheOtherPerson() = runTest {
        val phone = unrecorded()
        phone.world.phone.value = proven.copy(record = emptySet())
        runCurrent()
        assertEquals(RecordingUi.Paused(RecordingPause.NotTested), phone.ui)
        phone.recording.toggleCaptions(ID)
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()
        assertEquals(CaptionsUi.On(recording = false, noticeGiven = true), phone.captions)
        assertEquals(RecordingUi.Paused(RecordingPause.NotTested), phone.ui)
        assertEquals(1, phone.captioner.listeners)

        // No longer proven: nothing is heard.
        phone.world.phone.value = proven.copy(record = emptySet(), hear = emptySet())
        runCurrent()
        assertEquals(CaptionsUi.Paused(RecordingPause.NotTested), phone.captions)
        assertEquals(0, phone.captioner.listeners)
    }

    @Test
    fun withoutAModelNoNoticeIsGivenForCaptions() = runTest {
        val phone = unrecorded()
        phone.world.captionModel.value = false
        runCurrent()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        assertEquals(CaptionsUi.NoModel, phone.captions)
        assertTrue(phone.injector.playbacks.isEmpty())

        phone.world.captionModel.value = true
        runCurrent()
        assertEquals(CaptionsUi.Telling, phone.captions)
    }

    @Test
    fun captionsThatCanWriteNoMoreStopListeningAndStayStopped() = runTest {
        val phone = unrecorded()
        phone.recording.toggleCaptions(ID)
        runCurrent()
        phone.injector.playbacks.single().finish()
        runCurrent()

        phone.listener.lose()
        runCurrent()
        assertEquals(CaptionsUi.Stopped, phone.captions)
        assertEquals(0, phone.captioner.listeners)
        assertFalse(phone.listener.captioned.single().isActive)
        phone.recording.refresh()
        runCurrent()
        assertEquals(1, phone.injector.playbacks.size)
    }
}
