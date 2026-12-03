package dev.smartdialer.feature.records

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.records.messages.MessagePageEntry
import dev.smartdialer.feature.records.notes.CallNotesPageEntry
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Records. */
@Composable
fun RecordsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Messages -> UnifiedRecordsPageEntry(RecordKindFilter.All, navigator, modifier)
        Page.Message -> MessagePageEntry(navigator, modifier)
        Page.Recordings -> UnifiedRecordsPageEntry(RecordKindFilter.Recordings, navigator, modifier)
        Page.CallNotes -> CallNotesPageEntry(navigator, modifier)
        else -> Unit
    }
}
