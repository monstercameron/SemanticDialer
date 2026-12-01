package dev.smartdialer.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.settings.appearance.AppearancePage
import dev.smartdialer.feature.settings.assistant.RecordingSettingsPage
import dev.smartdialer.feature.settings.assistant.ScreeningSettingsPage
import dev.smartdialer.feature.settings.assistant.TakeMessagePage
import dev.smartdialer.feature.settings.blocking.BlockingPage
import dev.smartdialer.feature.settings.data.OfflineDataPage
import dev.smartdialer.feature.settings.gestures.GesturesPage
import dev.smartdialer.feature.settings.home.SettingsHomePage
import dev.smartdialer.feature.settings.rule.RulePage
import dev.smartdialer.feature.settings.setup.SetupPage
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * Draws every page whose area is Settings. It takes the data of [page] from what the app provides
 * for its route (`core:ui` `nav/Locals.kt`), and what `core:domain` has no interface for from
 * [dev.smartdialer.feature.settings.ports.LocalSettingsPorts].
 */
@Composable
fun SettingsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    // Whatever a page remembers belongs to its route, such as the rule an editor was opened for.
    key(LocalRoute.current.key) {
        when (page) {
            Page.Setup -> SetupPage(navigator, modifier)

            Page.Settings -> SettingsHomePage(navigator, modifier)

            Page.Blocking -> BlockingPage(navigator, modifier)

            Page.Rule -> RulePage(navigator, modifier)

            Page.ScreeningSettings -> ScreeningSettingsPage(navigator, modifier)

            Page.TakeMessage -> TakeMessagePage(navigator, modifier)

            Page.RecordingSettings -> RecordingSettingsPage(navigator, modifier)

            Page.OfflineData -> OfflineDataPage(navigator, modifier)

            Page.Gestures -> GesturesPage(navigator, modifier)

            Page.Appearance -> AppearancePage(navigator, modifier)

            // Pages of other areas never reach this module.
            else -> Unit
        }
    }
}
