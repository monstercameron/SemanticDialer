package dev.smartdialer.ui.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ConsentTest {
    private fun at(region: String) = PlaceStore().apply {
        places.add(Place("test", "Test", "home", region))
        hereId = "test"
    }

    @Test
    fun oneStrictSideMakesTheCallStrict() {
        assertEquals(ConsentRule.All, at("US-TX").evaluate("x", "(415) 555-0112").level)
        assertEquals(ConsentRule.One, at("US-TX").evaluate("x", "(503) 555-0107").level)
    }

    @Test
    fun aContactRegionCanOnlyTighten() {
        val strictNumber = at("US-TX").apply { contactRegion["x"] = "US-OR" }
        assertEquals(ConsentRule.All, strictNumber.evaluate("x", "(415) 555-0112").level)
        val looseNumber = at("US-TX").apply { contactRegion["x"] = "US-CA" }
        assertEquals(ConsentRule.All, looseNumber.evaluate("x", "(503) 555-0107").level)
        val unknownNumber = at("US-TX").apply { contactRegion["x"] = "US-OR" }
        assertEquals(ConsentRule.Unknown, unknownNumber.evaluate("x", "555").level)
    }

    @Test
    fun disputedCountsAsEveryoneAndUnknownGivesANotice() {
        assertEquals(ConsentRule.All, at("US-MI").evaluate("x", "(503) 555-0107").level)
        assertEquals(ConsentAction.Announce, at("US-MI").evaluate("x", "(503) 555-0107").action)
        assertEquals(ConsentAction.Announce, at("nowhere").evaluate("x", "(503) 555-0107").action)
    }

    @Test
    fun thereIsNoManualWayToAsk() {
        assertEquals(
            listOf(ConsentAction.Quiet, ConsentAction.Announce, ConsentAction.Off),
            ConsentAction.entries.toList(),
        )
    }

    @Test
    fun doNotRecordStaysAvailable() {
        val store = at("US-TX").apply {
            everyone = ConsentAction.Off
            unknown = ConsentAction.Off
        }
        assertEquals(ConsentAction.Off, store.evaluate("x", "(415) 555-0112").action)
        assertEquals(ConsentAction.Off, store.evaluate("x", "555").action)
    }

    @Test
    fun strictCallsNeverRecordSilently() {
        val store = at("US-TX").apply {
            everyone = ConsentAction.Quiet
            unknown = ConsentAction.Quiet
        }
        assertEquals(ConsentAction.Announce, store.evaluate("x", "(415) 555-0112").action)
        assertEquals(ConsentAction.Announce, store.evaluate("x", "555").action)
    }

    @Test
    fun aPhoneThatCannotSpeakTheNoticeDoesNotRecordWhereOneIsNeeded() {
        val store = at("US-TX").apply { canSpeakNotice = false }
        listOf("(415) 555-0112", "555").forEach { number ->
            val decision = store.evaluate("x", number)
            assertEquals(ConsentAction.Off, decision.action)
            assertEquals(CANNOT_SPEAK_NOTICE, decision.why)
        }
        // Where every side is one-party, only a chosen notice depends on speaking.
        assertEquals(ConsentAction.Quiet, store.evaluate("x", "(503) 555-0107").action)
        store.oneParty = ConsentAction.Announce
        assertEquals(ConsentAction.Off, store.evaluate("x", "(503) 555-0107").action)
    }

    @Test
    fun australiaIsNeverRecordedFromEitherSide() {
        val there = at("AU").evaluate("x", "(503) 555-0107")
        assertEquals(ConsentAction.Off, there.action)
        val them = at("US-TX").apply { contactRegion["x"] = "AU" }.evaluate("x", "(503) 555-0107")
        assertEquals(ConsentAction.Off, them.action)
        assertEquals("Recording is off for calls involving Australia", them.why)
    }

    @Test
    fun foreignNumbersAreNotReadAsAmericanOnes() {
        // +503 is El Salvador, not the 503 area code in Oregon.
        assertEquals(null, Regions.guessFromNumber("+503 2555 0107"))
        assertEquals(ConsentAction.Announce, at("US-TX").evaluate("x", "+503 2555 0107").action)
        listOf("+61 412 345 678", "0061 412 345 678", "011 61 412 345 678").forEach { number ->
            assertEquals(number, "AU", Regions.guessFromNumber(number))
            assertEquals(number, ConsentAction.Off, at("US-TX").evaluate("x", number).action)
        }
        assertEquals("IE", Regions.guessFromNumber("+353 1 555 0100"))
    }

    @Test
    fun onlyACompleteNumberHasAnAreaCode() {
        assertEquals("US-OR", Regions.guessFromNumber("+1 (503) 555-0107"))
        assertEquals("US-OR", Regions.guessFromNumber("1-503-555-0107"))
        assertEquals(null, Regions.guessFromNumber("503-5550"))
        assertEquals(null, Regions.guessFromNumber(""))
    }

    @Test
    fun aNeverRecordPlaceWins() {
        val store = PlaceStore().apply { hereId = "gym" }
        assertEquals(ConsentAction.Off, store.evaluate("Mom").action)
    }
}
