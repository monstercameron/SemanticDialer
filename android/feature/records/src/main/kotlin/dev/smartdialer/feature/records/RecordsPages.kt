package dev.smartdialer.feature.records

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.records.messages.MessagePageEntry
import dev.smartdialer.feature.records.messages.MessagesPageEntry
import dev.smartdialer.feature.records.notes.CallNotesPageEntry
import dev.smartdialer.feature.records.recordings.RecordingsPageEntry
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Records. */
@Composable
fun RecordsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Messages -> MessagesPageEntry(navigator, modifier)
        Page.Message -> MessagePageEntry(navigator, modifier)
        Page.Recordings -> RecordingsPageEntry(navigator, modifier)
        Page.CallNotes -> CallNotesPageEntry(navigator, modifier)
        else -> Unit
    }
}
