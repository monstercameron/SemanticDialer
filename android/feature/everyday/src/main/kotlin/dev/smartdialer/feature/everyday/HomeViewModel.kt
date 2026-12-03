package dev.smartdialer.feature.everyday

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallFilter
import dev.smartdialer.domain.data.CallPage
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.HistoryEnd
import dev.smartdialer.domain.data.Repositories
import dev.smartdialer.domain.data.linkRecords
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Party
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.SimId
import dev.smartdialer.model.VoiceMessage
import dev.smartdialer.ui.nav.Destination
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/** How many calls are read at a time. */
internal const val CALL_PAGE_SIZE = 50

/** Home: favorites and recent calls. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class HomeViewModel(
    private val data: Repositories,
    telecom: TelecomGateway,
    private val features: FeatureRegistry,
    private val time: TimeSource,
    private val spam: SpamCheck = SpamCheck.None,
    /** Where the rows are put together; the page gives a background one. */
    private val compute: CoroutineContext = EmptyCoroutineContext,
) : PageViewModel() {
    private val caller = Caller(data.origin, telecom)
    private val retry = Retry()
    private val clock = DayClock(time)

    private val filter = MutableStateFlow(HomeFilter.All)
    private val place = MutableStateFlow<PlaceId?>(null)
    private val limit = MutableStateFlow(CALL_PAGE_SIZE)

    /** The assistant banner stays away until the app starts again. */
    private val bannerDismissed = MutableStateFlow(false)

    /** [tagging] places, those some call was made at, and every saved name. */
    private data class Places(val used: List<PlaceTag>, val names: Map<PlaceId, String>)

    private data class Query(val filter: CallFilter, val limit: Int)

    /** What the rows tell besides the calls themselves. */
    private data class Details(
        val people: Map<PersonId, Person>,
        val recorded: Set<CallId>,
        val messages: List<VoiceMessage>,
        val prefs: Map<PersonId, PersonPrefs>,
        val spam: Set<PhoneNumber>,
    )

    private val places: Flow<Places> = combine(
        data.places.places().orElse(emptyList()),
        data.callLog.places().orElse(emptyList()),
        data.settings.places.value,
    ) { saved, tagged, settings ->
        if (!settings.tagging) return@combine Places(emptyList(), emptyMap())
        val ids = tagged.map { it.place }.toSet()
        Places(saved.filter { it.id in ids }.map { PlaceTag(it.id, it.name) }, saved.associate { it.id to it.name })
    }.distinctUntilChanged()

    // A filter for a place that has gone, or with tagging off, shows everything.
    // When no place filter is chosen, emit null immediately so call loading never waits on places.
    private val chosenPlace: Flow<PlaceId?> = place.flatMapLatest { chosen ->
        if (chosen == null) {
            flowOf(null)
        } else {
            places.map { known -> chosen.takeIf { id -> known.used.any { it.place == id } } }
        }
    }.distinctUntilChanged()

    private val query: Flow<Query> = combine(filter, chosenPlace, limit) { kind, at, most ->
        Query(kind.filter.copy(place = at), most)
    }.distinctUntilChanged()

    private val calls: Flow<Load<Pair<Query, CallPage>>> = retry.load {
        query.flatMapLatest { asked -> data.callLog.page(asked.filter, asked.limit).map { asked to it } }
    }

    /** The calls to show, and how their list goes on. */
    private data class Listed(
        val calls: Load<List<DaySection>>,
        val moreAfter: Int? = null,
        val end: HistoryEnd = HistoryEnd.More,
    )

    /** The numbers last found marked, which a longer page shows while it is checked. */
    @Volatile
    private var marked = emptySet<PhoneNumber>()

    private val sections: Flow<Listed> = calls.flatMapLatest { load ->
        if (load !is Load.Ready) {
            flowOf(Listed(if (load == Load.Failed) Load.Failed else Load.Loading))
        } else {
            val (asked, page) = load.value
            val list = page.calls
            val ids = list.mapNotNull { it.party.personId }.toSet()
            val numbers = list.mapNotNull { (it.party as? Party.Known)?.number }.toSet()
            val details = combine(
                data.contacts.people(ids).orElse(emptyMap()),
                recorded(list).onStart { emit(emptySet()) },
                data.messages.messages(limit = asked.limit).orElse(emptyList()).onStart { emit(emptyList()) },
                data.personPrefs.changed().orElse(emptyMap()).onStart { emit(emptyMap()) },
                spam.marked(numbers).onEach { marked = it }.onStart { emit(marked) },
                ::Details,
            )
            combine(details, places.onStart { emit(Places(emptyList(), emptyMap())) }, clock.now) { detail, known, now ->
                val shown = homeSections(
                    list,
                    detail.people,
                    detail.recorded,
                    detail.messages,
                    known.names,
                    detail.prefs,
                    now,
                    time.zone(),
                    detail.spam,
                )
                Listed(Load.Ready(shown), asked.limit.takeIf { page.end == HistoryEnd.More }, page.end)
            }
        }
    }.flowOn(compute)

    /**
     * Which of [calls] were recorded, by the ids the history has for them. Only the records that
     * may be about these calls are read, and only their recordings.
     */
    private fun recorded(calls: List<CallEntry>): Flow<Set<CallId>> = data.notes.savedFor(calls)
        .orElse(emptyMap())
        .map { saved -> linkRecords(calls, saved) }
        .distinctUntilChanged()
        .flatMapLatest { links ->
            data.recordings.forCalls(links.keys + calls.map { it.id }).orElse(emptyList()).map { found ->
                found.map { links[it.call] ?: it.call }.toSet()
            }
        }

    private val favorites: Flow<List<Favorite>> = combine(
        data.contacts.favorites().orElse(emptyList()),
        data.personPrefs.changed().orElse(emptyMap()),
    ) { people, prefs ->
        people.map { Favorite(Who(it.id, it.name, it.primaryNumber?.number), prefs[it.id]?.sim) }
    }

    // The sample phone's assistant is always shown as paused, so that the banner can be seen.
    private val assistant: Flow<CapabilityState.Paused?> = combine(
        bannerDismissed,
        if (data.origin == DataOrigin.Sample) {
            flowOf(CapabilityState.Paused(PauseReason.ShizukuNotRunning, Fix.StartShizuku))
        } else {
            features.state(FeatureId.AutoScreening)
        },
    ) { dismissed, state ->
        (state as? CapabilityState.Paused)?.takeUnless { dismissed || it.unchecked }
    }

    private data class Chrome(
        val access: CapabilityState,
        val assistant: CapabilityState.Paused?,
        val filter: HomeFilter,
        val places: List<PlaceTag>,
        val place: PlaceId?,
    )

    private val chrome: Flow<Chrome> = combine(
        features.access(data.origin, FeatureId.Recents),
        assistant,
        filter,
        places,
        chosenPlace,
    ) { access, banner, kind, known, at -> Chrome(access, banner, kind, known.used, at) }

    val state: StateFlow<HomeState> = combine(
        chrome,
        favorites,
        data.settings.appearance.value,
        sections,
        clock.now,
    ) { top, people, appearance, listed, now ->
        HomeState(
            access = top.access,
            assistant = top.assistant,
            favorites = people,
            favoritesLayout = appearance.favoritesLayout,
            filter = top.filter,
            places = top.places,
            place = top.place,
            calls = listed.calls,
            moreAfter = listed.moreAfter,
            olderEnd = listed.end,
            now = now,
        )
    }.asState(HomeState(now = time.now()))

    fun choose(kind: HomeFilter) {
        filter.value = kind
        limit.value = CALL_PAGE_SIZE
    }

    fun choosePlace(id: PlaceId?) {
        place.value = id
        limit.value = CALL_PAGE_SIZE
    }

    /** Reads further back, once the end of what was read, [after] calls, is on screen. */
    fun readMore(after: Int) {
        limit.value = after + CALL_PAGE_SIZE
    }

    fun dismissBanner() {
        bannerDismissed.value = true
    }

    fun retry() = retry.again()

    fun resumed() = clock.refresh()

    /** All contacts, collected only while the user opens the Manage Favorites picker. */
    val allContacts: Flow<List<Contact>>
        get() = data.contacts.contacts().orElse(emptyList())

    fun setFavorite(person: PersonId, favorite: Boolean) {
        save(R.string.everyday_contact_favorite_failed) {
            data.contacts.setFavorite(person, favorite)
        }
    }

    /** Calls this person, or opens their page when no number is known. */
    fun call(who: Who, sim: SimId?) {
        val person = who.id ?: return
        val number = who.number
        if (number == null) {
            emit(PageEvent.Open(Destination.Contact(person)))
            return
        }
        viewModelScope.launch {
            val chosen = caller.simFor(number, person, sim, data) {
                emit(PageEvent.Say(R.string.everyday_keypad_sim_unknown))
            }
            caller.call(number, chosen, person).event?.let(::emit)
        }
    }
}
