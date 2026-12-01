// Asking for location "all the time", with the reason, where the recording rules need it.

package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.location.LocationAccess
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.model.Place
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup

/** The next thing to ask for so that the place is known when a call comes with the screen off. */
internal enum class BackgroundNeed {
    /** Location at all, which Android requires before "all the time" can be asked. */
    LocationFirst,

    AllTheTime,
}

/**
 * What is missing, or null when nothing is: only the user's own pages ask, and only when a saved
 * place has a position to compare with. [access] is null where location cannot be read at all.
 */
internal fun backgroundNeed(
    origin: DataOrigin,
    places: Reading<List<Place>>,
    access: LocationAccess?,
): BackgroundNeed? {
    val used = (places as? Reading.Value)?.value?.any { it.center != null } == true
    return when {
        origin != DataOrigin.Real || !used || access == null -> null
        access.precision == null -> BackgroundNeed.LocationFirst
        !access.background -> BackgroundNeed.AllTheTime
        else -> null
    }
}

@Composable
internal fun BackgroundLocation(need: BackgroundNeed?, allow: (BackgroundNeed) -> Unit) {
    if (need == null) return
    SegmentedGroup(title = stringResource(R.string.places_background_title)) {
        ListRow(
            stringResource(R.string.places_background_why),
            supporting = stringResource(
                when (need) {
                    BackgroundNeed.LocationFirst -> R.string.places_background_first
                    BackgroundNeed.AllTheTime -> R.string.places_background_how
                },
            ),
            icon = Icons.Outlined.MyLocation,
        )
    }
    ActionButton(
        text = stringResource(
            when (need) {
                BackgroundNeed.LocationFirst -> R.string.places_editor_location_allow
                BackgroundNeed.AllTheTime -> R.string.places_background_allow
            },
        ),
        onClick = { allow(need) },
        modifier = Modifier.fillMaxWidth(),
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
    )
}
