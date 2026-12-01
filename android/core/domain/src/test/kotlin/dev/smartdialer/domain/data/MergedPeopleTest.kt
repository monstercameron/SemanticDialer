package dev.smartdialer.domain.data

import dev.smartdialer.model.Contact
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonNumber
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import org.junit.Assert.assertEquals
import org.junit.Test

class MergedPeopleTest {
    private fun contact(id: String, name: String, vararg numbers: String) =
        Contact(PersonId(id), name, numbers.map { PersonNumber(PhoneNumber(it)) })

    @Test
    fun contactsSharingANameOrANumberAreSuggested() {
        val found = likelyDuplicates(
            listOf(
                contact("a", "Ada Okafor", "(415) 555-0112"),
                contact("b", "Ben", "5550134"),
                contact("c", "A. Okafor", "+1 415 555 0112"),
                contact("d", "ada  okafor ", "5550107"),
                contact("e", "Cleo", "5550108"),
                contact("f", "ben"),
            ),
        )

        assertEquals(listOf(listOf("a", "c", "d"), listOf("b", "f")), found.map { it.map { one -> one.id.value } })
    }

    @Test
    fun theRegionThatHoldsRecordingBackMostWinsAMerge() {
        fun region(vararg codes: String) = combinedChoices(
            PersonId("m"),
            codes.mapIndexed { index, code -> PersonPrefs(PersonId("$index"), region = RegionCode(code)) },
        ).region?.value

        assertEquals("US-CA", region("US-TX", "US-CA"))
        assertEquals("AU", region("US-CA", "AU", "US-TX"))
        assertEquals("AU", region("AU", "US-CA"))
        // A region the user made stricter counts as it does during a call.
        val oregon = RegionCode("US-OR")
        val marked = combinedChoices(
            PersonId("m"),
            listOf(
                PersonPrefs(PersonId("a"), region = RegionCode("ES")),
                PersonPrefs(PersonId("b"), region = oregon),
            ),
            choices = RecordingRuleSettings(stricterRegions = setOf(oregon)),
        )
        assertEquals(oregon, marked.region)
    }

    @Test
    fun theQuieterScreeningChoiceAndTheFirstSpeedDialKeyWin() {
        val merged = combinedChoices(
            PersonId("m"),
            listOf(
                PersonPrefs(PersonId("a"), screening = PersonScreening.Automatic, speedDial = mapOf(2 to number("1"))),
                PersonPrefs(
                    PersonId("b"),
                    screening = PersonScreening.Ring,
                    speedDial = mapOf(2 to number("2"), 3 to number("3")),
                ),
            ),
        )

        assertEquals(PersonScreening.Ring, merged.screening)
        assertEquals(mapOf(2 to number("1"), 3 to number("3")), merged.speedDial)
    }

    private fun number(raw: String) = PhoneNumber(raw)
}
