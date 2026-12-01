package dev.smartdialer.feature.places

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Places. */
@Composable
fun PlacesPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Places -> PlacesList(navigator, modifier)
        Page.PlaceEditor -> PlaceEditor(navigator, modifier)
        Page.RecordingRules -> RecordingRules(navigator, modifier)
        else -> Text(page.title, modifier)
    }
}
