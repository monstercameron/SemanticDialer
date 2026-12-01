package dev.smartdialer.feature.everyday

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.ContactRepository
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.SearchField
import dev.smartdialer.domain.data.SearchHit
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.lists.NumberLookupResult
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.model.Contact
import dev.smartdialer.model.Person
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.Instant

/** The most results of one kind. */
private const val SEARCH_LIMIT = 100

/**
 * Typing pauses this long before notes and transcripts are searched, as that reads and opens them
 * page by page. Typing on cancels a search that has begun.
 */
internal const val SEARCH_PAUSE_MILLIS = 150L

/** Where in a call's record text is looked for, in the order the first match is chosen. */
private val searchedFields =
    listOf(SearchField.Note, SearchField.TimedNote, SearchField.Summary, SearchField.Transcript)

/** One place where the search text appears in notes or transcripts. */
@Immutable
internal sealed interface TextMatch {
    val who: Who
    val key: String

    /** In the user's note about a person. */
    data class InContactNote(override val who: Who, val person: PersonId, val text: String) : TextMatch {
        override val key get() = "note:${person.value}"
    }

    /** In what is written about a call. */
    data class InCall(override val who: Who, val hit: SearchHit) : TextMatch {
        override val key get() = "call:${hit.call.value}"
    }
}

/** A match and whom it is about, to be labelled once the number has been checked. */
private data class Found(val match: TextMatch, val caller: Who, val person: Person?) {
    fun labelled(spam: Set<PhoneNumber>): TextMatch {
        val who = caller.copy(spam = likelySpam(person, caller.number, spam))
        return when (match) {
            is TextMatch.InContactNote -> match.copy(who = who)
            is TextMatch.InCall -> match.copy(who = who)
        }
    }
}

@Immutable
internal data class SearchState(
    /** The text, without outer spaces, that [inText] was searched for. */
    val wanted: String = "",
    val contacts: Load<List<Contact>> = Load.Loading,
    val inText: Load<List<TextMatch>> = Load.Ready(emptyList()),
    val access: CapabilityState = CapabilityState.Paused(PauseReason.Unknown),
    val now: Instant = Instant.EPOCH,
    /** What the imported lists say about a typed number, or null when no number is typed. */
    val listed: NumberCheck? = null,
)

/** Search over contacts, contact notes, call notes and transcripts, and number look-up. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class SearchViewModel(
    private val origin: DataOrigin,
    private val contacts: ContactRepository,
    private val prefs: PersonPrefsRepository,
    private val notes: CallNotesRepository,
    features: FeatureRegistry,
    time: TimeSource,
    spam: SpamCheck = SpamCheck.None,
    lookups: NumberLookups? = null,
) : PageViewModel() {
    private val retry = Retry()
    private val clock = DayClock(time)
    private val text = MutableStateFlow("")

    /** Counts the times the page was shown, so that text changed elsewhere is searched again. */
    private val shown = MutableStateFlow(0)

    /** What is in the search field. */
    val query: StateFlow<String> = text.asStateFlow()

    private val wanted = text.map { it.trim() }.distinctUntilChanged()

    private val people: Flow<Load<List<Contact>>> =
        retry.load { wanted.flatMapLatest { contacts.contacts(it) } }

    private val inText: Flow<Pair<String, Load<List<TextMatch>>>> = combine(wanted, shown, ::Pair)
        .flatMapLatest { (words, _) ->
            if (words.isEmpty()) {
                flowOf(words to Load.Ready(emptyList()))
            } else {
                retry.load {
                    flow {
                        delay(SEARCH_PAUSE_MILLIS)
                        val found = search(words)
                        // What was found does not wait for the spam check.
                        emitAll(
                            spam.marked(found.mapNotNull { it.caller.number }.toSet())
                                .onStart { emit(emptySet()) }
                                .map { marked -> found.map { it.labelled(marked) } },
                        )
                    }
                }
                    // The results of the text before stay until these are there.
                    .filter { it != Load.Loading }
                    .map { words to it }
            }
        }

    // The user's own lists say nothing on a sample page.
    private val ownLookups = lookups.takeIf { origin == DataOrigin.Real }

    private val listed: Flow<NumberCheck?> = combine(wanted, shown, ::Pair).flatMapLatest { (words, _) ->
        val number = numberToLookUp(words)
        if (ownLookups == null || number == null) {
            flowOf(null)
        } else {
            flow {
                // The answer for other text is taken down at once.
                emit(null)
                delay(SEARCH_PAUSE_MILLIS)
                val contact = contacts.lookup(number) as? Contact
                emit(
                    if (contact != null) {
                        NumberCheck.Contact(contact.name)
                    } else {
                        NumberCheck.Looked(ownLookups.lookUp(number))
                    },
                )
            }.orElse(NumberCheck.Looked(NumberLookupResult.Unavailable))
        }
    }

    val state: StateFlow<SearchState> = combine(
        people,
        inText,
        features.access(origin, FeatureId.Recents),
        clock.now,
        listed,
    ) { found, (words, matches), access, now, check ->
        SearchState(words, found, matches, access, now, check)
    }.asState(SearchState(now = time.now()))

    private suspend fun search(words: String): List<Found> {
        val written = prefs.searchNotes(words, SEARCH_LIMIT)
        val hits = notes.search(words, SEARCH_LIMIT, searchedFields)
        val ids = written.map { it.person }.toSet() + hits.mapNotNull { it.saved.party.personId }
        val names = contacts.people(ids).orElse(emptyMap()).first()
        val inNotes = written.map {
            val person = names[it.person] ?: personFromNumber(it.person)
            val number = person?.primaryNumber?.number
            val who = Who(it.person, person?.name, number)
            Found(TextMatch.InContactNote(who, it.person, it.note), who, person)
        }
        val inCalls = hits.map {
            val who = whoIs(it.saved.party, names)
            // The record keeps the name shown at the time.
            val named = who.copy(name = who.name ?: it.saved.name)
            Found(TextMatch.InCall(named, it), named, who.id?.let(names::get))
        }
        return inNotes.sortedBy { it.caller.avatarName.lowercase() } + inCalls
    }

    fun type(value: String) {
        text.value = value
    }

    fun retry() = retry.again()

    fun resumed() {
        clock.refresh()
        shown.value += 1
    }
}

/** A short piece of [text] around the first place [query] appears. */
internal fun excerpt(text: String, query: String): String {
    val oneLine = text.replace('\n', ' ')
    val at = oneLine.indexOf(query, ignoreCase = true).coerceAtLeast(0)
    val start = (at - 30).coerceAtLeast(0)
    val end = (at + query.length + 50).coerceAtMost(oneLine.length)
    return (if (start > 0) "…" else "") + oneLine.substring(start, end).trim() + if (end < oneLine.length) "…" else ""
}
