package dev.smartdialer

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.CallsPage
import dev.smartdialer.feature.everyday.EverydayPage
import dev.smartdialer.feature.places.PlacesPage
import dev.smartdialer.feature.portraits.PortraitsPage
import dev.smartdialer.feature.records.RecordsPage
import dev.smartdialer.feature.settings.SettingsPage
import dev.smartdialer.feature.sound.SoundPage
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
fun PageHost(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page.area) {
        Area.Everyday -> EverydayPage(page, navigator, modifier)
        Area.Portraits -> PortraitsPage(page, navigator, modifier)
        Area.Sound -> SoundPage(page, navigator, modifier)
        Area.Places -> PlacesPage(page, navigator, modifier)
        Area.Calls -> CallsPage(page, navigator, modifier)
        Area.Records -> RecordsPage(page, navigator, modifier)
        Area.Settings -> SettingsPage(page, navigator, modifier)
    }
}
