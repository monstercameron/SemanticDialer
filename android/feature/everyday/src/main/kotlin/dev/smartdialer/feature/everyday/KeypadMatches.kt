package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * What stands above the keys: why calls or contacts are paused, and the contacts that match the
 * typed digits. It scrolls when there is not room for all of them.
 */
@Composable
internal fun Matches(
    typed: String,
    state: KeypadState,
    model: KeypadViewModel,
    navigator: Navigator,
    alignment: Alignment,
    modifier: Modifier = Modifier,
) {
    val numbers = rememberPhoneNumberFormat()
    Box(modifier, contentAlignment = alignment) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val here = Destination.of(Page.Keypad)
            AccessNotice(FeatureId.Calls, state.calls, navigator, here)
            AccessNotice(FeatureId.Recents, state.access, navigator, here)
            // Nothing until the contacts have answered; "add" waits for the answer to these digits.
            val matches = state.matches?.takeIf { typed.isNotEmpty() && state.digits.isNotEmpty() }
                ?: return@Column
            SegmentedGroup {
                matches.forEach { match ->
                    ListRow(
                        title = match.name,
                        supporting = match.number?.let(numbers::display),
                        leading = { Avatar(match.name, subject = AvatarSubject(match.id)) },
                        onClick = { navigator.open(Destination.Contact(match.id)) },
                    )
                }
                if (matches.isEmpty() && state.digits == typed) {
                    ListRow(
                        title = stringResource(R.string.everyday_keypad_add_contact),
                        icon = Icons.Rounded.PersonAdd,
                        onClick = model::addToContacts,
                    )
                }
            }
        }
    }
}
