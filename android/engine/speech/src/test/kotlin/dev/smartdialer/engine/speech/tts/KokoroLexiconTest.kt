package dev.smartdialer.engine.speech.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class KokoroLexiconTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun lexicon(vararg lines: String) =
        KokoroLexicon(folder.newFile().apply { writeText(lines.joinToString("\n")) })

    @Test
    fun soundsAreThoseOfTheFirstEntry() {
        val found = lexicon("cat k æ t", "dog d ɔ ɡ", "cat x", "", "broken").sounds(setOf("cat", "cow", "broken"))
        assertEquals(mapOf("cat" to "k æ t"), found)
    }

    @Test
    fun derivedSoundsFollowTheLastSound() {
        val known = mapOf(
            "minute" to "m ˈ ɪ n ə t",
            "dog" to "d ˈ ɔ ɡ",
            "office" to "ˈ ɔ f ə s",
            "arrive" to "ə ɹ ˈ I v",
            "wait" to "w ˈ A t",
            "text" to "t ˈ ɛ k s t",
            "visit" to "v ˈ ɪ z ə t",
            "delivery" to "d ə l ˈ ɪ v ə ɹ i",
            "that" to "ð ˈ æ t",
            "ms." to "m ˈ ɪ z",
            "verify" to "v ˈ ɛ ɹ ə f ˌ I",
            "delay" to "d ə l ˈ A",
        )
        val wanted = mapOf(
            "minutes" to "m ˈ ɪ n ə t s",
            "dogs" to "d ˈ ɔ ɡ z",
            "offices" to "ˈ ɔ f ə s ᵻ z",
            "arrived" to "ə ɹ ˈ I v d",
            "arriving" to "ə ɹ ˈ I v ɪ ŋ",
            "waited" to "w ˈ A t ᵻ d",
            "visits" to "v ˈ ɪ z ə t s",
            "deliveries" to "d ə l ˈ ɪ v ə ɹ i z",
            "that's" to "ð ˈ æ t s",
            "that'll" to "ð ˈ æ t ᵊ l",
            "ms" to "m ˈ ɪ z",
            "verified" to "v ˈ ɛ ɹ ə f ˌ I d",
            "delayed" to "d ə l ˈ A d",
        )
        for ((form, sounds) in wanted) assertEquals(form, sounds, DerivedWords.sounds(form, known))
        assertNull(DerivedWords.sounds("parents", known))
    }

    @Test
    fun onlyListedFormsAreDerived() {
        val lexicon = lexicon("minute m ɪ n ə t", "cow k W")
        assertEquals(setOf("minute", "minutes"), lexicon.speakable(setOf("minute", "minutes", "cows", "parents")))
    }

    @Test
    fun theSupplementHoldsOnlyWhatTheDictionaryLacks() {
        val lexicon = lexicon("minute m ɪ n ə t", "dog d ɔ ɡ", "dogs d ɔ ɡ z", "euro j ʊ ɹ O")
        assertEquals(
            listOf("dog's d ɔ ɡ z", "euros j ʊ ɹ O z", "minutes m ɪ n ə t s"),
            lexicon.supplement(),
        )
    }
}
