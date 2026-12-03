package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMade
import androidx.compose.material.icons.automirrored.rounded.CallMissed
import androidx.compose.material.icons.automirrored.rounded.CallReceived
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.model.CallKind
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * What stands above the keys: why calls or contacts are paused, quick-hit suggestions (last
 * outgoing + recent incoming calls) when the keypad is empty, or T9 contact matches when typing.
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
    val callColors = LocalCallColors.current
    val scheme = MaterialTheme.colorScheme
    Box(modifier, contentAlignment = alignment) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val here = Destination.of(Page.Keypad)
            AccessNotice(FeatureId.Calls, state.calls, navigator, here)
            AccessNotice(FeatureId.Recents, state.access, navigator, here)
            if (typed.isEmpty()) {
                if (state.quickHits.isNotEmpty()) {
                    SegmentedGroup(title = stringResource(R.string.everyday_keypad_quick_hits)) {
                        state.quickHits.forEach { hit ->
                            val formatted = numbers.display(hit.number)
                            val title = hit.name ?: formatted
                            val tag = when (hit.kind) {
                                CallKind.Outgoing -> stringResource(R.string.everyday_keypad_last_outgoing)
                                CallKind.Missed -> stringResource(R.string.everyday_home_detail_missed)
                                else -> stringResource(R.string.everyday_keypad_recent_incoming)
                            }
                            val supporting = if (hit.name != null) "$tag · $formatted" else tag
                            val directionIcon = when (hit.kind) {
                                CallKind.Outgoing -> Icons.AutoMirrored.Rounded.CallMade
                                CallKind.Missed -> Icons.AutoMirrored.Rounded.CallMissed
                                else -> Icons.AutoMirrored.Rounded.CallReceived
                            }
                            val tint = if (hit.kind == CallKind.Missed) scheme.error else scheme.onSurfaceVariant
                            ListRow(
                                title = title,
                                supporting = supporting,
                                leading = {
                                    Icon(directionIcon, contentDescription = tag, tint = tint)
                                },
                                trailing = {
                                    IconButton(onClick = { model.callQuickHit(hit) }) {
                                        Icon(
                                            Icons.Rounded.Call,
                                            contentDescription = stringResource(
                                                R.string.everyday_call_action,
                                                isolate(title),
                                            ),
                                            tint = callColors.call,
                                        )
                                    }
                                },
                                onClick = { model.fill(hit.number) },
                            )
                        }
                    }
                }
                return@Column
            }
            // Nothing until the contacts have answered; "add" waits for the answer to these digits.
            val matches = state.matches?.takeIf { state.digits.isNotEmpty() }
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
