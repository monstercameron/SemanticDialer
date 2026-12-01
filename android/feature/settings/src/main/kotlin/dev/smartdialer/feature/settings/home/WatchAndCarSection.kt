package dev.smartdialer.feature.settings.home

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.settings.R
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup

/**
 * What a watch and a car can do with calls. There is nothing to set: Android connects them, and the
 * app only follows what they ask of Android (docs/watch-and-car.md).
 */
@Composable
internal fun WatchAndCarSection() {
    SegmentedGroup(title = stringResource(R.string.settings_watch_car_title)) {
        ListRow(
            stringResource(R.string.settings_watch_car_watch),
            supporting = stringResource(R.string.settings_watch_car_watch_supporting),
            icon = Icons.Rounded.Watch,
        )
        ListRow(
            stringResource(R.string.settings_watch_car_car),
            supporting = stringResource(R.string.settings_watch_car_car_supporting),
            icon = Icons.Rounded.DirectionsCar,
        )
        ListRow(
            stringResource(R.string.settings_watch_car_limits),
            supporting = stringResource(R.string.settings_watch_car_limits_supporting),
            icon = Icons.Rounded.Info,
        )
    }
}
