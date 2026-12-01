package dev.smartdialer.domain.lists

import dev.smartdialer.domain.rules.ContactStatus
import dev.smartdialer.domain.rules.DiallingPlan
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PhoneNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class ListKeysTest {
    private val home = DiallingPlan.NorthAmerica
    private val britain = DiallingPlan("44", "0", listOf("00"), 9..10)

    private fun number(text: String, plan: DiallingPlan? = home) = listNumberKey(PhoneNumber(text), plan)?.value

    private fun prefix(text: String, plan: DiallingPlan? = home) = listPrefixKey(text, plan)?.value

    @Test
    fun waysOfWritingANumberShareAKey() {
        listOf("+1 (415) 555-0112", "415-555-0112", "1 415 555 0112", "011 1 415 555 0112").forEach {
            assertEquals(it, "+14155550112", number(it))
        }
        assertEquals("+442079460000", number("020 7946 0000", britain))
        assertEquals("+442079460000", number("0044 20 7946 0000", britain))
        // Without a plan nothing is added.
        assertEquals("4155550112", number("415 555 0112", null))
        // A local number is not given an area code, and foreign digits not a country.
        assertEquals("5550112", number("555 0112"))
        assertEquals("442079460000", number("442079460000"))
    }

    @Test
    fun emergencyNumbersAndShortCodesHaveNoKey() {
        val never = listOf(
            "911", "112", "999", "000", "08", "+911", "+1911", "+1 112", "1911", "988", "611", "72727",
            "262966", "+262966", "+1 1234", "+44999",
        )
        listOf(home, britain, null).forEach { plan ->
            never.forEach { assertNull("$it $plan", number(it, plan)) }
        }
        never.forEach { assertTrue(it, lookupKeys(PhoneNumber(it), home).isEmpty()) }
    }

    @Test
    fun textThatIsNotANumberHasNoKey() {
        listOf("", "+", "*67 415 555 0112", "#31#4155550112", "415555O112", "١٢٣٤٥٦٧٨", "1".repeat(21), "sip:a@b")
            .forEach { assertNull(it, number(it)) }
    }

    @Test
    fun prefixesTakeTheHomeCountryCode() {
        assertEquals("+1900", prefix("+1 900"))
        assertEquals("+1900", prefix("1900"))
        assertEquals("+1900", prefix("900"))
        assertEquals("+4470", prefix("00 44 70", britain))
        assertEquals("+4470", prefix("070", britain))
        assertEquals("900555", prefix("900555", null))
    }

    @Test
    fun broadAndEmergencyPrefixesAreRefused() {
        listOf("+", "+1", "1", "9", "+19", "911", "112", "999", "+44", "+353", "09").forEach {
            assertNull(it, prefix(it))
        }
        assertNull(prefix("07", britain))
        assertNull(prefix("+3531", DiallingPlan("353", "0", listOf("00"), 7..9)))
        assertNull(prefix("1".repeat(21)))
    }

    @Test
    fun aRingingNumberIsLookedUpWholeAndByItsLongestPrefixFirst() {
        val keys = lookupKeys(PhoneNumber("(415) 555-0112"), home)

        assertEquals(NumberKey("+14155550112", false), keys.first())
        assertEquals(NumberKey("+14155550112", true), keys[1])
        assertEquals(NumberKey("+1415", true), keys.last())
        assertEquals(9, keys.size)
        val longest = lookupKeys(PhoneNumber("+" + "5".repeat(LONGEST_LISTED_NUMBER)), null)
        assertEquals(LONGEST_LISTED_NUMBER - SHORTEST_LISTED_PREFIX + 2, longest.size)
    }

    private fun candidate(kind: NumberListKind, key: String, isPrefix: Boolean, list: Long, label: String?) =
        ListCandidate(
            kind,
            NumberKey(key, isPrefix),
            ListMatch(ImportedListId(list), "list$list", Instant.ofEpochSecond(list), label, isPrefix),
        )

    private val found = listOf(
        candidate(NumberListKind.CallerNames, "+1415", true, 1, "Area"),
        candidate(NumberListKind.CallerNames, "+14155550112", false, 2, "Exact"),
        candidate(NumberListKind.CallerNames, "+1415555", true, 3, "Block"),
        candidate(NumberListKind.Spam, "+1415", true, 4, null),
        candidate(NumberListKind.Spam, "+1415555", true, 5, null),
    )

    @Test
    fun theClosestEntryWins() {
        val caller = listedCaller(ContactStatus.NotContact, found)

        assertEquals("Exact", caller.callerName?.name)
        assertEquals("list2", caller.callerName?.source?.sourceName)
        assertEquals(ImportedListId(5), caller.spam?.list)
    }

    @Test
    fun theNewerOfTwoEqualEntriesWins() {
        val twice = listOf(
            candidate(NumberListKind.CallerNames, "+14155550112", false, 1, "Old"),
            candidate(NumberListKind.CallerNames, "+14155550112", false, 2, "New"),
        )

        assertEquals("New", listedCaller(ContactStatus.NotContact, twice).callerName?.name)
    }

    @Test
    fun listsSayNothingAboutAContactOrSomeoneWhoMayBeOne() {
        assertEquals(ListedCaller.Nothing, listedCaller(ContactStatus.Contact, found))
        assertEquals(ListedCaller.Nothing, listedCaller(ContactStatus.Unknown, found))
    }

    @Test
    fun aRegistryEntryIsNeitherSpamNorAName() {
        val registered = listOf(candidate(NumberListKind.DoNotCall, "+14155550112", false, 7, "2024-01-31"))

        val caller = listedCaller(ContactStatus.NotContact, registered)

        assertEquals(ImportedListId(7), caller.doNotCall?.list)
        assertEquals("list7", caller.doNotCall?.sourceName)
        assertNull(caller.spam)
        assertNull(caller.callerName)
        assertNull(listedCaller(ContactStatus.NotContact, found).doNotCall)
        assertEquals(ListedCaller.Nothing, listedCaller(ContactStatus.Contact, registered))
    }
}
