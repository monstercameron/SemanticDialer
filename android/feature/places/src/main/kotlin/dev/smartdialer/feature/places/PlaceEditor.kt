package dev.smartdialer.feature.places

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.Place
import dev.smartdialer.ui.data.Region
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlin.math.roundToInt

private const val MIN_RADIUS = 100
private const val MAX_RADIUS = 1000
private const val RADIUS_STEP = 50
private const val NOT_KNOWN = "Not known"

/** Edits the place named by `AppState.placeId`, or a new one when there is none. */
@Composable
internal fun PlaceEditor(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val store = state.places
    val id = state.placeId
    val source = store.byId(id)

    var name by remember(id) { mutableStateOf(source?.name ?: "") }
    var kind by remember(id) { mutableStateOf(source?.kind ?: PlaceKind.Other.id) }
    var region by remember(id) { mutableStateOf(source?.regionCode ?: "") }
    var tag by remember(id) { mutableStateOf(source?.tag ?: "") }
    var radius by remember(id) { mutableIntStateOf(source?.radiusMeters ?: 200) }
    var noRecord by remember(id) { mutableStateOf(source?.noRecord ?: false) }

    val leave = {
        navigator.back()
        if (navigator.current != Page.Places) navigator.open(Page.Places)
    }

    PageColumn(if (source != null) "Edit place" else "New place", navigator, modifier) {
        PlaceField(name, { name = it }, "Name, such as Studio", "Place name")

        SectionLabel("Icon")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // All in one row where they fit; otherwise two even rows.
            val perRow = if (maxWidth >= 48.dp * PlaceKind.entries.size) PlaceKind.entries.size else 4
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PlaceKind.entries.chunked(perRow).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEach { choice ->
                            IconChoice(choice, selected = kind == choice.id) { kind = choice.id }
                        }
                    }
                }
            }
        }

        SectionLabel("State or country")
        RegionPicker(region) { region = it }

        SectionLabel("Tag added to calls here")
        PlaceField(tag, { tag = it }, "Optional, such as Work", "Tag added to calls here")

        SectionLabel("Size")
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Radar, contentDescription = null)
            Slider(
                value = radius.toFloat(),
                onValueChange = { radius = (it / RADIUS_STEP).roundToInt() * RADIUS_STEP },
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = "Radius in metres"
                    stateDescription = "$radius metres"
                },
                valueRange = MIN_RADIUS.toFloat()..MAX_RADIUS.toFloat(),
                steps = (MAX_RADIUS - MIN_RADIUS) / RADIUS_STEP - 1,
            )
            Text("$radius m", style = MaterialTheme.typography.labelLarge)
        }

        SegmentedGroup {
            SwitchRow(
                title = "Never record calls here",
                checked = noRecord,
                onCheckedChange = { noRecord = it },
                icon = Icons.Outlined.MicOff,
            )
        }

        if (name.isNotBlank()) {
            ActionButton(
                text = "Save place",
                onClick = {
                    val saved = Place(
                        id = source?.id ?: "place-${System.currentTimeMillis()}",
                        name = name.trim(),
                        kind = kind,
                        regionCode = region,
                        radiusMeters = radius,
                        noRecord = noRecord,
                        tag = tag.trim(),
                    )
                    val index = store.places.indexOfFirst { it.id == saved.id }
                    if (index >= 0) store.places[index] = saved else store.places.add(saved)
                    // The editor keeps showing this place if it stays on screen.
                    state.placeId = saved.id
                    leave()
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Check,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
        } else {
            Footnote("Give the place a name to save it.")
        }
        if (source != null) {
            ActionButton(
                text = "Delete place",
                onClick = {
                    store.places.removeAll { it.id == source.id }
                    if (store.hereId == source.id) store.hereId = null
                    state.placeId = null
                    leave()
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Delete,
                size = ActionSize.Medium,
            )
        }
    }
}

@Composable
private fun PlaceField(value: String, onValueChange: (String) -> Unit, placeholder: String, label: String) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = MaterialTheme.shapes.large,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** A round icon button that turns squarer when chosen. */
@Composable
private fun IconChoice(choice: PlaceKind, selected: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(
        targetValue = if (selected) 12.dp else 24.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "icon corner",
    )
    val colors = MaterialTheme.colorScheme
    Surface(
        // A spring can overshoot, and a corner size must not go below zero.
        shape = RoundedCornerShape(corner.coerceAtLeast(0.dp)),
        color = if (selected) colors.primary else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onPrimary else colors.onSurface,
    ) {
        Box(
            Modifier.size(48.dp).selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(choice.icon, contentDescription = choice.label)
        }
    }
}

/** Shows the chosen region and opens a list of all of them. An empty code means not known. */
@Composable
private fun RegionPicker(code: String, onSelect: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val current = Regions.byCode(code)?.name ?: NOT_KNOWN

    Surface(
        onClick = { open = true },
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            contentDescription = "State or country: $current"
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
        val choose = { chosen: String ->
            onSelect(chosen)
            open = false
        }
        val (states, countries) = Regions.all.partition { it.code.startsWith("US-") }
        AlertDialog(
            onDismissRequest = { open = false },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Cancel") } },
            title = { Text("State or country") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().selectableGroup()) {
                    item { RegionChoice(NOT_KNOWN, Regions.byCode(code) == null) { choose("") } }
                    regionGroup("United States", states, code, choose)
                    regionGroup("Other countries", countries, code, choose)
                }
            },
        )
    }
}

private fun LazyListScope.regionGroup(
    title: String,
    regions: List<Region>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    item { Column(Modifier.padding(top = 12.dp)) { SectionLabel(title) } }
    items(regions, key = { it.code }) { region ->
        RegionChoice(region.name, region.code == selected) { onSelect(region.code) }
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
