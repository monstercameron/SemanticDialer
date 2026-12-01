package dev.smartdialer.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Settings. */
@Composable
fun SettingsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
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
