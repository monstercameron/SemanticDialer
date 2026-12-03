// What Home shows, as data.

package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.SimId
import dev.smartdialer.model.VoiceMessage
import java.time.Instant
import java.time.ZoneId

/** The kinds of call Home can be narrowed to. */
internal enum class HomeFilter(@param:StringRes val label: Int, val filter: CallFilter) {
    All(R.string.everyday_home_filter_all, CallFilter()),
    Missed(R.string.everyday_home_filter_missed, CallFilter(kinds = setOf(CallKind.Missed))),
    Contacts(R.string.everyday_home_filter_contacts, CallFilter(contactsOnly = true)),
    Screened(R.string.everyday_home_filter_screened, CallFilter(kinds = setOf(CallKind.Screened))),
    Spam(R.string.everyday_home_filter_spam, CallFilter(kinds = setOf(CallKind.Blocked))),
}

/** What is worth saying about a call besides its kind. */
internal enum class CallMark { None, Recorded, LeftMessage }

/** One row of recent calls: a run of calls, worded by its newest. */
@Immutable
internal data class RecentRow(
    val id: CallId,
    val who: Who,
    val kind: CallKind,
    val count: Int,
    val at: Instant,
    val mark: CallMark = CallMark.None,
    /** The place's name now, when places are tagged and it still exists. */
    val place: String? = null,
    /** The SIM chosen for this person. */
    val sim: SimId? = null,
)

@Immutable
internal data class DaySection(val day: DayGroup, val rows: List<RecentRow>)

@Immutable
internal data class Favorite(val who: Who, val sim: SimId? = null)

@Immutable
internal data class HomeState(
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    /** Why the assistant is paused, or null when there is no banner to show. */
    val assistant: CapabilityState.Paused? = null,
    val favorites: List<Favorite> = emptyList(),
    val favoritesLayout: FavoritesLayout = FavoritesLayout.Row,
    val filter: HomeFilter = HomeFilter.All,
    /** The places calls can be narrowed to; empty when places are not tagged. */
    val places: List<PlaceTag> = emptyList(),
    val place: PlaceId? = null,
    val calls: Load<List<DaySection>> = Load.Loading,
    /** How many calls were asked for, when there may be more. */
    val moreAfter: Int? = null,
    /** What lies past the calls shown. */
    val olderEnd: HistoryEnd = HistoryEnd.More,
    val now: Instant = Instant.EPOCH,
)

/** Groups [calls], newest first, into the sections of Home. */
internal fun homeSections(
    calls: List<CallEntry>,
    people: Map<PersonId, Person>,
    recorded: Set<CallId>,
    messages: List<VoiceMessage>,
    /** The names of the places to tag rows with. */
    places: Map<PlaceId, String>,
    prefs: Map<PersonId, PersonPrefs>,
    now: Instant,
    zone: ZoneId,
    /** The numbers marked as likely spam. */
    spam: Set<PhoneNumber> = emptySet(),
): List<DaySection> = callRuns(calls, zone)
    .groupBy { dayGroup(it.latest.startedAt, now, zone) }
    .toSortedMap()
    .map { (day, runs) ->
        DaySection(
            day,
            runs.map { run ->
                val call = run.latest
                val who = whoIs(call.party, people, spam)
                RecentRow(
                    id = call.id,
                    who = who,
                    kind = call.kind,
                    count = run.count,
                    at = call.startedAt,
                    mark = when {
                        run.calls.any { it.id in recorded } -> CallMark.Recorded
                        run.calls.any { messageFor(it, messages) != null } -> CallMark.LeftMessage
                        else -> CallMark.None
                    },
                    place = call.place?.let { places[it.place] },
                    sim = who.id?.let { prefs[it]?.sim },
                )
            },
        )
    }
