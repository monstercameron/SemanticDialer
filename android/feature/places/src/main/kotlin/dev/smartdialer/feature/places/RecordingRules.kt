package dev.smartdialer.feature.places

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Rule
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Gavel
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonPinCircle
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SearchField
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.ConsentAction
import dev.smartdialer.ui.data.ConsentRule
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PlaceStore
import dev.smartdialer.ui.data.RECORDING_NOTICE
import dev.smartdialer.ui.data.Region
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.data.Side
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private const val NOT_ADVICE = "Information, not legal advice. Check current law before recording."

// Recording without telling anyone is only ever offered when every side is listed one-party.
// Disputed counts as everyone, so it falls under the cautious list too.
private val onePartyActions = listOf(ConsentAction.Quiet, ConsentAction.Announce, ConsentAction.Off)
private val cautiousActions = listOf(ConsentAction.Announce, ConsentAction.Off)

@Composable
internal fun RecordingRules(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val store = state.places
    var query by rememberSaveable { mutableStateOf("") }

    PageColumn("Recording rules", navigator, modifier) {
        Banner(
            text = "$NOT_ADVICE Summaries were read on 1 December 2026; many source pages are years old.",
            icon = Icons.Outlined.Gavel,
            modifier = Modifier.fillMaxWidth(),
            kind = BannerKind.Warning,
        )

        CurrentCall(state.person, store, navigator)

        SegmentedGroup(title = "What to do when") {
            ActionSelect("Both ends listed one-party", store.oneParty, onePartyActions) { store.oneParty = it }
            ActionSelect("Either end needs everyone", store.everyone, cautiousActions) { store.everyone = it }
            ActionSelect("Either end unknown", store.unknown, cautiousActions) { store.unknown = it }
        }

        SegmentedGroup(title = "The notice") {
            ListRow(
                "“$RECORDING_NOTICE”",
                supporting = "The app says this. Recording starts after it if they stay on the line.",
                icon = Icons.Outlined.Campaign,
            )
            SwitchRow(
                title = "Preview a phone that cannot speak it",
                checked = !store.canSpeakNotice,
                onCheckedChange = { store.canSpeakNotice = !it },
            )
        }
        Banner(
            text = "Speaking into a call has not been proven on your phones yet, so this preview only acts it " +
                "out. On a phone that cannot, calls that need the notice are not recorded, and screening and " +
                "Take a Message pause.",
            icon = Icons.Outlined.Science,
            modifier = Modifier.fillMaxWidth(),
        )

        val wanted = query.trim()
        val found = Regions.all.filter { it.name.contains(wanted, ignoreCase = true) }
        SegmentedGroup(title = "Regions") {
            SearchField(query, { query = it }, "Search states and countries", Modifier.fillMaxWidth())
            found.forEach { region -> key(region.code) { RegionEntry(region, store) } }
            if (found.isEmpty()) {
                ListRow("Not listed", supporting = "Handled as unknown", icon = Icons.Outlined.SearchOff)
            }
        }
    }
}

/** What the rules decide for a call with the current person from where you are. */
@Composable
private fun CurrentCall(person: String, store: PlaceStore, navigator: Navigator) {
    val now = store.evaluate(person)
    // A bare number has no first name to shorten to.
    val shortName = if (person.firstOrNull()?.isLetter() == true) person.substringBefore(' ') else person

    SegmentedGroup(title = "A call with $shortName right now") {
        now.sides.forEach { side ->
            val you = side.who == "You"
            ListRow(
                title = "${side.who}: ${Regions.name(side.regionCode)}",
                supporting = sideDetail(side, now.place?.name),
                icon = if (you) Icons.Outlined.MyLocation else Icons.Outlined.PersonPinCircle,
                trailing = { RuleBadge(side.rule) },
                onClick = { navigator.open(if (you) Page.Places else Page.Contact) },
            )
        }
        ListRow(title = now.action.label, supporting = now.why, icon = Icons.AutoMirrored.Outlined.Rule)
    }
}

private fun sideDetail(side: Side, placeName: String?): String = when {
    side.who == "You" -> placeName ?: "Location unavailable"
    side.who.endsWith("set by you") -> "Set by you"
    side.regionCode != null -> "Guess from the number"
    else -> "The number gives no region"
}

/** A row that opens a menu of the actions allowed for one situation. */
@Composable
private fun ActionSelect(
    situation: String,
    chosen: ConsentAction,
    allowed: List<ConsentAction>,
    onSelect: (ConsentAction) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = if (chosen in allowed) chosen else ConsentAction.Announce

    Box(Modifier.fillMaxWidth()) {
        ListRow(
            title = situation,
            modifier = Modifier.fillMaxWidth().semantics { role = Role.DropdownList },
            supporting = current.label,
            trailing = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
            onClick = { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            allowed.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    onClick = {
                        onSelect(action)
                        open = false
                    },
                    modifier = Modifier.semantics { selected = action == current },
                    leadingIcon = {
                        if (action == current) {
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

/** One region of the list. Tapping it shows the note, the source and the stricter switch. */
@Composable
private fun RegionEntry(region: Region, store: PlaceStore) {
    var open by rememberSaveable { mutableStateOf(false) }
    val forced = store.stricter[region.code] == true
    val alreadyStrict = region.rule == ConsentRule.All || region.rule == ConsentRule.Mixed

    ListRow(
        title = region.name,
        modifier = Modifier.semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
        supporting = if (forced) "You require everyone’s consent" else null,
        trailing = { RuleBadge(store.ruleOf(region.code)) },
        onClick = { open = !open },
    )
    if (!open) return

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraSmall,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            Text(region.note, style = MaterialTheme.typography.bodyMedium)
            // Text only: the app has no internet access.
            Text(
                "Source: ${region.source} · ${region.dated}",
                color = quiet,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(NOT_ADVICE, color = quiet, style = MaterialTheme.typography.bodySmall)
            if (alreadyStrict) {
                Text(
                    "Already handled as everyone must consent.",
                    color = quiet,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
    if (!alreadyStrict) {
        SwitchRow(
            title = "Always require everyone’s consent",
            checked = forced,
            onCheckedChange = { on ->
                if (on) store.stricter[region.code] = true else store.stricter.remove(region.code)
            },
        )
    }
}

/** The listed rule of a region. No variant uses a "safe" color. */
@Composable
private fun RuleBadge(rule: ConsentRule) {
    val colors = MaterialTheme.colorScheme
    val calls = LocalCallColors.current
    val (label, icon) = when (rule) {
        ConsentRule.One -> "One-party" to Icons.Outlined.Person
        ConsentRule.All -> "Everyone" to Icons.Outlined.Groups
        ConsentRule.Mixed -> "Disputed" to Icons.Outlined.Balance
        ConsentRule.Unknown -> "Unknown" to Icons.AutoMirrored.Outlined.HelpOutline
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
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
