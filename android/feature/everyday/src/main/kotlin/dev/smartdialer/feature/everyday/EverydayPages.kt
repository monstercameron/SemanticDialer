package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * Draws every page whose area is Everyday. The app must provide the page's route, repositories and
 * telecom gateway, and the feature registry, time source and fix handler (`ui.nav` locals).
 */
@Composable
fun EverydayPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Home -> HomePage(navigator, modifier)

        Page.Keypad -> KeypadPage(navigator, modifier)

        Page.Search -> SearchPage(navigator, modifier)

        Page.Contacts -> ContactsPage(navigator, modifier)

        Page.Contact -> ContactPage(navigator, modifier)

        Page.History -> HistoryPage(navigator, modifier)

        // Pages of other areas are drawn by their own modules.
        else -> Unit
    }
}
