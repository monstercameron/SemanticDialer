package dev.smartdialer.ui.components

import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.isolateLtr
import org.junit.Assert.assertEquals
import org.junit.Test

class AvatarContentTest {
    @Test
    fun spamComesFromTheFlagAndNotFromTheName() {
        assertEquals(AvatarFace.Initials, avatarFace("Likely spam", spam = false))
        assertEquals(AvatarFace.Spam, avatarFace("Ada Okafor", spam = true))
        assertEquals(AvatarFace.Spam, avatarFace("(212) 555-0199", spam = true))
    }

    @Test
    fun numbersAndEmptyNamesHaveNoInitials() {
        for (name in listOf("", "  ", "(415) 555-0112", "+1 900", "5550112", isolateLtr("+1 415 555 0112"))) {
            assertEquals(name, AvatarFace.Unnamed, avatarFace(name, spam = false))
        }
    }

    @Test
    fun initialsAreTheStartOfTheFirstTwoWords() {
        assertEquals("AO", avatarInitials("Ada Okafor"))
        assertEquals("M", avatarInitials("Mom"))
        assertEquals("CF", avatarInitials("  Clinic  Front Desk"))
    }

    @Test
    fun aCharacterOfTwoCodeUnitsStaysWhole() {
        assertEquals("🌸B", avatarInitials("🌸 Ben"))
    }

    @Test
    fun invisibleDirectionMarksChangeNothing() {
        val name = "Ada Okafor"
        assertEquals(avatarInitials(name), avatarInitials(isolate(name)))
        assertEquals(avatarColorIndex(name), avatarColorIndex(isolate(name)))
        assertEquals(AvatarFace.Initials, avatarFace(isolate(name), spam = false))
    }
}
