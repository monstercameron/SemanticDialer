package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.model.Region
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.format.regionNameOrNull
import dev.smartdialer.ui.format.rememberRegionNames

/** Shows the chosen region and opens a searchable list of all of them. Null means not known. */
@Composable
internal fun RegionPicker(code: RegionCode?, onSelect: (RegionCode?) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = regionNameOrNull(code) ?: stringResource(R.string.places_picker_not_known)
    val description = stringResource(R.string.places_editor_region_description, current)

    Surface(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = description
            role = Role.DropdownList
        },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(current, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Icon(Icons.Outlined.ArrowDropDown, contentDescription = null)
        }
    }

    if (open) {
        RegionDialog(
            code = code,
            onSelect = {
                onSelect(it)
                open = false
            },
            onDismiss = { open = false },
        )
    }
}

@Composable
private fun RegionDialog(code: RegionCode?, onSelect: (RegionCode?) -> Unit, onDismiss: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val names = rememberRegionNames()
    val found = searchRegions(query) { names(it.code) ?: it.name }
    val (states, countries) = found.partition { it.code.value.startsWith("US-") }
    val unitedStates = stringResource(R.string.places_picker_us)
    val elsewhere = stringResource(R.string.places_picker_other)

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.places_picker_cancel)) } },
        title = {
            Text(stringResource(R.string.places_editor_region), Modifier.semantics { heading() })
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                RegionSearch(query, found.size) { query = it }
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().selectableGroup()) {
                    item {
                        RegionChoice(stringResource(R.string.places_picker_not_known), regionOf(code) == null) {
                            onSelect(null)
                        }
                    }
                    regionGroup(unitedStates, states, code, onSelect)
                    regionGroup(elsewhere, countries, code, onSelect)
                    if (found.isEmpty()) {
                        item { Text(stringResource(R.string.places_search_none), Modifier.padding(top = 12.dp)) }
                    }
                }
            }
        },
    )
}

/** The search field for regions, which says how many were found. */
@Composable
internal fun RegionSearch(query: String, found: Int, onQuery: (String) -> Unit) {
    Box(Modifier.fillMaxWidth()) {
        SearchField(query, onQuery, stringResource(R.string.places_search_placeholder), Modifier.fillMaxWidth())
        Announcement(
            if (query.isBlank()) "" else pluralStringResource(R.plurals.places_search_found, found, found),
        )
    }
}

private fun LazyListScope.regionGroup(
    title: String,
    regions: List<Region>,
    selected: RegionCode?,
    onSelect: (RegionCode) -> Unit,
) {
    if (regions.isEmpty()) return
    item { Column(Modifier.padding(top = 12.dp)) { SectionLabel(title) } }
    items(regions, key = { it.code.value }) { region ->
        RegionChoice(regionName(region.code), region.code == selected) { onSelect(region.code) }
    }
}

@Composable
private fun RegionChoice(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, style = MaterialTheme.typography.bodyLarge)
    }
}
