package dev.smartdialer.feature.settings.rule

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.BlockGap
import dev.smartdialer.feature.settings.common.Labeled
import dev.smartdialer.feature.settings.common.WrappingChips
import dev.smartdialer.model.RuleAction
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.nav.LocalRoute

/** The fields of one rule, the count of past calls and the buttons. */
@Composable
internal fun RuleEditor(
    draft: RuleDraft,
    state: RuleEditorState,
    countries: Countries,
    onChange: ((RuleDraft) -> RuleDraft) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
) {
    Labeled(stringResource(R.string.settings_rule_when)) {
        WrappingChips(MatchKind.entries.map { it to stringResource(it.label) }, draft.match) { kind ->
            onChange { it.copy(match = kind) }
        }
    }
    // An untouched empty field is not yet a mistake.
    val error = state.problem
        ?.takeIf { it != RuleProblem.PrefixEmpty && it != RuleProblem.CountryEmpty }
        ?.takeIf { it != RuleProblem.PatternEmpty }
        ?.takeIf { it != RuleProblem.SameTimes }
    when (draft.match) {
        MatchKind.Prefix -> ValueField(
            draft.prefix,
            stringResource(R.string.settings_rule_prefix_field),
            error = error?.let { stringResource(R.string.settings_rule_prefix_invalid) },
            leftToRight = true,
        ) { typed -> onChange { it.copy(prefix = typed) } }

        MatchKind.Pattern -> ValueField(
            draft.pattern,
            stringResource(R.string.settings_rule_pattern_field),
            error = error?.patternError?.let { stringResource(it) },
            help = stringResource(R.string.settings_rule_pattern_help),
            leftToRight = true,
        ) { typed -> onChange { it.copy(pattern = typed) } }

        MatchKind.Country -> {
            val found = countries.find(draft.country)?.let { isolate(countries.name(it)) }
            ValueField(
                draft.country,
                stringResource(R.string.settings_rule_country_field),
                error = when {
                    error == RuleProblem.CountryUnknown -> stringResource(R.string.settings_rule_country_unknown)

                    error == RuleProblem.CountryShared ->
                        stringResource(R.string.settings_rule_country_shared, found.orEmpty())

                    else -> null
                },
                help = found,
            ) { typed -> onChange { it.copy(country = typed) } }
        }

        MatchKind.NotInContacts, MatchKind.Repeat -> Unit
    }
    Labeled(stringResource(R.string.settings_rule_during)) {
        WrappingChips(ScheduleKind.entries.map { it to stringResource(it.label) }, draft.schedule) { kind ->
            onChange { it.copy(schedule = kind) }
        }
    }
    if (draft.schedule == ScheduleKind.Custom) CustomHours(draft, state.problem == RuleProblem.SameTimes, onChange)
    Labeled(stringResource(R.string.settings_rule_then)) {
        WrappingChips(RuleAction.entries.map { it to stringResource(it.label) }, draft.action) { action ->
            onChange { it.copy(action = action) }
        }
    }
    Preview(state.preview)
    ActionButton(
        stringResource(R.string.settings_rule_save_action),
        onClick = onSave,
        modifier = Modifier.fillMaxWidth(),
        icon = Icons.Rounded.Check,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
        enabled = state.problem == null,
    )
    if (state.existing) DeleteRule(onDelete)
}

@Composable
private fun ValueField(
    value: String,
    label: String,
    error: String?,
    help: String? = null,
    leftToRight: Boolean = false,
    onChange: (String) -> Unit,
) {
    // The field keeps its own text, so that typing never waits for the saved state to come back.
    var text by rememberSaveable(label) { mutableStateOf(value) }
    val note = error ?: help
    OutlinedTextField(
        value = text,
        onValueChange = {
            text = it
            onChange(it)
        },
        modifier = Modifier.fillMaxWidth().padding(bottom = BlockGap),
        label = { Text(label) },
        textStyle = if (leftToRight) TextStyle(textDirection = TextDirection.Ltr) else TextStyle.Default,
        isError = error != null,
        supportingText = note?.let { { Text(it) } },
        singleLine = true,
    )
}

@Composable
private fun Preview(preview: MatchPreview) {
    val sample = LocalRoute.current.origin == DataOrigin.Sample
    val text = when (preview) {
        MatchPreview.None -> return

        MatchPreview.Counting -> stringResource(R.string.settings_rule_counting)

        MatchPreview.Unavailable -> stringResource(R.string.settings_rule_count_unavailable)

        is MatchPreview.Counted -> if (preview.calls == 0) {
            stringResource(if (sample) R.string.settings_rule_count_none_sample else R.string.settings_rule_count_none)
        } else {
            pluralStringResource(
                if (sample) R.plurals.settings_rule_count_sample else R.plurals.settings_rule_count,
                preview.calls,
                preview.calls,
            )
        }
    }
    Banner(text, if (sample) Icons.Rounded.Science else Icons.Rounded.History, Modifier.padding(bottom = BlockGap))
}

@Composable
private fun DeleteRule(onDelete: () -> Unit) {
    TextButton(
        onClick = onDelete,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
    ) {
        Icon(Icons.Rounded.Delete, contentDescription = null, Modifier.padding(end = 8.dp))
        Text(stringResource(R.string.settings_rule_delete_action))
    }
}

private val MatchKind.label: Int
    get() = when (this) {
        MatchKind.Prefix -> R.string.settings_rule_match_prefix
        MatchKind.Pattern -> R.string.settings_rule_match_pattern
        MatchKind.Country -> R.string.settings_rule_match_country
        MatchKind.NotInContacts -> R.string.settings_rule_match_unknown
        MatchKind.Repeat -> R.string.settings_rule_match_repeat
    }

/** What to say under the pattern field, or null for a problem that is not the pattern's. */
private val RuleProblem.patternError: Int?
    get() = when (this) {
        RuleProblem.PatternTooLong -> R.string.settings_rule_pattern_too_long
        RuleProblem.PatternTooManyChoices -> R.string.settings_rule_pattern_too_many
        RuleProblem.PatternCharacter -> R.string.settings_rule_pattern_character
        RuleProblem.PatternPlus -> R.string.settings_rule_pattern_plus
        RuleProblem.PatternSet -> R.string.settings_rule_pattern_set
        RuleProblem.PatternNoDigit -> R.string.settings_rule_pattern_no_digit
        else -> null
    }

private val ScheduleKind.label: Int
    get() = when (this) {
        ScheduleKind.Always -> R.string.settings_rule_time_any
        ScheduleKind.Nights -> R.string.settings_rule_time_nights
        ScheduleKind.WorkHours -> R.string.settings_rule_time_work
        ScheduleKind.Custom -> R.string.settings_rule_time_custom
    }

private val RuleAction.label: Int
    get() = when (this) {
        RuleAction.Block -> R.string.settings_rule_action_block
        RuleAction.Screen -> R.string.settings_screening_screen
        RuleAction.TakeMessage -> R.string.settings_rule_action_message
        RuleAction.Silence -> R.string.settings_rule_action_silence
        RuleAction.Allow -> R.string.settings_rule_action_allow
    }
