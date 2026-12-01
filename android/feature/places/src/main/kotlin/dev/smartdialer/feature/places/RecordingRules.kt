package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.recording.RECORDING_NOTICE
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.RegionCode
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.rememberRegionNames
import java.time.LocalDate

/** When the summaries in the domain's region table were read. */
internal val SUMMARIES_READ: LocalDate = LocalDate.of(2026, 12, 1)

/** What can be done on the recording rules page. */
internal class RulesActions(
    val back: (() -> Unit)?,
    val choose: (Situation, ConsentAction) -> Unit,
    val setStricter: (RegionCode, Boolean) -> Unit,
    val search: (String) -> Unit,
    val previewSpeech: (Boolean) -> Unit,
    val openYourSide: () -> Unit,
    /** Null when there is no person to open. */
    val openTheirSide: (() -> Unit)?,
    val allowBackground: (BackgroundNeed) -> Unit = {},
)

/** The rules by location. Information, not legal advice. [state] is null while it is being read. */
@Composable
internal fun RecordingRules(
    state: RulesState?,
    actions: RulesActions,
    modifier: Modifier = Modifier,
    above: @Composable () -> Unit = {},
) {
    PageColumn(stringResource(R.string.places_rules_title), actions.back, modifier) {
        above()
        Banner(
            text = stringResource(R.string.places_rules_banner, longDate(SUMMARIES_READ)),
            icon = Icons.Outlined.Gavel,
            modifier = Modifier.fillMaxWidth(),
            kind = BannerKind.Warning,
        )
        if (state == null) return@PageColumn

        if (state.choicesUnreadable) Problem(stringResource(R.string.places_rules_unreadable))
        SaveFailed(state.saveFailed)

        CurrentCall(state.call, actions)

        BackgroundLocation(state.background, actions.allowBackground)

        SegmentedGroup(title = stringResource(R.string.places_rules_choices)) {
            Situation.entries.forEach { situation ->
                ActionSelect(situation, situation.chosenIn(state.choices)) { actions.choose(situation, it) }
            }
        }
        Footnote(stringResource(R.string.places_rules_strictest))
        Footnote(stringResource(R.string.places_rules_notice_required))

        Notice(state, actions.previewSpeech)

        val names = rememberRegionNames()
        val found = state.regions { names(it.code) ?: it.name }
        SegmentedGroup(title = stringResource(R.string.places_rules_regions)) {
            RegionSearch(state.query, found.size, actions.search)
            found.forEach { region ->
                key(region.code.value) {
                    RegionEntry(
                        region = region,
                        rule = state.ruleOf(region),
                        stricter = region.code in state.choices.stricterRegions,
                        onStricter = { actions.setStricter(region.code, it) },
                    )
                }
            }
            if (found.isEmpty()) {
                ListRow(
                    stringResource(R.string.places_search_none),
                    supporting = stringResource(R.string.places_search_none_supporting),
                    icon = Icons.Outlined.SearchOff,
                )
            }
        }
    }
}

@Composable
private fun Notice(state: RulesState, onPreview: (Boolean) -> Unit) {
    val sample = state.origin == DataOrigin.Sample
    SegmentedGroup(title = stringResource(R.string.places_rules_notice)) {
        ListRow(
            stringResource(R.string.places_rules_notice_quoted, RECORDING_NOTICE),
            supporting = stringResource(R.string.places_rules_notice_supporting),
            icon = Icons.Outlined.Campaign,
        )
        if (state.canPreviewSpeech) {
            SwitchRow(
                title = stringResource(R.string.places_rules_notice_preview),
                checked = !state.canSpeakNotice,
                onCheckedChange = { onPreview(!it) },
            )
        }
    }
    if (sample || !state.canSpeakNotice) {
        Banner(
            text = stringResource(
                if (sample) {
                    R.string.places_rules_notice_unproven_sample
                } else {
                    R.string.places_rules_notice_unproven
                },
            ),
            icon = Icons.Outlined.Science,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * A row that opens a menu of the actions allowed for one situation. Recording without a notice is
 * offered only where every side is one-party, so the notice cannot be turned off elsewhere.
 */
@Composable
private fun ActionSelect(situation: Situation, chosen: ConsentAction, onSelect: (ConsentAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val title = when (situation) {
        Situation.OneParty -> R.string.places_rules_choice_one_party
        Situation.Everyone -> R.string.places_rules_choice_everyone
        Situation.Unknown -> R.string.places_rules_choice_unknown
    }

    Box(Modifier.fillMaxWidth()) {
        ListRow(
            title = stringResource(title),
            modifier = Modifier.fillMaxWidth().semantics { role = Role.DropdownList },
            supporting = stringResource(chosen.label),
            trailing = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
            onClick = { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.selectableGroup()) {
                situation.allowed.forEach { action ->
                    DropdownMenuItem(
                        text = { Text(stringResource(action.label)) },
                        onClick = {
                            onSelect(action)
                            open = false
                        },
                        modifier = Modifier.semantics {
                            role = Role.RadioButton
                            selected = action == chosen
                        },
                        leadingIcon = {
                            if (action == chosen) {
                                Icon(Icons.Outlined.Check, contentDescription = null)
                            } else {
                                Box(Modifier.size(24.dp))
                            }
                        },
                    )
                }
            }
        }
    }
}
