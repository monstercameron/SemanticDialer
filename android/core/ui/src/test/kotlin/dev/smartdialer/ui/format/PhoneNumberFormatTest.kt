package dev.smartdialer.ui.format

import dev.smartdialer.model.PhoneNumber
import org.junit.Assert.assertEquals
import org.junit.Test

class PhoneNumberFormatTest {
    private val asked = mutableListOf<Pair<String, String>>()

    private fun format(answer: (String) -> String?) = PhoneNumberFormat("US") { number, country ->
        asked.add(number to country)
        answer(number)
    }

    private fun PhoneNumberFormat.show(raw: String) = display(PhoneNumber(raw))

    @Test
    fun groupsAPlainNumberAndKeepsItLeftToRight() {
        val shown = format { "(415) 555-0112" }.show("415.555.0112")
        assertEquals("⁦(415) 555-0112⁩", shown)
        assertEquals(listOf("4155550112" to "US"), asked)
    }

    @Test
    fun showsTheNumberAsReceivedWhenItCannotBeGrouped() {
        assertEquals(isolateLtr("+999 12 34"), format { null }.show(" +999 12 34 "))
    }

    @Test
    fun ignoresAGroupingThatChangesADigit() {
        assertEquals(isolateLtr("5550112"), format { "+1 555-0112" }.show("5550112"))
        assertEquals(isolateLtr("5550112"), format { "555-011" }.show("5550112"))
    }

    @Test
    fun leavesCodesAndAddressesAlone() {
        val format = format { "changed" }
        for (raw in listOf("*#06#", "5550112,,123", "sip:ada@example.org", "VOICEMAIL", "+")) {
            assertEquals(isolateLtr(raw), format.show(raw))
        }
        assertEquals(emptyList<Pair<String, String>>(), asked)
    }

    @Test
    fun showsNothingForABlankNumber() {
        assertEquals("", format { null }.show("  "))
    }

    @Test
    fun replacesDirectionMarksThatCameWithTheNumber() {
        assertEquals(isolateLtr("5550112"), format { null }.show("‪5550112‬"))
        assertEquals(isolateLtr("*1#"), format { null }.show("⁩*1#‮"))
    }

    @Test
    fun isolatesOnlyOnce() {
        assertEquals(isolateLtr("5550112"), isolateLtr(isolateLtr("5550112")))
        assertEquals("", isolateLtr(""))
    }

    @Test
    fun isolatesANameWithItsOwnDirection() {
        assertEquals("⁨Ada⁩", isolate("Ada"))
        // A stray end mark in the name cannot close the isolate early.
        assertEquals("⁨Ada⁩", isolate("A⁩da"))
        // Marks that belong to the name stay.
        assertEquals("⁨Ada‏⁩", isolate("Ada‏"))
        assertEquals("", isolate(""))
    }
}
