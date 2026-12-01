package dev.smartdialer.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Every settings page passes the accessibility checks, as a sample and as a real page. */
@RunWith(AndroidJUnit4::class)
class SettingsAccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun check(page: Page, origin: DataOrigin = DataOrigin.Sample) {
        val harness = SettingsPageHarness(origin)
        if (origin == DataOrigin.Sample) {
            val rule = CallRule(RuleId("a"), RuleMatch.NotInContacts, RuleAction.Block)
            val config = BlockingConfig(listOf(rule), listOf(PhoneNumber("2125550199")))
            runBlocking { harness.data.rules.save(config) }
        }
        harness.show(compose, page)
        compose.waitForIdle()
        compose.checkAccessibility()
    }

    @Test
    fun settings() = check(Page.Settings)

    @Test
    fun setup() = check(Page.Setup)

    @Test
    fun blocking() = check(Page.Blocking)

    @Test
    fun rule() = check(Page.Rule)

    @Test
    fun screening() = check(Page.ScreeningSettings)

    @Test
    fun takeMessage() = check(Page.TakeMessage)

    @Test
    fun recording() = check(Page.RecordingSettings)

    @Test
    fun offlineData() = check(Page.OfflineData)

    @Test
    fun gestures() = check(Page.Gestures)

    @Test
    fun appearance() = check(Page.Appearance)

    @Test
    fun realSettings() = check(Page.Settings, DataOrigin.Real)

    @Test
    fun realNotEnabledPage() = check(Page.Blocking, DataOrigin.Real)

    @Test
    fun realOfflineData() = check(Page.OfflineData, DataOrigin.Real)
}
