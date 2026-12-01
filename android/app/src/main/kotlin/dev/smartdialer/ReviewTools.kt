package dev.smartdialer

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Page

// The mark of a sample preview, which every build shows, and the page picker, which only debug
// builds offer. The picker opens pages as sample previews.

/** What the shell shows around a page besides the app's own navigation. */
@Immutable
internal data class ShellTools(
    /** Leaves the sample preview; null while the page shows the user's own data. */
    val onExitPreview: (() -> Unit)? = null,
    /** Opens the page picker; null where there is none. */
    val onAllPages: (() -> Unit)? = null,
) {
    val any: Boolean get() = onExitPreview != null || onAllPages != null
}

/** Says that everything on the page is invented. */
@Composable
internal fun SampleDataLabel(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.sample_preview),
        modifier = modifier,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
        textAlign = TextAlign.Center,
    )
}

/** The mark of a preview with the way out of it. */
@Composable
internal fun PreviewMark(onExit: () -> Unit, modifier: Modifier = Modifier, stacked: Boolean = false) {
    val surface = MaterialTheme.colorScheme.tertiaryContainer
    val exit: @Composable () -> Unit = {
        Box(
            Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = onExit)
                .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (stacked) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.sample_preview_exit),
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            } else {
                Text(
                    stringResource(R.string.sample_preview_exit),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }
    }
    Surface(modifier, shape = RoundedCornerShape(16.dp), color = surface) {
        if (stacked) {
            Column(Modifier.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SampleDataLabel()
                exit()
            }
        } else {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                SampleDataLabel()
                exit()
            }
        }
    }
}

/** A small button that opens the list of pages, at least 48 x 48 dp. */
@Composable
internal fun AllPagesButton(onClick: () -> Unit, modifier: Modifier = Modifier, showText: Boolean = true) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .padding(horizontal = if (showText) 12.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Rounded.GridView,
            contentDescription = if (showText) null else stringResource(R.string.all_pages),
            modifier = Modifier.size(if (showText) 16.dp else 24.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        if (showText) {
            Text(
                stringResource(R.string.all_pages),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

/** The slim line under a page on windows without a rail. */
@Composable
internal fun ReviewStrip(tools: ShellTools, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 32.dp).padding(start = 16.dp, end = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val exit = tools.onExitPreview
        if (exit != null) PreviewMark(exit) else Spacer(Modifier)
        tools.onAllPages?.let { AllPagesButton(it) }
    }
}

/** The narrow column beside a page on short windows, where height is scarce. */
@Composable
internal fun SideReviewTools(tools: ShellTools, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.width(72.dp).padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        tools.onExitPreview?.let { PreviewMark(it, stacked = true) }
        tools.onAllPages?.let { AllPagesButton(it, showText = false) }
    }
}

/** A small pill over a full-bleed page. */
@Composable
internal fun FloatingReviewTools(tools: ShellTools, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            tools.onExitPreview?.let { PreviewMark(it) }
            tools.onAllPages?.let { AllPagesButton(it, showText = false) }
        }
    }
}

@get:StringRes
private val Area.heading: Int
    get() = when (this) {
        Area.Everyday -> R.string.all_pages_everyday
        Area.Portraits -> R.string.all_pages_portraits
        Area.Sound -> R.string.all_pages_sound
        Area.Places -> R.string.all_pages_places
        Area.Calls -> R.string.all_pages_calls
        Area.Records -> R.string.all_pages_records
        Area.Settings -> R.string.all_pages_settings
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
                stringResource(R.string.all_pages),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                stringResource(R.string.all_pages_sample_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(Modifier.fillMaxWidth()) {
            items(pickerEntries) { entry ->
                when (entry) {
                    is PickerEntry.Group -> Text(
                        stringResource(entry.area.heading),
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
        Text(stringResource(page.titleRes), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (selected) {
            Box(Modifier.size(24.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
