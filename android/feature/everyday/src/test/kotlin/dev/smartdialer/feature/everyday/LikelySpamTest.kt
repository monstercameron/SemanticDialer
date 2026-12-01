package dev.smartdialer.feature.everyday

import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.personId
import dev.smartdialer.model.CallEntry
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.SavedCall
import dev.smartdialer.testing.data.FakeRepositories
import kotlinx.coroutines.flow.MutableStateFlow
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

class LikelySpamTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val spam = MutableStateFlow(setOf(LISTED))
    private val telecom = FakeTelecom()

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
        val home = HomeViewModel(fakes.repositories, telecom, allAvailable(), main.time(), spam)
        val state = watch(home.state)

        fun marked() = (state().calls as Load.Ready).value.flatMap { it.rows }.filter { it.who.spam }.map { it.id }

        assertEquals(listOf(SPAM_CALL.id), marked())

        spam.value = emptySet()
        assertEquals(emptyList<CallId>(), marked())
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
            spam,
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

        fun page(id: PersonId?) = ContactViewModel(id, fakes.repositories, telecom, allAvailable(), null, spam)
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
            spam,
        )
        val state = watch(search.state)

        search.type("warranty")
        assertEquals(listOf(true), (state().inText as Load.Ready).value.map { it.who.spam })

        spam.value = emptySet()
        assertEquals(listOf(false), (state().inText as Load.Ready).value.map { it.who.spam })
    }
}
