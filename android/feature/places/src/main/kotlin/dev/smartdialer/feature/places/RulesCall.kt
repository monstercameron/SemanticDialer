// "A call with … right now": both sides, the action the rules come to, and why.

package dev.smartdialer.feature.places

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.PersonPinCircle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.location.PlaceResolution
import dev.smartdialer.domain.recording.ConsentReason
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat

@Composable
internal fun CurrentCall(call: CallPreview, actions: RulesActions) {
    val numbers = rememberPhoneNumberFormat()
    // A bare number has no first name to shorten to.
    val name = call.name?.let { isolate(if (it.firstOrNull()?.isLetter() == true) it.substringBefore(' ') else it) }
        ?: call.number?.let { numbers.display(it) }
    val title = if (name == null) {
        stringResource(R.string.places_rules_call_unknown)
    } else {
        stringResource(R.string.places_rules_call_with, name)
    }

    SegmentedGroup(title = title) {
        call.sides.forEach { side ->
            val you = side.basis == ConsentBasis.YourPlace
            ListRow(
                title = sideTitle(side),
                supporting = sideDetail(side, call),
                icon = if (you) Icons.Outlined.MyLocation else Icons.Outlined.PersonPinCircle,
                trailing = { RuleBadge(side.rule) },
                onClick = if (you) actions.openYourSide else actions.openTheirSide,
            )
        }
        ListRow(
            title = stringResource(call.decision.action.label),
            // The outcome can change without the user doing anything here.
            modifier = Modifier.announceChanges(),
            supporting = reasonText(call),
            icon = Icons.AutoMirrored.Outlined.Rule,
        )
    }
}

@Composable
private fun sideTitle(side: SideSummary): String {
    val known = side.regions.filterNotNull()
    // Where any part is not known, the title says so and the detail lists what else it could be.
    val names = if (known.size < side.regions.size || known.isEmpty()) {
        stringResource(R.string.places_unknown_region)
    } else {
        listText(known.map { regionName(it) })
    }
    val title = when (side.basis) {
        ConsentBasis.YourPlace -> R.string.places_rules_side_you
        ConsentBasis.TheirNumber -> R.string.places_rules_side_number
        ConsentBasis.TheirSetRegion -> R.string.places_rules_side_set
    }
    return stringResource(title, names)
}

@Composable
private fun sideDetail(side: SideSummary, call: CallPreview): String = when (side.basis) {
    ConsentBasis.YourPlace -> yourDetail(side, call)

    ConsentBasis.TheirSetRegion -> stringResource(R.string.places_rules_side_set_supporting)

    ConsentBasis.TheirNumber -> stringResource(
        if (side.regions.any { it != null }) {
            R.string.places_rules_side_number_guess
        } else {
            R.string.places_rules_side_number_none
        },
    )
}

@Composable
private fun yourDetail(side: SideSummary, call: CallPreview): String {
    val resolution = call.finding.resolution
    val where = when (resolution) {
        is PlaceResolution.Certain -> if (resolution.places.isEmpty()) {
            stringResource(R.string.places_here_nowhere)
        } else {
            listText(resolution.places.map { it.name })
        }

        is PlaceResolution.Uncertain -> stringResource(
            R.string.places_here_maybe,
            listText((resolution.inside + resolution.possible).map { it.name }),
        )

        is PlaceResolution.Unavailable -> stringResource(R.string.places_location_unavailable)
    }
    val known = side.regions.filterNotNull()
    if (known.isEmpty() || known.size == side.regions.size) return where
    val others = stringResource(R.string.places_rules_side_could_be, listText(known.map { regionName(it) }))
    return joinedText(listOf(where, others))
}

@Composable
private fun reasonText(call: CallPreview): String {
    val off = call.decision.action == ConsentAction.Off
    return when (val reason = call.decision.reason) {
        ConsentReason.EveryoneOneParty -> stringResource(
            if (off) R.string.places_rules_reason_one_party_off else R.string.places_rules_reason_one_party,
        )

        ConsentReason.SomeoneUnknown -> stringResource(
            if (off) R.string.places_rules_reason_unknown_off else R.string.places_rules_reason_unknown,
        )

        ConsentReason.SomeoneNeedsEveryone -> stringResource(
            if (off) R.string.places_rules_reason_everyone_off else R.string.places_rules_reason_everyone,
        )

        // Only ever a reason for not recording.
        ConsentReason.SomeoneOneParty -> stringResource(R.string.places_rules_reason_some_one_party_off)

        ConsentReason.EmergencyCall -> stringResource(R.string.places_rules_reason_emergency)

        ConsentReason.Unreadable -> stringResource(R.string.places_rules_reason_unreadable)

        is ConsentReason.NeverRecordPlace -> stringResource(
            if (call.finding.certainlyAt(reason.place)) {
                R.string.places_rules_reason_place
            } else {
                R.string.places_rules_reason_maybe_place
            },
            isolate(reason.place.name),
        )

        is ConsentReason.RecordingOffRegion ->
            stringResource(R.string.places_rules_reason_region, regionName(reason.region))

        ConsentReason.CannotSpeakNotice -> stringResource(R.string.places_rules_reason_cannot_speak)
    }
}
