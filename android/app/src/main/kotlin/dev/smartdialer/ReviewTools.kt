package dev.smartdialer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Page

// Tools for reviewing the UI stage. They are not part of the designed app.

/** Says that everything on screen is invented. */
@Composable
internal fun SampleDataLabel(modifier: Modifier = Modifier) {
    Text(
        text = "Sample data",
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/**
 * A small button that opens the list of pages. It is drawn smaller than 48dp; Compose still
 * gives it a 48dp touch target.
 */
@Composable
internal fun AllPagesButton(onClick: () -> Unit, modifier: Modifier = Modifier, showText: Boolean = true) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(horizontal = if (showText) 12.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.GridView,
            contentDescription = if (showText) null else "All pages",
            modifier = Modifier.size(if (showText) 16.dp else 24.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        if (showText) {
            Text("All pages", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** The slim line under a page on windows without a rail. */
@Composable
internal fun ReviewStrip(onAllPages: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().height(32.dp).padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SampleDataLabel()
        AllPagesButton(onAllPages)
    }
}

/** The narrow column beside a page on short windows, where height is scarce. */
@Composable
internal fun SideReviewTools(onAllPages: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(56.dp).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SampleDataLabel()
        AllPagesButton(onAllPages, showText = false)
    }
}

/** A small pill over a full-bleed page. */
@Composable
internal fun FloatingReviewTools(onAllPages: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SampleDataLabel(Modifier.padding(start = 12.dp))
            AllPagesButton(onAllPages, showText = false)
        }
    }
}

private val Area.heading: String
    get() = when (this) {
        Area.Everyday -> "Everyday"
        Area.Portraits -> "Portraits"
        Area.Sound -> "Sound and vibration"
        Area.Places -> "Places and recording rules"
        Area.Calls -> "During a call"
        Area.Records -> "Messages and recordings"
        Area.Settings -> "Settings and setup"
    }

private sealed interface PickerEntry {
    data class Group(val area: Area) : PickerEntry
    data class Item(val page: Page) : PickerEntry
}

private val pickerEntries: List<PickerEntry> = Area.entries.flatMap { area ->
    listOf<PickerEntry>(PickerEntry.Group(area)) +
        Page.entries.filter { it.area == area }.map { PickerEntry.Item(it) }
}

/** Every page, grouped by area. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PagePicker(current: Page, onPick: (Page) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp)) {
            Text(
                "All pages",
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                "Sample data. No real calls are made or recorded.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(pickerEntries) { entry ->
                when (entry) {
                    is PickerEntry.Group -> Text(
                        entry.area.heading,
                        modifier = Modifier
                            .padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp)
                            .semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )

                    is PickerEntry.Item -> PickerRow(entry.page, entry.page == current) { onPick(entry.page) }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(page: Page, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(page.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Box(Modifier.size(24.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
