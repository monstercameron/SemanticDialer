package dev.smartdialer.feature.settings.blocking

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PersonOff
import androidx.compose.material.icons.rounded.Report
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.Gated
import dev.smartdialer.feature.settings.common.SettingsScaffold
import dev.smartdialer.feature.settings.common.pageViewModel
import dev.smartdialer.feature.settings.common.rememberGate
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.RuleId
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator

@Composable
internal fun BlockingPage(navigator: Navigator, modifier: Modifier) {
    val rules = LocalRepositories.current.rules
    val model = pageViewModel { BlockingViewModel(rules) }
    val state by model.state.collectAsState()
    val saveFailed by model.saveFailed.collectAsState()
    var adding by rememberSaveable { mutableStateOf(false) }

    SettingsScaffold(
        stringResource(R.string.settings_blocking_title),
        navigator,
        modifier,
        gate = rememberGate(FeatureId.Blocking),
        saveFailed = saveFailed,
    ) {
        val config = state.config
        if (config != null) {
            Choices(config, model, navigator)
            Rules(config, model, navigator)
            BlockedNumbers(config, model, onAdd = { adding = true })
            ActionButton(
                stringResource(R.string.settings_blocking_add_rule_action),
                onClick = { navigator.open(Destination.Rule()) },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.Add,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
        } else if (state.unreadable) {
            ListRow(stringResource(R.string.settings_blocking_unreadable))
        }
    }

    if (adding) {
        AddNumberDialog(
            blocked = state.config?.blockedNumbers.orEmpty(),
            onDismiss = { adding = false },
            onAdd = {
                model.block(it)
                adding = false
            },
        )
    }
}

/** The switches. Those about spam need imported lists, which have their own feature switch. */
@Composable
private fun Choices(config: BlockingConfig, model: BlockingViewModel, navigator: Navigator) {
    val spam = rememberGate(FeatureId.SpamLists)
    // Only the notice: the rows below stay in one group with the one that needs no list.
    Gated(spam, navigator) {}
    SegmentedGroup {
        if (spam?.state != CapabilityState.NotEnabled) {
            SwitchRow(
                stringResource(R.string.settings_blocking_warn_spam),
                config.warnSpam,
                model::setWarnSpam,
                supporting = stringResource(R.string.settings_blocking_warn_spam_supporting),
                icon = Icons.Rounded.Report,
            )
            SwitchRow(
                stringResource(R.string.settings_blocking_block_spam),
                config.blockSpam,
                model::setBlockSpam,
                supporting = stringResource(R.string.settings_blocking_block_spam_supporting),
                icon = Icons.Rounded.Block,
            )
        }
        SwitchRow(
            stringResource(R.string.settings_blocking_hidden),
            config.blockHidden,
            model::setBlockHidden,
            icon = Icons.Rounded.VisibilityOff,
        )
    }
}

@Composable
private fun Rules(config: BlockingConfig, model: BlockingViewModel, navigator: Navigator) {
    var moved by remember { mutableStateOf<RuleId?>(null) }
    SegmentedGroup(title = stringResource(R.string.settings_blocking_rules)) {
        ListRow(
            stringResource(R.string.settings_blocking_contacts_rule),
            supporting = stringResource(R.string.settings_blocking_built_in),
            icon = Icons.Rounded.Verified,
        )
        ReorderableRules(
            config.rules,
            onOpen = { navigator.open(Destination.Rule(it)) },
            onMove = model::move,
            onReorder = model::reorder,
            onMoved = { moved = it },
        )
    }
    Announcement(movedMessage(config.rules, moved))
}

/** Where the rule that was just moved now is, or nothing. */
@Composable
private fun movedMessage(rules: List<CallRule>, moved: RuleId?): String {
    val index = rules.indexOfFirst { it.id == moved }
    if (index < 0) return ""
    val title = ruleTitle(rules[index])
    return stringResource(R.string.settings_blocking_moved_description, title, index + 1, rules.size)
}

@Composable
private fun BlockedNumbers(config: BlockingConfig, model: BlockingViewModel, onAdd: () -> Unit) {
    val format = rememberPhoneNumberFormat()
    SegmentedGroup(title = stringResource(R.string.settings_blocking_numbers)) {
        if (config.blockedNumbers.isEmpty()) {
            ListRow(stringResource(R.string.settings_blocking_no_numbers), icon = Icons.Rounded.PersonOff)
        }
        config.blockedNumbers.forEach { number ->
            key(number.raw) {
                val shown = format.display(number)
                ListRow(
                    shown,
                    icon = Icons.Rounded.PersonOff,
                    trailing = {
                        IconButton(onClick = { model.unblock(number) }) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = stringResource(
                                    R.string.settings_blocking_unblock_description,
                                    shown,
                                ),
                            )
                        }
                    },
                )
            }
        }
        ListRow(
            stringResource(R.string.settings_blocking_add_number),
            icon = Icons.Rounded.Add,
            onClick = onAdd,
        )
    }
}
