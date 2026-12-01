package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AddLocationAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.LocationOff
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.isolate

/** What can be done on the list of places. A null place means a new one. */
internal class PlacesActions(
    val back: (() -> Unit)?,
    val setTagging: (Boolean) -> Unit,
    val chooseHere: (PlaceId?) -> Unit,
    val checkLocation: () -> Unit,
    val allowLocation: () -> Unit,
    val edit: (PlaceId?) -> Unit,
    val allowBackground: (BackgroundNeed) -> Unit = {},
)

/** The saved places. [state] is null while they are being read. */
@Composable
internal fun PlacesList(
    state: PlacesState?,
    actions: PlacesActions,
    modifier: Modifier = Modifier,
    above: @Composable () -> Unit = {},
) {
    PageColumn(stringResource(R.string.places_list_title), actions.back, modifier) {
        above()
        if (state == null) return@PageColumn
        val sample = state.origin == DataOrigin.Sample
        val places = state.places.valueOrNull

        SaveFailed(state.saveFailed)
        if (state.settings.valueOrNull == null) Problem(stringResource(R.string.places_list_settings_unreadable))
        SegmentedGroup {
            SwitchRow(
                title = stringResource(R.string.places_list_tagging),
                checked = state.tagging,
                onCheckedChange = actions.setTagging,
                supporting = stringResource(R.string.places_list_tagging_supporting),
                icon = Icons.Outlined.Sell,
            )
        }

        if (sample) {
            HereChoice(places.orEmpty(), state.chosen, actions.chooseHere)
        } else {
            Here(state.here.resolution, actions)
        }
        // A refused permission already has its own row above.
        BackgroundLocation(
            state.background.takeUnless { it == BackgroundNeed.LocationFirst },
            actions.allowBackground,
        )

        SegmentedGroup(title = stringResource(R.string.places_list_saved)) {
            places?.forEach { place ->
                ListRow(
                    title = place.name,
                    supporting = summary(place, sample),
                    icon = place.kind.icon,
                    trailing = { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null) },
                    onClick = { actions.edit(place.id) },
                )
            }
            if (places == null) {
                ListRow(
                    stringResource(R.string.places_list_unreadable),
                    modifier = Modifier.announceChanges(),
                    supporting = stringResource(R.string.places_list_unreadable_supporting),
                    icon = Icons.Outlined.LocationOff,
                )
            } else if (places.isEmpty()) {
                ListRow(stringResource(R.string.places_list_empty), icon = Icons.Outlined.LocationOff)
            }
        }

        ActionButton(
            text = stringResource(R.string.places_list_add),
            onClick = { actions.edit(null) },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.AddLocationAlt,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
        )
        Footnote(
            stringResource(
                if (sample) R.string.places_list_footnote_sample else R.string.places_list_footnote,
            ),
        )
    }
}

/** The sample's pretend position. */
@Composable
private fun HereChoice(places: List<Place>, chosen: PlaceId?, onChoose: (PlaceId?) -> Unit) {
    SectionLabel(stringResource(R.string.places_list_here_simulated))
    FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        places.forEach { place ->
            HereChip(place.name, selected = chosen == place.id) { onChoose(place.id) }
        }
        HereChip(stringResource(R.string.places_location_unavailable), selected = chosen == null) { onChoose(null) }
    }
}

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

/** Where the phone says the user is. Pressing it asks again, or asks for the permission first. */
@Composable
private fun Here(resolution: PlaceResolution, actions: PlacesActions) {
    val problem = (resolution as? PlaceResolution.Unavailable)?.problem
    val denied = problem == LocationProblem.PermissionDenied
    val label = stringResource(
        if (denied) R.string.places_editor_location_allow else R.string.places_list_check_again_action,
    )
    SegmentedGroup(title = stringResource(R.string.places_list_here)) {
        ListRow(
            title = hereTitle(resolution),
            modifier = Modifier.announceChanges().semantics { onClick(label = label, action = null) },
            supporting = problem?.let { stringResource(it.label) },
            icon = Icons.Outlined.MyLocation,
            onClick = if (denied) actions.allowLocation else actions.checkLocation,
        )
    }
}

@Composable
private fun hereTitle(resolution: PlaceResolution): String = when (resolution) {
    is PlaceResolution.Certain -> if (resolution.places.isEmpty()) {
        stringResource(R.string.places_here_nowhere)
    } else {
        stringResource(R.string.places_here_at, listText(resolution.places.map { it.name }))
    }

    is PlaceResolution.Uncertain -> stringResource(
        R.string.places_here_maybe,
        listText((resolution.inside + resolution.possible).map { it.name }),
    )

    is PlaceResolution.Unavailable -> stringResource(
        if (resolution.problem == LocationProblem.NotYetAsked) {
            R.string.places_location_not_yet
        } else {
            R.string.places_location_unavailable
        },
    )
}

@Composable
private fun summary(place: Place, sample: Boolean): String {
    val region = regionName(place.region)
    val tag = place.tag.takeIf { it.isNotBlank() }
        ?.let { stringResource(R.string.places_list_summary_tag, isolate(it)) }
    val never = if (place.neverRecord) stringResource(R.string.places_list_summary_never_record) else null
    // Sample places have no location, and the sample never looks for one.
    val unplaced = if (!sample && place.center == null) {
        stringResource(R.string.places_list_summary_no_location)
    } else {
        null
    }
    return joinedText(listOfNotNull(region, tag, never, unplaced))
}
