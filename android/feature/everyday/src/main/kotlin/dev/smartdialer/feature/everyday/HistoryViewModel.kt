package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallPage
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

@Immutable
internal data class HistoryState(
    val person: Who = Who(),
    /** The SIM chosen for calling them. */
    val sim: SimId? = null,
    val sections: Load<List<HistorySection>> = Load.Loading,
    /** The history lists calls with them, so there is something to delete. */
    val hasCalls: Boolean = false,
    /** How many calls were asked for, when there may be more. */
    val moreAfter: Int? = null,
    /** What lies past the calls shown. */
    val olderEnd: HistoryEnd = HistoryEnd.More,
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    val calls: CapabilityState = CapabilityState.Available,
    val now: Instant = Instant.EPOCH,
)

/** The history with one person, [id], or with nobody when null. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class HistoryViewModel(
    private val id: PersonId?,
    private val data: Repositories,
    telecom: TelecomGateway,
    features: FeatureRegistry,
    private val time: TimeSource,
    spam: StateFlow<Set<PhoneNumber>> = MutableStateFlow(emptySet()),
) : PageViewModel() {
    private val origin = data.origin
    private val caller = Caller(origin, telecom)
    private val retry = Retry()
    private val clock = DayClock(time)
    private val limit = MutableStateFlow(CALL_PAGE_SIZE)

    private data class Shown(val person: Person?, val prefs: PersonPrefs?)

    private val shown: Flow<Shown> = if (id == null) {
        flowOf(Shown(null, null))
    } else {
        combine(
            data.contacts.personOrNumber(id).orElse(null),
            data.personPrefs.prefs(id).orElse(PersonPrefs(id)),
            ::Shown,
        )
    }

    private val calls: Flow<Pair<Int, CallPage>> = limit.flatMapLatest { most ->
        if (id == null) {
            flowOf(most to CallPage(emptyList(), HistoryEnd.Complete))
        } else {
            data.callLog.page(CallFilter(person = id), most).map { most to it }
        }
    }

    private val places = combine(data.places.places().orElse(emptyList()), data.settings.places.value) { saved, own ->
        if (own.tagging) saved.associate { it.id to it.name } else emptyMap()
    }

    /** The records, and how far the calls among them reach. */
    private data class Read(val records: PersonRecords, val moreAfter: Int?, val end: HistoryEnd)

    private val records: Flow<Load<Read>> = retry.load {
        if (id == null) {
            flowOf(Read(PersonRecords(), null, HistoryEnd.Complete))
        } else {
            combine(
                calls,
                data.notes.list(NotesFilter(person = id), Int.MAX_VALUE).orElse(emptyList()),
                data.recordings.recordings(Int.MAX_VALUE).orElse(emptyList()),
                data.messages.messages(MessageFilter(person = id), Int.MAX_VALUE).orElse(emptyList()),
                places,
            ) { (most, page), notes, recordings, messages, names ->
                Read(
                    PersonRecords(page.calls, notes, recordings, messages, names),
                    most.takeIf { page.end == HistoryEnd.More },
                    page.end,
                )
            }
        }
    }

    private val access = combine(
        features.access(origin, FeatureId.Recents),
        features.access(origin, FeatureId.Calls),
        ::Pair,
    )

    private val marked = combine(clock.now, spam, ::Pair)

    val state: StateFlow<HistoryState> = combine(shown, records, access, marked) { who, load, device, (now, spam) ->
        val person = who.person
        val ready = (load as? Load.Ready)?.value
        // A number can be called even when the contacts cannot say who has it.
        val number = person?.primaryNumber?.number
            ?: ready?.records?.calls?.firstNotNullOfOrNull { whoIs(it.party, emptyMap()).number }
        HistoryState(
            person = Who(id, person?.name, number, likelySpam(person, number, spam)),
            sim = who.prefs?.sim,
            sections = when (load) {
                Load.Loading -> Load.Loading

                Load.Failed -> Load.Failed

                is Load.Ready -> Load.Ready(
                    historySections(historyRows(load.value.records, time.zone()), now, time.zone()),
                )
            },
            hasCalls = ready?.records?.calls?.isNotEmpty() == true,
            moreAfter = ready?.moreAfter,
            olderEnd = ready?.end ?: HistoryEnd.More,
            access = device.first,
            calls = device.second,
            now = now,
        )
    }.asState(HistoryState(person = Who(id), now = time.now()))

    fun retry() = retry.again()

    fun resumed() = clock.refresh()

    fun readMore(after: Int) {
        limit.value = after + CALL_PAGE_SIZE
    }

    fun call() {
        val person = id ?: return
        val number = state.value.person.number ?: return
        val sim = state.value.sim
        viewModelScope.launch { caller.call(number, sim, person).event?.let(::emit) }
    }

    fun message() {
        val number = state.value.person.number ?: return
        emit(
            if (origin == DataOrigin.Sample) {
                PageEvent.Say(R.string.everyday_not_enabled)
            } else {
                PageEvent.External(ExternalRequest.SendText(number))
            },
        )
    }

    fun more() = emit(PageEvent.Say(R.string.everyday_not_enabled))

    fun contact() {
        id?.let { emit(PageEvent.Open(Destination.Contact(it))) }
    }

    /** Removes the calls with this person from the history. */
    fun delete() {
        val person = id ?: return
        save(R.string.everyday_history_delete_failed) {
            data.callLog.deleteHistory(person)
            // The phone may refuse without saying so, such as without the permission to write.
            if (data.callLog.calls(CallFilter(person = person), 1).first().isNotEmpty()) {
                emit(PageEvent.Say(R.string.everyday_history_delete_failed))
            }
        }
    }
}
