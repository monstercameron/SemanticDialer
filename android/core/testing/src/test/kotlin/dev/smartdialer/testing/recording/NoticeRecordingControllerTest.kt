package dev.smartdialer.testing.recording

import dev.smartdialer.domain.data.TranscriptProof
import dev.smartdialer.domain.data.requireFor
import dev.smartdialer.domain.recording.CallAudioInjector
import dev.smartdialer.domain.recording.CallConditions
import dev.smartdialer.domain.recording.CallPhase
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.domain.recording.InjectResult
import dev.smartdialer.domain.recording.NoticeRecordingController
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingGrant
import dev.smartdialer.domain.recording.RecordingState
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.model.CallId
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class NoticeRecordingControllerTest {
    private val call = CallId("call")

    private class Rig(val test: TestScope, scope: CoroutineScope) {
        val injector = FakeCallAudioInjector()
        val voice = FakeNoticeAudio()
        var sinceConnected: Duration = Duration.ofSeconds(10)
        val controller = NoticeRecordingController(injector, voice, scope) {
            FakeConnectedAt.plus(sinceConnected)
        }

        fun run() = test.runCurrent()

        fun state(call: CallId = CallId("call")) = controller.state(call).value

        /** Connects the call and asks to record it. */
        fun begin(conditions: CallConditions = callConditions(), call: CallId = CallId("call")) {
            controller.update(call, conditions)
            controller.start(call)
            run()
        }

        fun finish(playback: Int = injector.playbacks.lastIndex, how: InjectResult = InjectResult.Played) {
            injector.playbacks[playback].finish(how)
            run()
        }

        fun grant(): RecordingGrant = (state() as RecordingState.Recording).grant
    }

    private fun rig(body: Rig.() -> Unit) = runTest(StandardTestDispatcher()) { Rig(this, backgroundScope).body() }

    private val held = callConditions(phase = CallPhase.Held)

    private fun Rig.assertNothingRecorded() {
        controller.end(call)
        assertEquals(RecordingState.Ended(emptyList()), state())
    }

    private fun withParties(conditions: CallConditions, vararg more: Party) = conditions.copy(
        consent = conditions.consent.copy(
            others = conditions.consent.others + more.map { RemoteParty(it, Reading.Value(null)) },
        ),
    )

    private fun atNeverRecordPlace(): CallConditions {
        val conditions = callConditions()
        val here = (conditions.consent.whereabouts as Reading.Value).value
        val gym = Place(PlaceId("gym"), "Gym", neverRecord = true)
        return conditions.copy(
            consent = conditions.consent.copy(whereabouts = Reading.Value(here.copy(places = here.places + gym))),
        )
    }

    // Asking and waiting.

    @Test
    fun nothingHappensUntilRecordingIsAskedFor() = rig {
        assertEquals(RecordingState.Idle, state())
        controller.update(call, callConditions())
        run()
        assertEquals(RecordingState.Idle, state())
        assertTrue(injector.playbacks.isEmpty())
    }

    @Test
    fun aStartBeforeTheCallConnectsWaits() = rig {
        controller.start(call)
        assertEquals(RecordingState.Waiting, state())
        controller.update(call, callConditions(phase = CallPhase.Connecting))
        assertEquals(RecordingState.Waiting, state())
        controller.update(call, callConditions(connectedAt = null))
        assertEquals(RecordingState.Waiting, state())
        controller.update(call, held)
        run()
        assertEquals(RecordingState.Waiting, state())
        assertTrue(injector.playbacks.isEmpty())

        controller.update(call, callConditions())
        run()
        assertTrue(state() is RecordingState.GivingNotice)
        assertEquals(1, injector.playbacks.size)
    }

    // Permissions that keep nothing, for captions.

    @Test
    fun aPermissionToOnlyHearNeedsNoNoticeAndKeepsNothing() = rig {
        controller.update(call, callConditions())
        controller.start(call, keeping = false)
        run()
        assertTrue(injector.playbacks.isEmpty())

        val grant = grant()
        assertFalse(grant.keeps)
        assertFalse(runCatching { TranscriptProof.LiveCall(grant).requireFor(call) { null } }.isSuccess)
        controller.end(call)
        // Nothing was allowed to be kept, so the call counts as not recorded.
        assertEquals(RecordingState.Ended(emptyList()), state())
    }

    @Test
    fun oneKindOfPermissionNeverBecomesTheOther() = rig {
        controller.update(call, callConditions())
        controller.start(call, keeping = false)
        run()
        val hearing = grant()
        assertFalse(hearing.keeps)

        controller.start(call)
        run()
        assertFalse(hearing.isActive)
        assertTrue(state() is RecordingState.GivingNotice)
        finish()
        val keeping = grant()
        assertTrue(keeping.keeps)

        controller.start(call, keeping = false)
        run()
        assertFalse(keeping.isActive)
        val hearingAgain = grant()
        assertFalse(hearingAgain.keeps)
        assertEquals(1, injector.playbacks.size)
    }

    @Test
    fun startingRecordingWhileHearingGivesItsOwnNotice() = rig {
        controller.update(call, callConditions())
        controller.start(call, keeping = false)
        run()
        assertFalse(grant().keeps)
        controller.start(call)
        run()
        assertTrue(state() is RecordingState.GivingNotice)
        assertEquals(1, injector.playbacks.size)
        finish()
        assertTrue(grant().keeps)
    }

    // The notice.

    @Test
    fun permissionComesOnlyAfterTheNoticeHasFinished() = rig {
        begin()
        assertTrue(state() is RecordingState.GivingNotice)
        assertEquals(listOf(FakeNoticeAudio.Request(call, NoticeOccasion.Recording, RECORDING_NOTICE)), voice.requests)

        sinceConnected = Duration.ofSeconds(14)
        finish()

        val grant = grant()
        assertTrue(grant.isActive)
        assertEquals(call, grant.call)
        val record = grant.consent as ConsentRecord.NoticeGiven
        assertEquals(Duration.ofSeconds(14), record.at)
        assertEquals(NoticeOccasion.Recording, record.occasion)
        assertEquals((state() as RecordingState.Recording).decision.sides, record.sides)
    }

    @Test
    fun aClockBehindTheConnectionNeverGivesANegativeTime() = rig {
        sinceConnected = Duration.ofSeconds(-5)
        begin()
        finish()
        assertEquals(Duration.ZERO, grant().consent.at)
    }

    @Test
    fun anyPlaybackShortOfPlayedLeavesNothing() {
        for (how in InjectResult.entries - InjectResult.Played) {
            rig {
                begin()
                finish(how = how)
                assertEquals(how.name, RecordingState.NoticeFailed, state())
                assertNothingRecorded()
            }
        }
    }

    @Test
    fun aPlaybackThatThrowsLeavesNothing() {
        for (cause in listOf(IllegalStateException("route lost"), CancellationException("timed out"))) {
            rig {
                begin()
                injector.playbacks[0].fail(cause)
                run()
                assertEquals(RecordingState.NoticeFailed, state())
                assertNothingRecorded()
            }
        }
    }

    @Test
    fun anInjectorThatNeverTookTheNoticeIsNotBelieved() = rig {
        injector.skipsAudio = true
        injector.immediate = InjectResult.Played
        begin()
        assertEquals(RecordingState.NoticeFailed, state())
        assertNothingRecorded()
    }

    @Test
    fun soundTooShortToBeTheNoticeIsNotBelieved() = rig {
        for (length in listOf(Duration.ZERO, Duration.ofMillis(900))) {
            voice.length = length
            begin()
            finish()
            assertEquals(RecordingState.NoticeFailed, state())
        }
        assertNothingRecorded()
    }

    @Test
    fun aVoiceThatFailsLeavesNothing() = runTest(StandardTestDispatcher()) {
        val controller = NoticeRecordingController(
            FakeCallAudioInjector(InjectResult.Played),
            { _, _, _ -> error("no voice model") },
            backgroundScope,
        ) { FakeConnectedAt }
        controller.update(call, callConditions())
        controller.start(call)
        runCurrent()
        assertEquals(RecordingState.NoticeFailed, controller.state(call).value)
    }

    @Test
    fun afterAFailureOnlyANewStartTriesAgain() = rig {
        begin()
        finish(how = InjectResult.Interrupted)
        controller.update(call, held)
        controller.update(call, callConditions())
        run()
        assertEquals(RecordingState.NoticeFailed, state())
        assertEquals(1, injector.playbacks.size)

        controller.start(call)
        run()
        finish()
        assertTrue(grant().isActive)
    }

    @Test
    fun losingTheScopeDuringTheNoticeLeavesNothing() = runTest(StandardTestDispatcher()) {
        for (startedFirst in listOf(true, false)) {
            val scope = CoroutineScope(StandardTestDispatcher(testScheduler) + SupervisorJob())
            val rig = Rig(this, scope)
            if (!startedFirst) scope.cancel()
            rig.begin()
            scope.cancel()
            rig.run()
            assertEquals(RecordingState.NoticeFailed, rig.state())
        }
    }

    @Test
    fun startingAgainDuringTheNoticeChangesNothing() = rig {
        begin()
        controller.start(call)
        controller.update(call, callConditions())
        run()
        assertEquals(1, injector.playbacks.size)
        assertFalse(injector.playbacks[0].cancelled)
    }

    // Stop, hold and end during the notice.

    @Test
    fun stoppingCancelsTheNoticeAndStartingBeginsItAgain() = rig {
        begin()
        controller.stop(call)
        run()
        assertEquals(RecordingState.Stopped, state())
        assertTrue(injector.playbacks[0].cancelled)
        finish(0)
        assertEquals(RecordingState.Stopped, state())

        controller.start(call)
        run()
        assertEquals(2, injector.playbacks.size)
        assertTrue(state() is RecordingState.GivingNotice)
        assertNothingRecorded()
    }

    @Test
    fun aCallEndingDuringTheNoticeLeavesNothing() = rig {
        begin()
        controller.end(call)
        run()
        assertTrue(injector.playbacks[0].cancelled)
        finish(0)
        assertEquals(RecordingState.Ended(emptyList()), state())
        assertFalse((state() as RecordingState.Ended).recorded)
    }

    @Test
    fun holdingCancelsTheNoticeAndResumingGivesItAgain() = rig {
        begin()
        controller.update(call, held)
        run()
        assertEquals(RecordingState.Waiting, state())
        assertTrue(injector.playbacks[0].cancelled)

        controller.update(call, callConditions())
        run()
        assertEquals(2, injector.playbacks.size)
        assertTrue(state() is RecordingState.GivingNotice)
    }

    /** The notice has played out, but the news arrives before the controller learns of it. */
    @Test
    fun whatHappensAsTheNoticeFinishesWins() {
        val events: List<Pair<Rig.() -> Unit, RecordingState>> = listOf(
            Pair({ controller.end(call) }, RecordingState.Ended(emptyList())),
            Pair({ controller.stop(call) }, RecordingState.Stopped),
            Pair({ controller.update(call, held) }, RecordingState.Waiting),
        )
        for ((event, expected) in events) {
            rig {
                begin()
                injector.playbacks[0].finish()
                event()
                run()
                assertEquals(expected, state())
                assertNothingRecorded()
            }
        }
    }

    @Test
    fun anInjectorThatIgnoresCancellationStillGetsNoPermission() {
        val events: List<Rig.() -> Unit> = listOf(
            { controller.end(call) },
            { controller.stop(call) },
            { controller.update(call, held) },
            { controller.update(call, atNeverRecordPlace()) },
        )
        for (event in events) {
            rig {
                injector.ignoresCancellation = true
                begin()
                event()
                finish(0)
                assertFalse(state() is RecordingState.Recording)
                assertNothingRecorded()
            }
        }
    }

    @Test
    fun anOldNoticeCannotVouchForANewOne() = rig {
        injector.ignoresCancellation = true
        begin()
        controller.stop(call)
        controller.start(call)
        run()
        finish(0)
        assertTrue(state() is RecordingState.GivingNotice)
        finish(1)
        assertTrue(grant().isActive)
        controller.end(call)
        assertEquals(1, (state() as RecordingState.Ended).consent.size)
    }

    // Changes during the notice.

    @Test
    fun matchingTheNumberToAContactIsNoChange() = rig {
        val grant = record()
        val conditions = callConditions()
        val matched = Party.Known(PhoneNumber(EVERYONE_NUMBER), PersonId("ada"))
        val others = listOf(RemoteParty(matched, Reading.Value(null)))
        controller.update(call, conditions.copy(consent = conditions.consent.copy(others = others)))
        run()
        assertTrue(grant.isActive)
        assertEquals(1, injector.playbacks.size)
    }

    @Test
    fun anotherPersonJoiningStartsTheNoticeAgain() {
        val joiners = listOf(Party.Hidden, (callConditions().consent.others[0].party))
        for (joiner in joiners) {
            rig {
                begin()
                controller.update(call, withParties(callConditions(), joiner))
                run()
                assertEquals(2, injector.playbacks.size)
                assertTrue(injector.playbacks[0].cancelled)
                assertTrue(state() is RecordingState.GivingNotice)
            }
        }
    }

    @Test
    fun aChangeThatForbidsRecordingStopsTheNotice() {
        val changes = listOf(
            atNeverRecordPlace() to ConsentReason.NeverRecordPlace::class,
            callConditions(canSpeakNotice = false) to ConsentReason.CannotSpeakNotice::class,
            callConditions().let { it.copy(consent = it.consent.copy(settings = Reading.Unreadable)) } to
                ConsentReason.Unreadable::class,
            callConditions().let { it.copy(consent = it.consent.copy(emergency = true)) } to
                ConsentReason.EmergencyCall::class,
        )
        for ((changed, reason) in changes) {
            rig {
                begin()
                controller.update(call, changed)
                run()
                val blocked = state() as RecordingState.Blocked
                assertEquals(reason, blocked.decision.reason::class)
                assertTrue(injector.playbacks[0].cancelled)
                assertNothingRecorded()
            }
        }
    }

    // The number needs everyone's consent and the contact's region is unknown: the stricter choice wins for recording.
    @Test
    fun doNotRecordForOneSideStopsRecordingWhileEphemeralCaptionsStayAllowed() {
        rig {
            val base = callConditions(settings = RecordingRuleSettings(unknown = ConsentAction.Off))
            val other = base.consent.others.single().copy(setRegion = Reading.Value(RegionCode("ZZ")))
            controller.update(call, base.copy(consent = base.consent.copy(others = listOf(other))))
            controller.start(call, keeping = true)
            run()
            val blocked = state() as RecordingState.Blocked
            assertEquals(ConsentReason.SomeoneUnknown, blocked.decision.reason)
            assertTrue(injector.playbacks.isEmpty())
            assertNothingRecorded()
        }
        rig {
            val base = callConditions(settings = RecordingRuleSettings(unknown = ConsentAction.Off))
            val other = base.consent.others.single().copy(setRegion = Reading.Value(RegionCode("ZZ")))
            controller.update(call, base.copy(consent = base.consent.copy(others = listOf(other))))
            controller.start(call, keeping = false)
            run()
            assertFalse(grant().keeps)
            assertTrue(injector.playbacks.isEmpty())
        }
    }

    // Without a notice.

    @Test
    fun aOnePartyCallRecordsAtOnceAndSaysSo() = rig {
        begin(callConditions(ONE_PARTY_NUMBER, canSpeakNotice = false))
        assertTrue(injector.playbacks.isEmpty())
        val record = grant().consent as ConsentRecord.NoNotice
        assertEquals(Duration.ofSeconds(10), record.at)
    }

    @Test
    fun aOnePartyCallBecomingStrictWithdrawsPermissionAndGivesTheNotice() = rig {
        begin(callConditions(ONE_PARTY_NUMBER))
        val quiet = grant()
        controller.update(call, callConditions(EVERYONE_NUMBER))
        run()
        assertFalse(quiet.isActive)
        assertTrue(state() is RecordingState.GivingNotice)
    }

    // Blocked.

    @Test
    fun aBlockedStartStaysBlockedUntilAskedAgain() = rig {
        begin(callConditions(canSpeakNotice = false))
        assertEquals(ConsentAction.Off, (state() as RecordingState.Blocked).decision.action)
        controller.update(call, callConditions())
        run()
        assertTrue(state() is RecordingState.Blocked)
        assertTrue(injector.playbacks.isEmpty())

        controller.start(call)
        run()
        assertTrue(state() is RecordingState.GivingNotice)
    }

    @Test
    fun doNotRecordBlocks() = rig {
        begin(callConditions(settings = RecordingRuleSettings(everyone = ConsentAction.Off)))
        assertTrue(state() is RecordingState.Blocked)
        assertNothingRecorded()
    }

    // While recording.

    private fun Rig.record(): RecordingGrant {
        begin()
        finish()
        return grant()
    }

    @Test
    fun stoppingWithdrawsPermissionForGood() = rig {
        val first = record()
        controller.stop(call)
        assertFalse(first.isActive)
        assertEquals(RecordingState.Stopped, state())

        controller.start(call)
        run()
        assertTrue(state() is RecordingState.GivingNotice)
        finish()
        assertFalse(first.isActive)
        assertTrue(grant().isActive)
    }

    @Test
    fun holdingWithdrawsPermissionAndResumingNeedsANewNotice() = rig {
        val first = record()
        controller.update(call, held)
        assertFalse(first.isActive)
        assertEquals(RecordingState.Waiting, state())

        controller.update(call, callConditions())
        run()
        assertTrue(state() is RecordingState.GivingNotice)
        finish()
        controller.end(call)
        assertEquals(2, (state() as RecordingState.Ended).consent.size)
    }

    @Test
    fun aNewParticipantWithdrawsPermission() = rig {
        val first = record()
        controller.update(call, withParties(callConditions(), Party.Hidden))
        run()
        assertFalse(first.isActive)
        assertTrue(state() is RecordingState.GivingNotice)
        finish()
        val second = grant()

        // One more withheld number is still one more person.
        controller.update(call, withParties(callConditions(), Party.Hidden, Party.Hidden))
        run()
        assertFalse(second.isActive)
        assertTrue(state() is RecordingState.GivingNotice)
    }

    @Test
    fun aForbiddingChangeWithdrawsPermission() = rig {
        val grant = record()
        controller.update(call, atNeverRecordPlace())
        assertFalse(grant.isActive)
        assertTrue(state() is RecordingState.Blocked)
    }

    @Test
    fun anUnchangedReportOrAnotherStartKeepsTheRecording() = rig {
        val grant = record()
        controller.update(call, callConditions())
        controller.start(call)
        controller.start(call, NoticeOccasion.Screening)
        run()
        assertTrue(grant === grant())
        assertTrue(grant.isActive)
        assertEquals(1, injector.playbacks.size)
    }

    @Test
    fun endingWithdrawsPermissionAndKeepsTheRecord() = rig {
        val grant = record()
        controller.end(call)
        assertFalse(grant.isActive)
        val ended = state() as RecordingState.Ended
        assertTrue(ended.recorded)
        assertEquals(listOf(grant.consent), ended.consent)
    }

    @Test
    fun nothingHappensAfterTheCallHasEnded() = rig {
        controller.end(call)
        controller.update(call, callConditions(ONE_PARTY_NUMBER))
        controller.start(call)
        controller.stop(call)
        controller.end(call)
        run()
        assertEquals(RecordingState.Ended(emptyList()), state())
        assertTrue(injector.playbacks.isEmpty())
    }

    @Test
    fun stoppingWithNothingRunningIsRemembered() = rig {
        controller.stop(call)
        controller.update(call, callConditions())
        run()
        assertEquals(RecordingState.Stopped, state())
        assertTrue(injector.playbacks.isEmpty())
    }

    // The assistant.

    @Test
    fun theAssistantGivesTheNoticeEvenWhereNoneIsNeeded() {
        for (occasion in listOf(NoticeOccasion.Screening, NoticeOccasion.TakingMessage)) {
            rig {
                controller.update(call, callConditions(ONE_PARTY_NUMBER))
                controller.start(call, occasion)
                run()
                assertTrue(state() is RecordingState.GivingNotice)
                // Pressing Record meanwhile neither restarts nor drops the notice.
                controller.start(call)
                controller.update(call, callConditions(ONE_PARTY_NUMBER))
                run()
                assertEquals(1, injector.playbacks.size)
                finish()
                assertEquals(occasion, (grant().consent as ConsentRecord.NoticeGiven).occasion)
            }
        }
    }

    @Test
    fun theAssistantTakingOverASilentRecordingGivesTheNotice() = rig {
        begin(callConditions(ONE_PARTY_NUMBER))
        val quiet = grant()
        controller.start(call, NoticeOccasion.Screening)
        run()
        assertFalse(quiet.isActive)
        assertTrue(state() is RecordingState.GivingNotice)
    }

    @Test
    fun callsDoNotAffectEachOther() = rig {
        val other = CallId("other")
        begin()
        begin(call = other)
        controller.end(other)
        finish(0)
        assertTrue(grant().isActive)
        assertEquals(RecordingState.Ended(emptyList()), state(other))
    }

    // Code that reacts at once, on the same thread.

    private class Immediate(scope: CoroutineScope, result: InjectResult? = InjectResult.Played) {
        val injector = FakeCallAudioInjector(result)
        val controller = NoticeRecordingController(injector, FakeNoticeAudio(), scope) { FakeConnectedAt }
    }

    private fun immediately(body: suspend TestScope.(CoroutineScope) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        body(backgroundScope)
    }

    @Test
    fun aNoticeThatFinishesAtOnceIsHandled() = immediately { scope ->
        val rig = Immediate(scope)
        rig.controller.update(call, callConditions())
        rig.controller.start(call)
        assertTrue(rig.controller.state(call).value is RecordingState.Recording)
    }

    @Test
    fun anObserverMayStopAsSoonAsTheNoticeBegins() = immediately { scope ->
        val rig = Immediate(scope)
        scope.launch {
            rig.controller.state(call).collect {
                if (it is RecordingState.GivingNotice) rig.controller.stop(call)
            }
        }
        rig.controller.update(call, callConditions())
        rig.controller.start(call)
        assertEquals(RecordingState.Stopped, rig.controller.state(call).value)
        assertTrue(rig.injector.playbacks.isEmpty())
    }

    @Test
    fun anObserverMayEndTheCallAsPermissionIsWithdrawn() = immediately { scope ->
        val rig = Immediate(scope)
        rig.controller.update(call, callConditions())
        rig.controller.start(call)
        val grant = (rig.controller.state(call).value as RecordingState.Recording).grant
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            grant.active.collect { if (!it) rig.controller.end(call) }
        }
        // This change would otherwise start a new notice.
        rig.controller.update(call, withParties(callConditions(), Party.Hidden))
        assertEquals(RecordingState.Ended(listOf(grant.consent)), rig.controller.state(call).value)
        assertEquals(1, rig.injector.playbacks.size)
    }

    // Real threads.

    @Test
    fun noGrantSurvivesARaceBetweenFinishingAndEnding() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
        val injector = CallAudioInjector { _, audio ->
            audio.collect()
            InjectResult.Played
        }
        val controller = NoticeRecordingController(injector, FakeNoticeAudio(), scope) { FakeConnectedAt }
        val grants = java.util.concurrent.ConcurrentLinkedQueue<RecordingGrant>()
        val jobs = List(2_000) { index ->
            val id = CallId("call-$index")
            controller.update(id, callConditions())
            val observer = scope.launch(Dispatchers.Unconfined) {
                controller.state(id).collect { if (it is RecordingState.Recording) grants += it.grant }
            }
            controller.start(id)
            scope.launch { controller.end(id) } to observer
        }
        jobs.forEach { (ending, observer) ->
            ending.join()
            observer.cancel()
        }
        scope.cancel()
        for (index in 0 until 2_000) {
            val ended = controller.state(CallId("call-$index")).value as RecordingState.Ended
            assertTrue(ended.consent.size <= 1)
        }
        assertTrue(grants.none { it.isActive })
    }
}
