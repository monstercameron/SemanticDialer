package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.model.CallKind
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalTabReselect
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.Dispatchers

/** The entry of Home: it reads what the app hands to pages. */
@Composable
internal fun HomePage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val telecom = LocalTelecom.current
    val features = LocalFeatures.current
    val time = LocalTimeSource.current
    val spam = LocalSpamCheck.current
    val model = viewModel(key = "everyday:home:${data.origin}") {
        HomeViewModel(data, telecom, features, time, spam, Dispatchers.Default)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator, onResume = model::resumed)
    HomeScreen(state, model, navigator, rememberTimes(state.now, time.zone()), modifier)
}

@Composable
private fun HomeScreen(
    state: HomeState,
    model: HomeViewModel,
    navigator: Navigator,
    times: Times,
    modifier: Modifier = Modifier,
) {
    val numbers = rememberPhoneNumberFormat()
    val title = stringResource(R.string.everyday_home_title)
    val listState = rememberLazyListState()
    val tabReselect = LocalTabReselect.current
    var managingFavorites by rememberSaveable { mutableStateOf(false) }
    var removingFavorite by remember { mutableStateOf<Favorite?>(null) }
    LaunchedEffect(tabReselect, listState) {
        tabReselect.collect { page ->
            if (page == Page.Home &&
                (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)
            ) {
                listState.animateScrollToItem(0)
            }
        }
    }
    PageColumn(modifier.semantics { paneTitle = title }, state = listState) {
        item(key = "search") { HomeSearchBar(navigator, Modifier.padding(bottom = 12.dp)) }
        val assistant = state.assistant
        if (assistant != null) {
            item(key = "banner") {
                AssistantBanner(
                    reason = assistant.reason,
                    onClick = { navigator.open(Page.Setup) },
                    onDismiss = model::dismissBanner,
                    modifier = Modifier.padding(bottom = 16.dp),
                )
            }
        }
        if (state.access.needsNotice) {
            item(key = "access") {
                AccessNotice(FeatureId.Recents, state.access, navigator, Destination.of(Page.Home))
            }
        }
        if (!state.access.needsNotice) {
            item(key = "favorites") {
                Column(Modifier.padding(bottom = 16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SectionTitle(stringResource(R.string.everyday_home_favorites))
                        TextButton(onClick = { managingFavorites = true }) {
                            Text(
                                stringResource(
                                    if (state.favorites.isEmpty()) {
                                        R.string.everyday_home_favorites_add
                                    } else {
                                        R.string.everyday_home_favorites_edit
                                    },
                                ),
                            )
                        }
                    }
                    if (state.favorites.isNotEmpty()) {
                        Favorites(
                            favorites = state.favorites,
                            layout = state.favoritesLayout,
                            onCall = { model.call(it.who, it.sim) },
                            onRemove = { removingFavorite = it },
                        )
                    }
                }
            }
        }
        item(key = "filters") { Filters(state, model) }
        recentCalls(state, model, navigator, times, numbers)
    }
    if (managingFavorites) {
        val contacts by model.allContacts.collectAsStateWithLifecycle(emptyList())
        ManageFavoritesDialog(
            contacts = contacts,
            onToggle = model::setFavorite,
            onDismiss = { managingFavorites = false },
        )
    }
    removingFavorite?.let { fav ->
        val personId = fav.who.id
        if (personId != null) {
            AlertDialog(
                onDismissRequest = { removingFavorite = null },
                title = {
                    Text(
                        stringResource(
                            R.string.everyday_home_favorites_remove_title,
                            fav.who.shownName(numbers),
                        ),
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            model.setFavorite(personId, false)
                            removingFavorite = null
                        },
                    ) {
                        Text(stringResource(R.string.everyday_home_favorites_remove_confirm))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { removingFavorite = null }) {
                        Text(stringResource(R.string.everyday_cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun Filters(state: HomeState, model: HomeViewModel) {
    Column(Modifier.padding(bottom = 8.dp)) {
        FilterChipRow(
            options = HomeFilter.entries.map { stringResource(it.label) },
            selected = state.filter.ordinal,
            onSelect = { model.choose(HomeFilter.entries[it]) },
        )
        if (state.places.isNotEmpty()) {
            FilterChipRow(
                options = listOf(stringResource(R.string.everyday_home_filter_anywhere)) +
                    state.places.map { it.name },
                selected = state.places.indexOfFirst { it.place == state.place } + 1,
                onSelect = { model.choosePlace(state.places.getOrNull(it - 1)?.place) },
            )
        }
    }
}

private fun LazyListScope.recentCalls(
    state: HomeState,
    model: HomeViewModel,
    navigator: Navigator,
    times: Times,
    numbers: PhoneNumberFormat,
) {
    when (val calls = state.calls) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(model::retry) }

        is Load.Ready -> {
            calls.value.forEach { section ->
                segmentedItems(
                    items = section.rows,
                    key = { "run:${it.id.value}" },
                    headingKey = "day:${section.day}",
                    heading = { stringResource(section.day.title) },
                ) { row, segment ->
                    SegmentBox(segment) { RecentCallRow(row, model, navigator, times, numbers) }
                }
            }
            // Without permission the list is empty because it was not read, and the notice says so.
            val empty = calls.value.isEmpty()
            if (empty && !state.access.needsNotice && state.olderEnd != HistoryEnd.Failed) {
                item(key = "none") { MessageRow(stringResource(R.string.everyday_no_calls)) }
            }
            historyEnd(
                state.olderEnd,
                state.moreAfter,
                any = !empty,
                paused = state.access.needsNotice,
                readMore = model::readMore,
                retry = model::retry,
            )
        }
    }
}

@Composable
private fun RecentCallRow(
    row: RecentRow,
    model: HomeViewModel,
    navigator: Navigator,
    times: Times,
    numbers: PhoneNumberFormat,
) {
    val who = row.who
    val shown = who.shownName(numbers)
    val person = who.id
    val scheme = MaterialTheme.colorScheme
    val callColors = LocalCallColors.current
    val isAlert = row.kind == CallKind.Missed || row.kind == CallKind.Blocked || who.spam
    val kindTint = row.kind.iconColor(who.spam)
    val detailTint = when {
        row.kind == CallKind.Missed || row.kind == CallKind.Blocked -> scheme.error
        who.spam || row.kind == CallKind.Rejected -> callColors.warn
        else -> scheme.onSurfaceVariant
    }
    CallRow(
        title = if (row.count > 1) stringResource(R.string.everyday_home_name_count, shown, row.count) else shown,
        detail = stringResource(R.string.everyday_home_detail, row.happened(numbers), times.inList(row.at)),
        avatarName = who.avatarName,
        avatarSubject = who.avatarSubject,
        spam = who.spam || row.kind == CallKind.Blocked,
        detailIcon = row.kind.icon,
        detailIconLabel = stringResource(row.kind.title),
        detailIconTint = kindTint,
        detailColor = detailTint,
        place = row.place,
        recorded = row.mark == CallMark.Recorded,
        alert = isAlert,
        onClickLabel = stringResource(R.string.everyday_home_history_action),
        onClick = person?.let { { navigator.open(Destination.History(it)) } },
        action = if (who.number == null) {
            null
        } else {
            {
                IconButton(onClick = { model.call(who, row.sim) }) {
                    Icon(
                        Icons.Rounded.Call,
                        contentDescription = stringResource(R.string.everyday_call_action, isolate(shown)),
                        tint = if (row.kind == CallKind.Blocked || who.spam) {
                            scheme.onSurfaceVariant
                        } else {
                            callColors.call
                        },
                    )
                }
            }
        },
    )
}

/** What happened, in words: the most telling thing known about the call. */
@Composable
private fun RecentRow.happened(numbers: PhoneNumberFormat): String {
    val blockedNumber = who.number?.takeIf { kind == CallKind.Blocked && who.name != null }
    return when {
        mark == CallMark.LeftMessage -> stringResource(R.string.everyday_home_detail_message)

        blockedNumber != null ->
            stringResource(R.string.everyday_home_detail_blocked_number, numbers.display(blockedNumber))

        else -> stringResource(
            when (kind) {
                CallKind.Incoming -> R.string.everyday_home_detail_incoming
                CallKind.Outgoing -> R.string.everyday_home_detail_outgoing
                CallKind.Missed -> R.string.everyday_home_detail_missed
                CallKind.Rejected -> R.string.everyday_home_detail_rejected
                CallKind.Blocked -> R.string.everyday_home_detail_blocked
                CallKind.Screened -> R.string.everyday_home_detail_screened
            },
        )
    }
}
