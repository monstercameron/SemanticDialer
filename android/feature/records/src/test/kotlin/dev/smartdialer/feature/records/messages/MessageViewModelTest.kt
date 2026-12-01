package dev.smartdialer.feature.records.messages

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.telecom.PlaceBlocker
import dev.smartdialer.domain.telecom.PlaceResult
import dev.smartdialer.feature.records.FakeActions
import dev.smartdialer.feature.records.FakeTelecom
import dev.smartdialer.feature.records.MainDispatcherRule
import dev.smartdialer.feature.records.common.ActionOutcome
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.feature.records.message
import dev.smartdialer.feature.records.player.SimulatedPlayer
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

@OptIn(ExperimentalCoroutinesApi::class)
class MessageViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val data = FakeRepositories()
    private val telecom = FakeTelecom()
    private val actions = FakeActions()
    private val deletions by lazy { MessageDeletions(data.messages) }

    private fun TestScope.model(
        id: String?,
        inFront: Boolean = true,
        origin: DataOrigin = DataOrigin.Sample,
    ): MessageViewModel {
        val model = MessageViewModel(
            id = id?.let(::MessageId),
            messages = data.messages,
            contacts = data.contacts,
            prefs = data.personPrefs,
            telecom = telecom,
            actions = actions,
            deletions = deletions,
            capability = flowOf(CapabilityState.Available),
            origin = origin,
            players = ::SimulatedPlayer,
        )
        model.setFront(inFront)
        backgroundScope.launch { model.state.collect {} }
        runCurrent()
        return model
    }

    private val MessageViewModel.shown: Shown? get() = state.value.load.valueOrNull

    private val MessageViewModel.shownId: String?
        get() = (shown as? Shown.One)?.item?.message?.id?.value

    private suspend fun unread(id: String) = data.messages.message(MessageId(id)).first()?.unread

    @Test
    fun openingAMessageMarksItRead() = runTest(main.dispatcher) {
        data.messages.put(message("one"))

        model("one")

        assertEquals(false, unread("one"))
    }

    @Test
    fun aMessageInAPaneBesideTheListStaysUnread() = runTest(main.dispatcher) {
        data.messages.put(message("one"))

        val model = model("one", inFront = false)
        assertEquals(true, unread("one"))

        model.playPause()
        runCurrent()
        assertEquals(false, unread("one"))
        model.playPause()
    }

    @Test
    fun aMissingMessageIsNeverReplacedByAnother() = runTest(main.dispatcher) {
        data.messages.put(message("other"))

        assertEquals(Shown.Gone, model("missing").shown)
        assertEquals(true, unread("other"))
    }

    @Test
    fun aPaneWithoutAChoiceShowsTheNewest() = runTest(main.dispatcher) {
        data.messages.put(message("old", minutesAgo = 5))
        data.messages.put(message("new"))

        assertEquals("new", model(null, inFront = false).shownId)
        assertEquals("new", model("missing", inFront = false).shownId)
    }

    @Test
    fun withNoMessagesThePageIsEmpty() = runTest(main.dispatcher) {
        assertEquals(Shown.Empty, model(null).shown)
    }

    @Test
    fun deletingWaitsForUndo() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val model = model("one")

        assertTrue(model.delete(Duration.ofSeconds(5)))
        runCurrent()
        assertEquals(Shown.Gone, model.shown)
        assertEquals(MessageId("one"), deletions.state.value.undoable)

        advanceTimeBy(5_001)
        runCurrent()
        assertEquals(null, data.messages.message(MessageId("one")).first())
    }

    @Test
    fun playingMovesThePositionAndLeavingStopsIt() = runTest(main.dispatcher) {
        data.messages.put(message("one"))
        val model = model("one")
        assertEquals(Duration.ofSeconds(30), model.playback.value.duration)

        model.playPause()
        advanceTimeBy(2_001)
        assertEquals(Duration.ofSeconds(2), model.playback.value.position)

        model.hidden()
        advanceTimeBy(2_000)
        assertFalse(model.playback.value.playing)
        assertEquals(Duration.ofSeconds(2), model.playback.value.position)
    }

    @Test
    fun aRealMessageWithoutAudioHasNothingToPlay() = runTest(main.dispatcher) {
        data.messages.put(message("one"))

        val model = model("one", origin = DataOrigin.Real)

        assertFalse((model.shown as Shown.One).hasAudio)
    }

    @Test
    fun callingBackASampleOpensThePretendCall() = runTest(main.dispatcher) {
        data.messages.put(message("one", number = "+15550142"))
        val model = model("one")
        var previews = 0

        model.callBack { previews++ }
        runCurrent()

        assertEquals(listOf("+15550142"), telecom.placed.map { it.raw })
        assertEquals(1, previews)
    }

    @Test
    fun callingBackUsesTheSimSavedForTheSender() = runTest(main.dispatcher) {
        data.personPrefs.update(PersonId.ofNumber(PhoneNumber("+14155550142"))) { it.copy(sim = SimId("work")) }
        data.messages.put(message("one", number = "4155550142"))
        val model = model("one", origin = DataOrigin.Real)

        model.callBack {}
        runCurrent()

        assertEquals(listOf<SimId?>(SimId("work")), telecom.placedSims)
        assertEquals(null, model.notice.value)
    }

    @Test
    fun aCallThatMayNotBeMadeIsExplained() = runTest(main.dispatcher) {
        telecom.placeResult = PlaceResult.NotAllowed(PlaceBlocker.NotDefaultDialer)
        data.messages.put(message("one"))
        val model = model("one", origin = DataOrigin.Real)
        var previews = 0

        model.callBack { previews++ }
        runCurrent()

        assertEquals(Notice.NotDefaultDialer, model.notice.value)
        assertEquals(0, previews)
    }

    @Test
    fun textingOpensTheMessagingAppOrSaysWhyNot() = runTest(main.dispatcher) {
        data.messages.put(message("one", number = "+15550142"))
        val model = model("one")

        model.text()
        assertEquals(listOf("text +15550142"), actions.asked)
        assertEquals(null, model.notice.value)

        actions.outcome = ActionOutcome.Simulated
        model.text()
        assertEquals(Notice.TextPreview, model.notice.value)

        actions.outcome = ActionOutcome.Unavailable
        model.text()
        assertEquals(Notice.NoMessagingApp, model.notice.value)
    }
}
