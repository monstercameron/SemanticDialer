package dev.smartdialer.feature.everyday

import android.content.res.Resources
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.CountOf
import dev.smartdialer.ui.format.DurationFormat
import dev.smartdialer.ui.format.PhoneNumberFormat
import dev.smartdialer.ui.format.countText
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.PaneRole
import dev.smartdialer.ui.components.SearchField as SearchBox

/** The entry of Search: it reads what the app hands to pages. */
@Composable
internal fun SearchPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val data = LocalRepositories.current
    val features = LocalFeatures.current
    val time = LocalTimeSource.current
    val spam = LocalSpamCheck.current
    val lookups = LocalNumberLookups.current
    val model = viewModel(key = "everyday:search:${data.origin}") {
        SearchViewModel(data.origin, data.contacts, data.personPrefs, data.notes, features, time, spam, lookups)
    }
    val state by model.state.collectAsStateWithLifecycle()
    PageEffects(model, navigator, onResume = model::resumed)
    SearchScreen(state, model, navigator, rememberTimes(state.now, time.zone()), modifier)
}

@Composable
private fun SearchScreen(
    state: SearchState,
    model: SearchViewModel,
    navigator: Navigator,
    times: Times,
    modifier: Modifier = Modifier,
) {
    val query by model.query.collectAsStateWithLifecycle()
    val numbers = rememberPhoneNumberFormat()
    val showBack = navigator.canGoBack && LocalPaneInfo.current.role != PaneRole.Detail
    val title = stringResource(R.string.everyday_search_title)
    val where = rememberWhere(times)

    PageColumn(modifier.semantics { paneTitle = title }) {
        item(key = "field") {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showBack) {
                    IconButton(onClick = { navigator.back() }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.everyday_search_back_description),
                        )
                    }
                }
                SearchBox(
                    query,
                    model::type,
                    stringResource(R.string.everyday_search_contacts),
                    Modifier.weight(1f),
                    autoFocus = true,
                )
            }
        }
        if (state.access.needsNotice) {
            item(key = "access") {
                AccessNotice(FeatureId.Recents, state.access, navigator, Destination.of(Page.Search))
            }
        }
        contactResults(state, model, navigator, numbers)
        listResults(state.listed)
        textResults(state, model, navigator, numbers, where)
    }
}

private fun LazyListScope.contactResults(
    state: SearchState,
    model: SearchViewModel,
    navigator: Navigator,
    numbers: PhoneNumberFormat,
) {
    when (val contacts = state.contacts) {
        Load.Loading -> item(key = "loading") { LoadingRow() }

        Load.Failed -> item(key = "failed") { FailedRow(model::retry) }

        is Load.Ready -> if (contacts.value.isNotEmpty()) {
            segmentedItems(
                items = contacts.value,
                key = { "contact:${it.id.value}" },
                headingKey = "count",
                heading = { countText(CountOf.Contacts, contacts.value.size) },
            ) { contact, segment ->
                SegmentRow(
                    title = contact.name,
                    segment = segment,
                    onClick = { navigator.open(Destination.Contact(contact.id)) },
                    supporting = contact.primaryNumber?.number?.let(numbers::display),
                    leading = { Avatar(contact.name, subject = AvatarSubject(contact.id)) },
                )
            }
        } else if (!state.access.needsNotice) {
            item(key = "count") {
                SectionTitle(countText(CountOf.Contacts, 0), Modifier.announceChanges())
            }
            item(key = "none") {
                SegmentedGroup {
                    ListRow(
                        title = stringResource(R.string.everyday_search_none),
                        icon = Icons.Rounded.SearchOff,
                    )
                }
            }
        }
    }
}

private fun LazyListScope.textResults(
    state: SearchState,
    model: SearchViewModel,
    navigator: Navigator,
    numbers: PhoneNumberFormat,
    where: Where,
) {
    when (val matches = state.inText) {
        Load.Loading -> item(key = "text-loading") { LoadingRow() }

        Load.Failed -> item(key = "text-failed") { FailedRow(model::retry) }

        is Load.Ready -> if (matches.value.isNotEmpty()) {
            segmentedItems(
                items = matches.value,
                key = { it.key },
                headingKey = "text",
                heading = { stringResource(R.string.everyday_search_in_text) },
            ) { match, segment ->
                val name = match.who.shownName(numbers)
                // A note or a line of a transcript can be long: it is cut down once, not at every draw.
                val found = remember(match, state.wanted, where) {
                    when (match) {
                        is TextMatch.InContactNote -> where.contactNote(match.text, state.wanted)
                        is TextMatch.InCall -> where.call(match.hit, state.wanted)
                    }
                }
                SegmentRow(
                    title = name,
                    segment = segment,
                    onClick = {
                        navigator.open(
                            when (match) {
                                is TextMatch.InContactNote -> Destination.Contact(match.person)
                                is TextMatch.InCall -> Destination.CallNotes(match.hit.call)
                            },
                        )
                    },
                    supporting = found,
                    leading = {
                        Avatar(match.who.avatarName, spam = match.who.spam, subject = match.who.avatarSubject)
                    },
                    trailing = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null) },
                )
            }
        }
    }
}

/** Words where a match was found, with the text around it. */
private class Where(
    val contactNote: (text: String, query: String) -> String,
    val call: (hit: SearchHit, query: String) -> String,
)

@Composable
private fun rememberWhere(times: Times): Where {
    val resources = LocalResources.current
    val lengths = rememberDurationFormat()

    return remember(resources, lengths, times) { where(resources, lengths, times) }
}

private fun where(resources: Resources, lengths: DurationFormat, times: Times): Where {
    fun match(place: String, text: String, query: String) =
        resources.getString(R.string.everyday_search_match, place, excerpt(text, query))

    return Where(
        contactNote = { text, query ->
            match(resources.getString(R.string.everyday_search_contact_note), text, query)
        },
        call = { hit, query ->
            val at = hit.at?.let(lengths::clock)
            val place = when (hit.field) {
                SearchField.Summary -> resources.getString(R.string.everyday_search_summary)

                SearchField.TimedNote -> if (at == null) {
                    resources.getString(R.string.everyday_search_note)
                } else {
                    resources.getString(R.string.everyday_search_note_at, at)
                }

                SearchField.Transcript -> if (at == null) {
                    resources.getString(R.string.everyday_search_transcript)
                } else {
                    resources.getString(R.string.everyday_search_transcript_at, at)
                }

                // Only the fields above and the user's note are searched.
                else -> resources.getString(R.string.everyday_search_note)
            }
            val dated = resources.getString(
                R.string.everyday_search_where_when,
                place,
                times.dayAndTime(hit.saved.startedAt),
            )
            match(dated, hit.text, query)
        },
    )
}
