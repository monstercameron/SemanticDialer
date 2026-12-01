// The list of regions on the rules page, with the rule, note and source of each. The addresses come
// from the domain's region table; names and notes are the resources made from it.

package dev.smartdialer.feature.places

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.Region
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.isolateLtr
import dev.smartdialer.ui.format.regionNote
import java.time.YearMonth
import dev.smartdialer.ui.R as UiR

/** One region of the list. Tapping it shows the note, the source and the stricter switch. */
@Composable
internal fun RegionEntry(region: Region, rule: ConsentRule, stricter: Boolean, onStricter: (Boolean) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val off = alwaysOff(region.code)
    val alreadyStrict = region.rule == ConsentRule.All || region.rule == ConsentRule.Mixed
    val expansion = stringResource(
        if (open) R.string.places_rules_region_expanded else R.string.places_rules_region_collapsed,
    )

    ListRow(
        title = regionName(region.code),
        modifier = Modifier.semantics { stateDescription = expansion },
        supporting = when {
            off -> stringResource(R.string.places_rules_region_off)
            stricter -> stringResource(R.string.places_rules_region_stricter_set)
            else -> null
        },
        trailing = { RuleBadge(rule) },
        onClick = { open = !open },
    )
    if (!open) return

    RegionDetail(region, off, alreadyStrict)
    if (!alreadyStrict && !off) {
        SwitchRow(
            title = stringResource(R.string.places_rules_region_stricter),
            checked = stricter,
            onCheckedChange = onStricter,
        )
    }
}

@Composable
private fun RegionDetail(region: Region, off: Boolean, alreadyStrict: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            val small = MaterialTheme.typography.bodySmall
            val translated = booleanResource(UiR.bool.ui_region_text_translated)
            val english = !translated && currentLocale().language != "en"
            val note = regionNote(region)
            Text(
                if (english) sourcedEnglish(note) else AnnotatedString(note),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (translated) {
                Text(stringResource(R.string.places_rules_region_translated), color = quiet, style = small)
            } else if (english) {
                Text(stringResource(R.string.places_rules_region_english), color = quiet, style = small)
            }
            // Text only: the app has no internet access.
            val address = isolateLtr(region.sourceUrl)
            val dated = region.sourceDate
            Text(
                if (dated == null) {
                    stringResource(
                        R.string.places_rules_source_undated,
                        address,
                        monthAndYear(YearMonth.from(SUMMARIES_READ)),
                    )
                } else {
                    stringResource(R.string.places_rules_source_dated, address, monthAndYear(dated))
                },
                color = quiet,
                style = small,
            )
            Text(stringResource(R.string.places_rules_not_advice), color = quiet, style = small)
            if (off) {
                Text(stringResource(R.string.places_rules_region_off_detail), color = quiet, style = small)
            } else if (alreadyStrict) {
                Text(stringResource(R.string.places_rules_region_already_strict), color = quiet, style = small)
            }
        }
    }
}

/** The listed rule of a region. No variant uses a "safe" color. */
@Composable
internal fun RuleBadge(rule: ConsentRule) {
    val colors = MaterialTheme.colorScheme
    val calls = LocalCallColors.current
    val (label, icon) = when (rule) {
        ConsentRule.One -> R.string.places_rules_badge_one to Icons.Outlined.Person
        ConsentRule.All -> R.string.places_rules_badge_all to Icons.Outlined.Groups
        ConsentRule.Mixed -> R.string.places_rules_badge_mixed to Icons.Outlined.Balance
        ConsentRule.Unknown -> R.string.places_rules_badge_unknown to Icons.AutoMirrored.Outlined.HelpOutline
    }
    val (container, content) = when (rule) {
        ConsentRule.One -> colors.surfaceContainerHighest to colors.onSurface
        ConsentRule.All -> colors.errorContainer to colors.onErrorContainer
        ConsentRule.Mixed, ConsentRule.Unknown -> calls.warnContainer to calls.onWarnContainer
    }
    Surface(
        shape = MaterialTheme.shapes.small,
        color = container,
        contentColor = content,
        border = if (rule == ConsentRule.One) BorderStroke(1.dp, colors.outlineVariant) else null,
    ) {
        Row(
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, Modifier.size(14.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
        }
    }
}
