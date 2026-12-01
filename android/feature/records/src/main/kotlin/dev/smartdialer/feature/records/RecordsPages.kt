package dev.smartdialer.feature.records

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Records. */
@Composable
fun RecordsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Messages -> MessagesPage(navigator, modifier)
        Page.Message -> MessagePage(navigator, modifier)
        Page.Recordings -> RecordingsPage(navigator, modifier)
        Page.CallNotes -> CallNotesPage(navigator, modifier)
        else -> Unit
    }
}
