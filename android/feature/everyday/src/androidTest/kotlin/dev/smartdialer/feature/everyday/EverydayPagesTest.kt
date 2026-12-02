package dev.smartdialer.feature.everyday

import android.content.ClipboardManager
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isPopup
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.then
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.PersonId
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.isolateLtr
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Each page drawn over fakes, with Google's accessibility checks on what it shows. */
@RunWith(AndroidJUnit4::class)
class EverydayPagesTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun filled() = PageHarness(runBlocking<FakeRepositories> { filledRepositories() })

    private fun show(harness: PageHarness, destination: Destination, shown: String) {
        harness.show(compose, destination)
        waitFor(shown)
    }

    private fun scrollTo(text: String) {
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text))
    }

    private fun waitFor(text: String) {
        // The first reads, and the pause before a search, take a moment.
        compose.waitUntil(timeoutMillis = 5_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun checkAccessibility() {
        compose.enableAccessibilityChecks()
        compose.onRoot().tryPerformAccessibilityChecks()
    }

    @Test
    fun home() {
        show(filled(), Destination.of(Page.Home), "Favorites")

        compose.onNodeWithText("Favorites").assert(heading)
        compose.onNodeWithText("Today").assert(heading)
        compose.onNodeWithContentDescription("Contacts and settings").assertIsDisplayed()
        checkAccessibility()
    }

    @Test
    fun homeAsksForThePermissionItNeeds() {
        val fix = Fix.GrantPermissions(setOf("android.permission.READ_CALL_LOG"))
        val paused = CapabilityState.Paused(PauseReason.PermissionMissing, fix)
        val harness = PageHarness(FakeRepositories(), FakeFeatureRegistry(mapOf(FeatureId.Recents to paused)))
        show(harness, Destination.of(Page.Home), "Allow permission")
        checkAccessibility()

        compose.onNodeWithText("Allow permission").performClick()

        assertEquals(listOf<Fix>(fix), harness.fixes)
    }

    @Test
    fun contacts() {
        show(filled(), Destination.of(Page.Contacts), "Ada Okafor")

        compose.onNodeWithText("A").assert(heading)
        compose.onNodeWithContentDescription("New contact").assertIsDisplayed()
        checkAccessibility()
    }

    @Test
    fun contact() {
        show(filled(), Destination.Contact(ADA.id), "Ada Okafor")

        compose.onNodeWithContentDescription("Favorite").assertIsDisplayed()
        checkAccessibility()
        scrollTo("SIM for calls")
        compose.onNodeWithText("SIM for calls").performClick()
        // The row behind the dialog says the same words, so look inside the dialog.
        compose.onNode(hasText("Phone default") and hasAnyAncestor(isDialog()))
            .assertIsDisplayed()
            .assertIsSelected()
    }

    @Test
    fun realContactEmailIsShownWhenPresent() {
        val harness = filled()
        val address = "ada@example.com"
        harness.data.contacts.put(ADA.copy(emails = listOf(address)))
        show(harness, Destination.Contact(ADA.id), ADA.name)

        scrollTo(isolateLtr(address))
        compose.onNodeWithText(isolateLtr(address)).assertIsDisplayed()
    }

    @Test
    fun duplicateConfirmationUsesSpanishConjunctionsInARightToLeftLayout() {
        val names = listOf("ليلى", "Ada", "Irene")
        val contacts = listOf(ADA, BEN, ADA.copy(id = PersonId("irene")))
            .zip(names) { contact, name -> contact.copy(name = name) }
        val phrase = "${isolate("ليلى")}, ${isolate("Ada")} e ${isolate("Irene")}"
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.Locales(LocaleList("es-ES")) then
                    DeviceConfigurationOverride.LayoutDirection(LayoutDirection.Rtl),
            ) {
                SmartDialerTheme {
                    DuplicatesDialog(listOf(contacts), onMerge = {}, onDismiss = {})
                }
            }
        }

        compose.onNodeWithText(phrase).performClick()
        val confirmation = compose.onNodeWithText("$phrase pasan a ser un solo contacto.", substring = true)
        confirmation.assertIsDisplayed()
        assertEquals(LayoutDirection.Rtl, confirmation.fetchSemanticsNode().layoutInfo.layoutDirection)
    }

    @Test
    fun search() {
        val harness = filled()
        show(harness, Destination.of(Page.Search), "2 contacts")

        compose.onNode(hasSetTextAction()).performTextInput("alva")
        waitFor("1 contact")

        compose.onNodeWithText("Ben Alvarez").assertIsDisplayed()
        checkAccessibility()
    }

    @Test
    fun historyIsDeletedOnlyAfterAskingFirst() {
        val harness = filled()
        show(harness, Destination.History(BEN.id), "Ben Alvarez")
        checkAccessibility()

        scrollTo("Delete history")
        compose.onNodeWithText("Delete history").performClick()
        compose.onNodeWithText("Delete history?").assertIsDisplayed()
        compose.onNodeWithText("Delete").performClick()
        compose.waitForIdle()

        val left = runBlocking { harness.data.callLog.calls(limit = 10).first() }
        assertEquals(listOf("recorded"), left.map { it.id.value })
    }

    @Test
    fun historyMoreMenuOffersContactCopyAndDelete() {
        val harness = filled()
        show(harness, Destination.History(BEN.id), "Ben Alvarez")

        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Copy number").assertIsDisplayed().performClick()
        compose.waitForIdle()
        val copied = compose.activity.getSystemService(ClipboardManager::class.java)
            ?.primaryClip?.getItemAt(0)?.text?.toString()
        assertEquals(BEN.numbers.single().number.raw.filter(Char::isDigit), copied?.filter(Char::isDigit))

        compose.onNodeWithContentDescription("More").performClick()
        compose.onNode(hasText("Delete history") and hasAnyAncestor(isPopup())).assertIsDisplayed().performClick()
        compose.onNodeWithText("Delete history?").assertIsDisplayed()
    }
}
