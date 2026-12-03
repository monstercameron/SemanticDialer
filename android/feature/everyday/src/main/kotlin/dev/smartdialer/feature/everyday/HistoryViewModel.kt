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
import dev.smartdialer.domain.data.linkSpans
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Recording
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import java.time.Instant
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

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
    spam: SpamCheck = SpamCheck.None,
    /** Where the rows are put together; the page gives a background one. */
    private val compute: CoroutineContext = EmptyCoroutineContext,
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
            data.contacts.personOrNumber(id).orElse(null).onStart { emit(null) },
            data.personPrefs.prefs(id).orElse(PersonPrefs(id)).onStart { emit(PersonPrefs(id)) },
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

    /** The records, the list they make, and how far the calls among them reach. */
    private data class Read(
        val records: PersonRecords,
        val moreAfter: Int?,
        val end: HistoryEnd,
        val sections: List<HistorySection> = emptyList(),
    )

    /** What was saved about the calls of one page of the history. */
    private data class Saved(val notes: List<CallNotes>, val recordings: List<Recording>)

    /**
     * The person's records as far back as [page] reaches, and the recordings of those and of its
     * calls. While older calls are still to be read, so are their records. When there are none, or
     * they cannot be read, every record is shown, as it may be all there is of a call.
     */
    private fun savedAlong(person: PersonId, page: CallPage): Flow<Saved> {
        val reach = if (page.end == HistoryEnd.More) page.calls.lastOrNull() else null
        val since = reach?.let { linkSpans(listOf(it)).firstOrNull()?.start ?: it.startedAt }
        return data.notes.list(NotesFilter(person, since), Int.MAX_VALUE)
            .orElse(emptyList())
            .flatMapLatest { notes ->
                val ids = (page.calls.map { it.id } + notes.map { it.id }).toSet()
                data.recordings.forCalls(ids).orElse(emptyList()).map { Saved(notes, it) }
            }
    }

    private val records: Flow<Load<Read>> = retry.load {
        if (id == null) {
            flowOf(Read(PersonRecords(), null, HistoryEnd.Complete))
        } else {
            val paged = calls.flatMapLatest { (most, page) ->
                savedAlong(id, page)
                    .onStart { emit(Saved(emptyList(), emptyList())) }
                    .map { saved -> Triple(most, page, saved) }
            }
            combine(
                paged,
                data.messages.messages(MessageFilter(person = id), Int.MAX_VALUE)
                    .orElse(emptyList())
                    .onStart { emit(emptyList()) },
                places.onStart { emit(emptyMap()) },
                clock.now,
            ) { (most, page, saved), messages, names, now ->
                val known = PersonRecords(page.calls, saved.notes, saved.recordings, messages, names)
                Read(
                    known,
                    most.takeIf { page.end == HistoryEnd.More },
                    page.end,
                    historySections(historyRows(known, time.zone()), now, time.zone()),
                )
            }.flowOn(compute)
        }
    }

    private val access = combine(
        features.access(origin, FeatureId.Recents),
        features.access(origin, FeatureId.Calls),
        ::Pair,
    )

    val state: StateFlow<HistoryState> = combine(shown, records, access, clock.now) { who, load, device, now ->
        val person = who.person
        val ready = (load as? Load.Ready)?.value
        // A number can be called even when the contacts cannot say who has it.
        val number = person?.primaryNumber?.number
            ?: ready?.records?.calls?.firstNotNullOfOrNull { whoIs(it.party, emptyMap()).number }
        HistoryState(
            person = Who(id, person?.name, number),
            sim = who.prefs?.sim,
            sections = when (load) {
                Load.Loading -> Load.Loading
                Load.Failed -> Load.Failed
                is Load.Ready -> Load.Ready(load.value.sections)
            },
            hasCalls = ready?.records?.calls?.isNotEmpty() == true,
            moreAfter = ready?.moreAfter,
            olderEnd = ready?.end ?: HistoryEnd.More,
            access = device.first,
            calls = device.second,
            now = now,
        ) to person
    }
        .withSpam(spam) { (page, _) -> setOfNotNull(page.person.number) }
        .map { (shown, marked) ->
            val (page, person) = shown
            page.copy(person = page.person.copy(spam = likelySpam(person, page.person.number, marked)))
        }
        .asState(HistoryState(person = Who(id), now = time.now()))

    fun retry() = retry.again()

    fun resumed() = clock.refresh()

    fun readMore(after: Int) {
        limit.value = after + CALL_PAGE_SIZE
    }

    fun call() {
        val person = id ?: return
        val number = state.value.person.number ?: return
        val sim = state.value.sim
        viewModelScope.launch {
            val chosen = caller.simFor(number, person, sim, data) {
                emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown))
            }
            caller.call(number, chosen, person).event?.let(::emit)
        }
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

    fun numberCopied() = emit(PageEvent.Say(R.string.everyday_history_number_copied))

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
