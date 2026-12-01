package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.recording.RECORDING_NOTICE
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/** Checks against the real dictionary, on a computer that has the downloaded model. */
class DownloadedLexiconTest {
    private val file = File(
        System.getProperty("smartdialer.modelsDir").orEmpty(),
        "tts/extracted-kokoro-multi-lang-v1_0/kokoro-multi-lang-v1_0/$KOKORO_LEXICON",
    )

    @Before
    fun needsTheModel() {
        assumeTrue("Skipped: the Kokoro dictionary is not at $file", file.isFile)
    }

    private fun unsupported(text: String): List<String> {
        val script = SpeechScript.of(text)
        return script.unsupported(KokoroLexicon(file).speakable(script.words))
    }

    @Test
    fun theRecordingNoticeCanBeSaidInFull() {
        assertEquals(emptyList<String>(), unsupported(RECORDING_NOTICE))
        val script = SpeechScript.of(RECORDING_NOTICE)
        assertEquals(
            "this call is about to be recorded. if you don't agree, please hang up now.",
            script.segments().joinToString(" "),
        )
        // All of it is in the imported dictionary itself.
        assertEquals(script.words, KokoroLexicon(file).sounds(script.words).keys)
    }

    @Test
    fun theAppsOwnWordingCanBeSaid() {
        assertEquals(
            emptyList<String>(),
            unsupported("Hi, this call is being screened and transcribed. Who’s calling, and why?"),
        )
    }

    @Test
    fun everyWordTheNormalizerMakesUpCanBeSaid() {
        val written = listOf(
            "0 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 30 40 50 60 70 80 90 100",
            "1,000 1,000,000 1,000,000,000 1,000,000,000,000 -1 2.5",
            "1st 2nd 3rd 4th 5th 6th 7th 8th 9th 10th 11th 12th 13th 14th 15th 16th 17th 18th 19th",
            "20th 30th 40th 50th 60th 70th 80th 90th 100th 1,000th 1,000,000th",
            "1900s 1910s 1920s 1930s 1940s 1950s 1960s 1970s 1980s 1990s 2000s",
            "$1 $2 $0.01 $0.02 £1 £2 £0.01 £0.02 €1 €2 €0.01 €0.02 ¥2 $1k $1m $1bn $1 trillion",
            "3:00 3:05 18:00 9 a.m. 9 p.m. 50% +1 555 123 4567",
            "1° 2°C 2°F 1 km 2 km 1 cm 2 cm 1 mi 2 mi 1 kg 2 kg 1 lb 2 lb 1 ft 2 ft",
            "1 min 2 min 1 hr 2 hr 1 sec 2 sec 2 km/h 2 mph",
            "Mr. Mrs. Ms. Prof. Mt. Ave. Blvd. Rd. Apt. Jr. Sr. vs. etc. e.g. i.e. approx. appt. ext. 4",
            "Dr. Smith, Oak Dr. St. Louis, Main St. No. 4 Jan 1 Feb 1 Mar 1 Apr 1 Aug 1 Sept 1 Oct 1 Nov 1 Dec 1",
            "24/7 & + = @ #4 # * % ° $ £ € OK a.b@c.com x_y-z+w@d.org",
        ).joinToString("\n")
        assertEquals(emptyList<String>(), unsupported(written))
    }

    @Test
    fun everyListedFormCanBeSaidAndAddsToTheDictionary() {
        val lexicon = KokoroLexicon(file)
        val forms = DerivedWords.forms
        assertEquals(forms, lexicon.speakable(forms))
        val added = lexicon.supplement().map { it.substringBefore(' ') }
        assertEquals(emptyMap<String, String>(), lexicon.sounds(added.toSet()))
    }

    /** The dictionary has "delay" and "that" but lacks many everyday forms of such words. */
    @Test
    fun everydaySentencesOfACallCanBeSaid() {
        val sentences = listOf(
            "Sorry, my meeting's running late. I'm delayed by twenty minutes.",
            "The delivery was delayed because the driver's truck arrived late.",
            "He listened to your message and returned your call.",
            "She mentioned that the payment was processed and the receipt's on its way.",
            "We rescheduled your appointment. It's verified for Thursdays and Fridays.",
            "My landlord's office requested the details, and I explained what's included.",
        )
        assertEquals(emptyList<String>(), unsupported(sentences.joinToString("\n")))
    }

    @Test
    fun anUnknownNameIsReported() {
        assertEquals(listOf("Xqzzyv"), unsupported("Please ask for Xqzzyv in 5 minutes."))
    }
}
