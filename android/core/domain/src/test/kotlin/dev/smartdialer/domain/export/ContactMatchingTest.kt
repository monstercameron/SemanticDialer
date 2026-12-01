package dev.smartdialer.domain.export

import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PhoneNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ContactMatchingTest {
    private val old = PersonId("0r1-old")

    private fun contact(key: String, name: String, vararg numbers: String) =
        Contact(PersonId(key), name, numbers.map { PersonNumber(PhoneNumber(it)) })

    private fun identity(name: String, vararg numbers: String) =
        ContactIdentity(old, name, numbers.map { PhoneNumber(it).normalized() })

    private fun place(identity: ContactIdentity?, vararg here: Contact) =
        placement(old, identity, ContactIndex(here.toList()))

    @Test
    fun nameAndNumberFindTheContactUnderAnyKey() {
        val here = contact("9r2-new", "Ada  Lovelace", "+1 (415) 555-0112")

        assertEquals(Placement.Matched(here.id), place(identity("ada lovelace", "415-555-0112"), here))
        // Of several who share a number, the one with the name.
        val family = contact("other", "Byron", "4155550112")
        assertEquals(Placement.Matched(here.id), place(identity("Ada Lovelace", "4155550112"), family, here))
        // Without any number, the name alone.
        val bare = contact("bare", "Ada Lovelace")
        assertEquals(Placement.Matched(bare.id), place(identity("Ada Lovelace"), bare))
    }

    @Test
    fun theSameKeyHereIsTheSamePersonEvenRenamed() {
        val renamed = contact(old.value, "Countess", "4155550112")
        val twin = contact("twin", "Ada", "4155550112")

        assertEquals(Placement.Matched(old), place(identity("Ada", "4155550112"), renamed, twin))
        // A key that now belongs to someone with neither the name nor a number is not trusted.
        val stranger = contact(old.value, "Stranger", "2125550100")
        assertEquals(Placement.Matched(twin.id), place(identity("Ada", "4155550112"), stranger, twin))
        assertEquals(
            Placement.Ambiguous(listOf(old), listOf(PersonId("4155550112"))),
            place(identity("Ada", "4155550112"), stranger),
        )
    }

    @Test
    fun doubtGivesNobody() {
        val twins = arrayOf(contact("a", "Ada", "4155550112"), contact("b", "Ada", "4155550112"))
        assertEquals(
            Placement.Ambiguous(listOf(PersonId("a"), PersonId("b"))),
            place(identity("Ada", "4155550112"), *twins),
        )
        // The number under another name.
        val other = contact("c", "Byron", "4155550112")
        assertEquals(
            Placement.Ambiguous(listOf(other.id), listOf(PersonId("2125550100"))),
            place(identity("Ada", "4155550112", "2125550100"), other),
        )
        // The name with other numbers.
        val namesake = contact("d", "Ada", "2125550100")
        assertEquals(
            Placement.Unmatched(listOf(PersonId("4155550112"))),
            place(identity("Ada", "4155550112"), namesake),
        )
        assertEquals(Placement.Unmatched(), place(null, namesake))
    }

    @Test
    fun aNumberIdGoesToTheOneContactThatHasIt() {
        val id = PersonId("+14155550112")
        val one = contact("a", "Ada", "415 555 0112")

        assertEquals(Placement.Matched(one.id), placement(id, null, ContactIndex(listOf(one))))
        assertEquals(Placement.SameNumber, placement(id, null, ContactIndex(emptyList())))
        val two = contact("b", "Byron", "4155550112")
        assertEquals(
            Placement.Ambiguous(listOf(one.id, two.id)),
            placement(id, null, ContactIndex(listOf(one, two))),
        )
        assertFalse(id.isContactKey)
        assertTrue(old.isContactKey)
    }

    private fun call(number: String, at: Long, kind: HistoryKind = HistoryKind.Incoming) = HistoryCall(
        number,
        HistoryPresentation.Allowed,
        kind,
        Instant.ofEpochMilli(at),
        Duration.ZERO,
    )

    @Test
    fun aCallIsTheSameByItsMomentAndNumber() {
        val here = listOf(call("(415) 555-0112", 1_000), call("", 2_000))
        val wanted = listOf(
            call("4155550112", 1_000),
            call("", 2_000),
            call("4155550112", 1_001),
            call("2125550100", 1_000),
            call("2125550100", 1_000),
        )

        // Two calls with the same pair that the file holds are two calls, so both come back.
        assertEquals(listOf(wanted[2], wanted[3], wanted[4]), missingCalls(here, wanted))
    }

    @Test
    fun aSecondRestoreOfTheSameFileAddsNothingAndOneThatMissesOneCallAddsOnlyThat() {
        val wanted = listOf(call("2125550100", 1_000), call("2125550100", 1_000), call("2125550100", 1_000))
        assertEquals(emptyList<HistoryCall>(), missingCalls(wanted, wanted))
        assertEquals(listOf(wanted[2]), missingCalls(wanted.take(2), wanted))
    }
}
