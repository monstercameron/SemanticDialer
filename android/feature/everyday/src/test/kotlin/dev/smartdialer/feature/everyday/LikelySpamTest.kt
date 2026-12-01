package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.personId
import dev.smartdialer.domain.data.samePhone
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.time.Duration

private val SPAMMER = PhoneNumber("(212) 555-0199")

/** The same phone as [SPAMMER], written the way a list may write it. */
private val LISTED = PhoneNumber("+12125550199")

private val SPAM_CALL = CallEntry(
    CallId("spam"),
    Party.Known(SPAMMER),
    CallKind.Blocked,
    NOW.minus(Duration.ofHours(1)),
)

/** More than the 300 newest calls that were once all that was checked. */
private const val NEWER_CALLS = 350

class LikelySpamTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val spam = MutableStateFlow(setOf(LISTED))
    private val telecom = FakeTelecom()

    /** The numbers each check was asked about. */
    private val asked = mutableListOf<Set<PhoneNumber>>()

    /** As the app's check: of the numbers asked about, those the list has now. */
    private val check = SpamCheck { numbers ->
        asked += numbers
        spam.map { listed -> numbers.filter { number -> listed.any { samePhone(it, number) } }.toSet() }
    }

    private suspend fun repositories(): FakeRepositories = filledRepositories().also { it.callLog.put(SPAM_CALL) }

    @Test
    fun onlyAListedNumberOfSomeoneWhoIsNotAContactIsLabelled() {
        assertTrue(likelySpam(null, SPAMMER, setOf(LISTED)))
        assertFalse(likelySpam(null, SPAMMER, emptySet()))
        assertFalse(likelySpam(null, PhoneNumber("(212) 555-0100"), setOf(LISTED)))
        assertFalse(likelySpam(null, null, setOf(LISTED)))
        assertFalse(likelySpam(ADA, ADA.numbers.first().number, setOf(ADA.numbers.first().number)))
    }

    @Test
    fun homeMarksTheRowsOfListedNumbersAndFollowsTheList() = main.run {
        val fakes = repositories()
        val home = HomeViewModel(fakes.repositories, telecom, allAvailable(), main.time(), check)
        val state = watch(home.state)

        fun marked() = (state().calls as Load.Ready).value.flatMap { it.rows }.filter { it.who.spam }.map { it.id }

        assertEquals(listOf(SPAM_CALL.id), marked())

        spam.value = emptySet()
        assertEquals(emptyList<CallId>(), marked())
    }

    /** [SPAM_CALL] behind more newer calls, from other numbers, than were once looked at. */
    private suspend fun buried(): FakeRepositories = repositories().also { fakes ->
        repeat(NEWER_CALLS) { index ->
            fakes.callLog.put(
                CallEntry(
                    CallId("newer-$index"),
                    Party.Known(PhoneNumber("41555${50_000 + index}")),
                    CallKind.Incoming,
                    NOW.minus(Duration.ofSeconds(index + 1L)),
                ),
            )
        }
    }

    @Test
    fun anOldListedCallIsMarkedOnceItsPageIsLoaded() = main.run {
        val home = HomeViewModel(buried().repositories, telecom, allAvailable(), main.time(), check)
        val state = watch(home.state)

        fun rows() = (state().calls as Load.Ready).value.flatMap { it.rows }

        assertTrue(rows().none { it.id == SPAM_CALL.id })
        // Only what is loaded is asked about.
        assertTrue(asked.none { SPAMMER in it })

        while (rows().none { it.id == SPAM_CALL.id }) home.readMore(checkNotNull(state().moreAfter))

        assertEquals(listOf(SPAM_CALL.id), rows().filter { it.who.spam }.map { it.id })
    }

    @Test
    fun theHistoryAndPageOfAnOldListedNumberAreMarked() = main.run {
        val fakes = buried()
        val id = SPAM_CALL.party.personId
        val history = watch(HistoryViewModel(id, fakes.repositories, telecom, allAvailable(), main.time(), check).state)
        val page = watch(ContactViewModel(id, fakes.repositories, telecom, allAvailable(), null, check).state)

        assertTrue(history().person.spam)
        assertTrue(page().spam)
    }

    @Test
    fun aBlockedCallAloneIsNotLabelled() = main.run {
        val home = HomeViewModel(repositories().repositories, telecom, allAvailable(), main.time())
        val state = watch(home.state)

        val rows = (state().calls as Load.Ready).value.flatMap { it.rows }
        assertFalse(rows.any { it.who.spam })
    }

    @Test
    fun theHistoryOfAListedNumberIsMarked() = main.run {
        val history = HistoryViewModel(
            SPAM_CALL.party.personId,
            repositories().repositories,
            telecom,
            allAvailable(),
            main.time(),
            check,
        )
        val state = watch(history.state)

        assertTrue(state().person.spam)

        spam.value = emptySet()
        assertFalse(state().person.spam)
    }

    @Test
    fun thePageOfAListedNumberIsMarkedAndAContactsIsNot() = main.run {
        spam.value = setOf(LISTED, ADA.numbers.first().number)
        val fakes = repositories()

        fun page(id: PersonId?) = ContactViewModel(id, fakes.repositories, telecom, allAvailable(), null, check)
        val unsaved = watch(page(SPAM_CALL.party.personId).state)
        val contact = watch(page(ADA.id).state)

        assertTrue(unsaved().spam)
        assertFalse(contact().spam)
    }

    @Test
    fun searchMarksWhatItFindsAboutAListedNumber() = main.run {
        val fakes = repositories()
        fakes.notes.create(SPAM_CALL.id, SavedCall(SPAM_CALL.party, SPAM_CALL.startedAt, SPAM_CALL.duration))
        fakes.notes.apply(SPAM_CALL.id, NotesEdit.SetNote("Offered a warranty"))
        val search = SearchViewModel(
            fakes.origin,
            fakes.contacts,
            fakes.personPrefs,
            fakes.notes,
            allAvailable(),
            main.time(),
            check,
        )
        val state = watch(search.state)

        search.type("warranty")
        assertEquals(listOf(true), (state().inText as Load.Ready).value.map { it.who.spam })

        spam.value = emptySet()
        assertEquals(listOf(false), (state().inText as Load.Ready).value.map { it.who.spam })
    }
}
