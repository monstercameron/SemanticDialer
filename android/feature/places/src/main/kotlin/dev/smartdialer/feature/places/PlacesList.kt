package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.Place
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlacesList(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val store = state.places
    val edit = { id: String? ->
        state.placeId = id
        navigator.open(Page.PlaceEditor)
    }

    PageColumn("Places and tags", navigator, modifier) {
        SegmentedGroup {
            SwitchRow(
                title = "Tag calls with the place",
                checked = store.tagging,
                onCheckedChange = { store.tagging = it },
                supporting = "Saves the place name, not coordinates",
                icon = Icons.Outlined.Sell,
            )
        }

        SectionLabel("You are here (simulated)")
        FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            store.places.forEach { place ->
                HereChip(place.name, selected = store.hereId == place.id) { store.hereId = place.id }
            }
            HereChip("Location unavailable", selected = store.here == null) { store.hereId = null }
        }

        SegmentedGroup(title = "Saved places") {
            store.places.forEach { place ->
                ListRow(
                    title = place.name,
                    supporting = summary(place),
                    icon = placeIcon(place.kind),
                    trailing = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    onClick = { edit(place.id) },
                )
            }
            if (store.places.isEmpty()) ListRow("No saved places", icon = Icons.Outlined.LocationOff)
        }

        ActionButton(
            text = "Add a place",
            onClick = { edit(null) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.AddLocationAlt,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
        Footnote(
            "Your location is also used for recording rules, even with tagging off. " +
                "This preview never reads your real location.",
        )
    }
}

private fun summary(place: Place): String = listOfNotNull(
    Regions.name(place.regionCode),
    place.tag.takeIf { it.isNotBlank() }?.let { "tag “$it”" },
    "never record".takeIf { place.noRecord },
).joinToString(" · ")

@Composable
private fun HereChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = Modifier.semantics { role = Role.RadioButton },
        leadingIcon = if (selected) {
            { Icon(Icons.Outlined.Check, contentDescription = null, Modifier.size(FilterChipDefaults.IconSize)) }
        } else {
            null
        },
    )
}
