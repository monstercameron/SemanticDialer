package dev.smartdialer.domain.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private const val SIMS = "com.android.phone/TelephonyConnectionService"
private const val APP = "app/Sip"
private const val CARD = "89014103211118510720"

private fun line(id: String, number: String = "", label: String = "", component: String = SIMS, slot: Int? = null) =
    HistoryLine(component, id, number, label, slot)

class HistoryLinesTest {
    private fun match(line: HistoryLine, here: List<HistoryLine>, all: Collection<HistoryLine> = listOf(line)) =
        matchLine(line, all, here)

    @Test
    fun aLineIsFoundByItsNumberHoweverAndroidNamesItThere() {
        val old = line("1", "+14155550100", "Carrier A", slot = 0)
        // On the new phone the same two small ids stand for the SIMs the other way round.
        val here = listOf(line("1", "4155550199", "Carrier B"), line("2", "(415) 555-0100", "Renamed"))

        assertEquals(here[1], match(old, here))
    }

    @Test
    fun anAccountIdAloneNeverMatches() {
        val here = listOf(line("1", slot = 0), line("2", slot = 1))

        assertNull(match(line("1", slot = 0), here))
        assertNull(match(line("1", label = "Carrier A"), listOf(line("1", label = "Carrier B"))))
    }

    @Test
    fun aSimsSerialNumberMatchesUnlessTheNumbersDiffer() {
        val old = line(CARD, "4155550100")

        assertEquals(line(CARD), match(old, listOf(line(CARD), line("2"))))
        assertNull(match(old, listOf(line(CARD, "4155550199"))))
        assertNull(match(old, listOf(line(CARD, component = APP))))
    }

    @Test
    fun aNameMatchesOnlyWhenOneLineOnEachSideHasIt() {
        val work = line("7", label = "Carrier A")
        val other = line("8", label = "Carrier B")
        val here = listOf(line("1", label = " carrier a "), line("2", label = "Carrier B"))

        assertEquals(here[0], match(work, here, listOf(work, other)))
        assertNull(match(work, here, listOf(work, line("9", label = "Carrier A"))))
        assertNull(match(work, here + line("3", label = "Carrier A")))
        assertNull(match(work, listOf(line("1", label = "Carrier A", component = APP))))
        assertNull(match(line("7", "4155550100", "Carrier A"), listOf(line("1", "4155550199", "Carrier A"))))
        assertNull(match(work, emptyList()))
    }

    @Test
    fun ofSeveralAccountsWithTheNumberOnlyOneOfItsOwnKindIsTaken() {
        val old = line("1", "4155550100")
        val internet = line("x", "4155550100", component = APP)
        val sim = line("2", "4155550100")

        assertEquals(sim, match(old, listOf(internet, sim)))
        assertNull(match(old, listOf(sim, line("3", "4155550100"))))
    }
}
