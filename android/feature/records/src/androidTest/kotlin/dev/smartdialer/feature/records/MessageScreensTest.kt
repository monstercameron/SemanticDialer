package dev.smartdialer.feature.records

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.messages.MessageDeletions
import dev.smartdialer.feature.records.messages.MessageScreen
import dev.smartdialer.feature.records.messages.MessageViewModel
import dev.smartdialer.feature.records.messages.MessagesScreen
import dev.smartdialer.feature.records.messages.MessagesViewModel
import dev.smartdialer.feature.records.player.SimulatedPlayer
import dev.smartdialer.model.MessageId
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MessageScreensTest : RecordsScreenTestBase() {
    private val navigator = navigator(Page.Home, Page.Messages)

    private fun showList(capability: CapabilityState = CapabilityState.Available) {
        val deletions = MessageDeletions(data.messages)
        val model = MessagesViewModel(
            data.messages,
            data.contacts,
            QuietPhone(),
            deletions,
            flowOf(capability),
            DataOrigin.Real,
        )
        show { MessagesScreen(model, deletions, navigator, PageOptions()) }
    }

    private fun showMessage(id: String) {
        navigator.open(Destination.Message(MessageId(id)))
        val deletions = MessageDeletions(data.messages)
        val model = MessageViewModel(
            id = MessageId(id),
            messages = data.messages,
            contacts = data.contacts,
            prefs = data.personPrefs,
            telecom = QuietPhone(),
            actions = QuietActions,
            deletions = deletions,
            capability = flowOf(CapabilityState.Available),
            origin = DataOrigin.Real,
            players = ::SimulatedPlayer,
        )
        show { MessageScreen(model, navigator, PageOptions()) }
    }

    @Test
    fun anUnreadMessageSaysSoAndOpens() {
        addMessage("one", "Please call back")
        showList()
        waitForText("Please call back")

        compose.onNodeWithText("Please call back")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Unread"))
            .performClick()

        assertEquals(Destination.Message(MessageId("one")), navigator.route.destination)
    }

    @Test
    fun theListPassesAccessibilityChecks() {
        addMessage("one", "Please call back")
        showList()
        waitForText("Please call back")

        checkAccessibility()
    }

    @Test
    fun aFeatureThatIsNotEnabledSaysSoAndOffersASample() {
        showList(CapabilityState.NotEnabled)
        waitForText("Not enabled yet")

        compose.onNodeWithText("See a sample").performClick()

        assertEquals(DataOrigin.Sample, navigator.route.origin)
    }

    @Test
    fun playingChangesTheButton() {
        addMessage("one", "Please call back")
        showMessage("one")
        waitForDescription("Play")

        compose.onNodeWithContentDescription("Play").performClick()

        compose.onNodeWithContentDescription("Pause").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause").performClick()
    }

    @Test
    fun deletingGoesBack() {
        addMessage("one", "Please call back")
        showMessage("one")
        waitForDescription("Delete")

        compose.onNodeWithContentDescription("Delete").performClick()
        compose.waitForIdle()

        assertEquals(Page.Messages, navigator.current)
    }

    @Test
    fun aMessagePassesAccessibilityChecks() {
        addMessage("one", "Please call back")
        showMessage("one")
        waitForText("Please call back")

        checkAccessibility()
    }
}
