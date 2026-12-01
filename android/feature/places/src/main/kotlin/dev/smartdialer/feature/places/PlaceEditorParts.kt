// The icon choice and the location section of the place editor.

package dev.smartdialer.feature.places

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.location.LocationProblem
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton

private const val ICONS_PER_NARROW_ROW = 4

/** All icons in one row where they fit; otherwise two even rows. */
@Composable
internal fun KindChoice(selected: PlaceKind, onSelect: (PlaceKind) -> Unit) {
    val animationsRemoved = rememberAnimationsRemoved()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = PlaceKind.entries.size
        val perRow = if (maxWidth >= 48.dp * count) count else ICONS_PER_NARROW_ROW
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PlaceKind.entries.chunked(perRow).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    row.forEach { kind ->
                        IconChoice(kind, selected == kind, animationsRemoved) { onSelect(kind) }
                    }
                }
            }
        }
    }
}

/** A round icon button that turns squarer when chosen. */
@Composable
private fun IconChoice(kind: PlaceKind, selected: Boolean, animationsRemoved: Boolean, onClick: () -> Unit) {
    val corner by animateDpAsState(
        targetValue = if (selected) 12.dp else 24.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(animationsRemoved),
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
            Icon(kind.icon, contentDescription = stringResource(kind.label))
        }
    }
}

/** Takes the phone's position as the middle of the place, and says how that went. */
@Composable
internal fun PlaceLocation(
    draft: PlaceDraft,
    status: LocationStatus,
    support: LocationSupport,
    actions: PlaceEditorActions,
) {
    if (support == LocationSupport.None) {
        Footnote(stringResource(R.string.places_editor_location_unavailable))
    } else {
        val reading = status == LocationStatus.Reading
        ActionButton(
            text = stringResource(
                if (reading) R.string.places_editor_location_reading else R.string.places_editor_location_use,
            ),
            onClick = actions.useLocation,
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.MyLocation,
            enabled = !reading,
        )
    }
    // Always composed, so that a change of its words is announced.
    Footnote(locationNote(draft, status, support), Modifier.announceChanges())

    val blocked = status == LocationStatus.NeedsPrecise ||
        status == LocationStatus.Failed(LocationProblem.PermissionDenied)
    if (!blocked && draft.center == null) return
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        if (blocked) {
            TextButton(onClick = actions.allowLocation) {
                Text(stringResource(R.string.places_editor_location_allow))
            }
        }
        if (draft.center != null) {
            TextButton(onClick = actions.forgetLocation) {
                Text(stringResource(R.string.places_editor_location_remove))
            }
        }
    }
}

@Composable
private fun locationNote(draft: PlaceDraft, status: LocationStatus, support: LocationSupport): String = when (status) {
    is LocationStatus.Taken -> if (support == LocationSupport.Simulated) {
        stringResource(R.string.places_editor_location_simulated)
    } else {
        stringResource(R.string.places_editor_location_taken, metres(status.accuracyMeters))
    }

    is LocationStatus.Failed -> stringResource(status.problem.label)

    LocationStatus.NeedsPrecise -> stringResource(R.string.places_editor_location_needs_precise)

    is LocationStatus.TooRough -> stringResource(
        R.string.places_editor_location_too_rough,
        metres(status.accuracyMeters),
        metres(MIN_RADIUS),
    )

    LocationStatus.Idle, LocationStatus.Reading -> stringResource(
        when {
            draft.center != null -> R.string.places_editor_location_saved

            draft.neverRecord && support != LocationSupport.Simulated ->
                R.string.places_editor_location_none_never_record

            else -> R.string.places_editor_location_none
        },
    )
}
