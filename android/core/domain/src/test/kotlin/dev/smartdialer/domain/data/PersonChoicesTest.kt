package dev.smartdialer.domain.data

import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PhoneNumber
import org.junit.Assert.assertEquals
import org.junit.Test

class PersonChoicesTest {
    private val ada = PersonId("ada")
    private val ben = PersonId("ben")

    @Test
    fun aKeyTwoPeopleHoldGoesToTheSameOneEveryTime() {
        val mine = PersonPrefs(ben, speedDial = mapOf(2 to PhoneNumber("222"), 3 to PhoneNumber("333")))
        val theirs = PersonPrefs(ada, speedDial = mapOf(2 to PhoneNumber("111")))
        val dial = speedDialOf(listOf(mine, theirs))

        assertEquals(SpeedDialEntry(2, ada, PhoneNumber("111")), dial[2])
        assertEquals(SpeedDialEntry(3, ben, PhoneNumber("333")), dial[3])
        assertEquals(dial, speedDialOf(listOf(theirs, mine)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun holdingOneIsNeverASpeedDialKey() {
        PersonPrefs(ada, speedDial = mapOf(1 to PhoneNumber("111")))
    }
}
