package dev.smartdialer

import dev.smartdialer.domain.data.DataOrigin.Real
import dev.smartdialer.domain.data.DataOrigin.Sample
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.RuleId
import dev.smartdialer.sample.SampleRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SampleRouteBridgeTest {
    private val app = AppState()
    private val bridge = SampleRouteBridge { app }

    @Test
    fun theIdsAreThoseTheSampleRepositoriesKnow() = runTest {
        val sample =
            SampleRepositories(app, TestTimeSource(testScheduler), UnconfinedTestDispatcher(testScheduler)).repositories
        app.person = "Ada Okafor"
        val contact = bridge.destination(Page.Contact, Sample) as Destination.Contact
        assertEquals("Ada Okafor", sample.contacts.person(contact.person!!).first()?.name)

        app.callId = "hana"
        val notes = bridge.destination(Page.CallNotes, Sample) as Destination.CallNotes
        assertNotNull(sample.notes.notes(notes.call!!).first())

        app.person = "Gus Lindqvist"
        val message = bridge.destination(Page.Message, Sample) as Destination.Message
        assertNotNull(sample.messages.message(message.message!!).first())
    }

    @Test
    fun everyDestinationReadBackIsTheOneWritten() {
        app.person = "Hana Sato"
        app.callId = "hana"
        app.endedCallId = "hana"
        app.soundTarget = "Mom"
        app.patternId = "pulse"
        app.placeId = "home"
        app.settings.editingRuleId = 2
        app.dialRequest = "5550134"
        Page.entries.forEach { page ->
            val read = bridge.destination(page, Sample)
            val fresh = AppState()
            SampleRouteBridge { fresh }.apply(read, Sample)
            assertEquals(read, SampleRouteBridge { fresh }.destination(page, Sample))
        }
    }

    @Test
    fun builtInMelodiesHaveNoSamplePrefix() {
        app.patternId = "pulse"
        assertEquals(Destination.VibrationEditor(PatternId("pulse")), bridge.destination(Page.VibrationEditor, Sample))
        app.patternId = "mine"
        assertEquals(
            Destination.VibrationEditor(PatternId("sample:mine")),
            bridge.destination(Page.VibrationEditor, Sample),
        )
    }

    @Test
    fun applyingWritesTheOldChoices() {
        bridge.apply(Destination.CallNotes(CallId("sample:delivery")), Sample)
        assertEquals("delivery", app.callId)
        bridge.apply(Destination.Message(MessageId("sample:message-Gus Lindqvist")), Sample)
        assertEquals("Gus Lindqvist", app.person)
        bridge.apply(Destination.Rule(RuleId("sample:rule-3")), Sample)
        assertEquals(3, app.settings.editingRuleId)
        bridge.apply(Destination.Rule(), Sample)
        assertNull(app.settings.editingRuleId)
    }

    @Test
    fun nothingChosenLeavesTheChoiceButANewItemClearsIt() {
        app.person = "Mom"
        app.placeId = "home"
        bridge.apply(Destination.Contact(), Sample)
        bridge.apply(Destination.PlaceEditor(), Sample)
        assertEquals("Mom", app.person)
        assertNull(app.placeId)
    }

    @Test
    fun aTakenDialRequestIsNotGivenAgain() {
        app.dialRequest = "5550134"
        bridge.apply(Destination.Keypad(), Sample)
        assertNull(app.dialRequest)
    }

    @Test
    fun realRoutesDoNotTouchSampleState() {
        val before = app.callId
        bridge.apply(Destination.CallNotes(CallId("real-call")), Real)
        assertEquals(before, app.callId)
        assertEquals(Destination.Contact(), bridge.destination(Page.Contact, Real))
    }
}
