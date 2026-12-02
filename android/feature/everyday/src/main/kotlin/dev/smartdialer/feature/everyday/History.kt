package dev.smartdialer.feature.everyday

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.Dispatchers

/** The entry of one person's call history: it reads what the app hands to pages. */
@Composable
internal fun HistoryPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val telecom = LocalTelecom.current
    val features = LocalFeatures.current
    val time = LocalTimeSource.current
    val route = LocalRoute.current
    val spam = LocalSpamCheck.current
    val person = (route.destination as? Destination.History)?.person
    val model = viewModel(key = "everyday:history:${route.key}") {
        HistoryViewModel(person, data, telecom, features, time, spam, Dispatchers.Default)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator, onResume = model::resumed)
    HistoryScreen(state, model, navigator, rememberTimes(state.now, time.zone()), modifier)
}

@Composable
private fun HistoryScreen(
    state: HistoryState,
    model: HistoryViewModel,
    navigator: Navigator,
    times: Times,
    modifier: Modifier = Modifier,
) {
    val numbers = rememberPhoneNumberFormat()
    val lengths = rememberDurationFormat()
    val person = state.person
    val name = person.shownName(numbers)
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current

    TopBarPage(
        title = stringResource(R.string.everyday_history_title),
        navigator = navigator,
        modifier = modifier,
        actions = {
            if (person.id != null) {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.everyday_history_more_description),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.everyday_history_contact)) },
                            onClick = {
                                menuOpen = false
                                model.contact()
                            },
                        )
                        val number = person.number
                        if (number != null) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.everyday_history_copy_number)) },
                                onClick = {
                                    menuOpen = false
                                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                                    val display = numbers.display(number)
                                    clipboard?.setPrimaryClip(ClipData.newPlainText(name, display))
                                    model.numberCopied()
                                },
                            )
                        }
                        if (state.hasCalls) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.everyday_history_delete)) },
                                onClick = {
                                    menuOpen = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                }
            }
        },
    ) {
        if (state.access.needsNotice) {
            item(key = "access") {
                AccessNotice(FeatureId.Recents, state.access, navigator, Destination.of(Page.Home))
            }
        }
        if (person.id == null) {
            item(key = "nobody") { MessageRow(stringResource(R.string.everyday_contact_choose)) }
            return@TopBarPage
        }
        item(key = "hero") {
            val number = person.number?.takeIf { person.name != null }
            val detail = number?.let(numbers::display)
            Hero(
                name,
                person.avatarName,
                92.dp,
                detail = detail,
                spam = person.spam,
                avatarSubject = person.avatarSubject,
            )
        }
        item(key = "actions") { HistoryButtons(person, model) }
        if (state.calls.needsNotice) {
            item(key = "calls-paused") {
                AccessNotice(FeatureId.Calls, state.calls, navigator, Destination.of(Page.Home))
            }
        }
        historyList(state, model, navigator, times, lengths)
        if (state.hasCalls) {
            item(key = "delete") {
                SegmentedGroup {
                    ListRow(
                        stringResource(R.string.everyday_history_delete),
                        icon = Icons.Rounded.Delete,
                        danger = true,
                        onClick = { confirmDelete = true },
                    )
                }
            }
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = stringResource(R.string.everyday_history_delete_title),
            text = stringResource(R.string.everyday_history_delete_text, isolate(name)),
            confirm = stringResource(R.string.everyday_delete),
            onConfirm = model::delete,
            onDismiss = { confirmDelete = false },
        )
    }
}

@Composable
private fun HistoryButtons(person: Who, model: HistoryViewModel) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton(
            stringResource(R.string.everyday_call),
            model::call,
            Modifier.weight(1f),
            icon = Icons.Rounded.Call,
            style = ActionStyle.Filled,
            size = ActionSize.Medium,
            enabled = person.number != null,
        )
        ActionButton(
            stringResource(R.string.everyday_message),
            model::message,
            Modifier.weight(1f),
            icon = Icons.AutoMirrored.Rounded.Chat,
            size = ActionSize.Medium,
            enabled = person.number != null,
        )
        ActionButton(
            stringResource(R.string.everyday_history_contact),
            model::contact,
            Modifier.weight(1f),
            icon = Icons.Rounded.Person,
            size = ActionSize.Medium,
        )
    }
}

private fun LazyListScope.historyList(
    state: HistoryState,
    model: HistoryViewModel,
    navigator: Navigator,
    times: Times,
    lengths: DurationFormat,
) {
    when (val sections = state.sections) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(model::retry) }

        is Load.Ready -> {
            sections.value.forEach { section ->
                segmentedItems(
                    items = section.rows,
                    key = { it.key },
                    headingKey = "day:${section.day}",
                    heading = { stringResource(section.day.title) },
                ) { row, segment ->
                    SegmentBox(segment) { HistoryRowView(row, navigator, times, lengths) }
                }
            }
            val failed = state.olderEnd == HistoryEnd.Failed
            if (sections.value.isEmpty() && !state.access.needsNotice && !failed) {
                item(key = "none") { MessageRow(stringResource(R.string.everyday_no_calls)) }
            }
            historyEnd(
                state.olderEnd,
                state.moreAfter,
                any = state.hasCalls,
                paused = state.access.needsNotice,
                readMore = model::readMore,
                retry = model::retry,
            )
        }
    }
}
