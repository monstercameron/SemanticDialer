package dev.smartdialer.engine.speech.tts

import dev.smartdialer.domain.recording.RECORDING_NOTICE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {
    /** The reading of [text] in one line, with what cannot be read in square brackets. */
    private fun read(text: String): String = buildString {
        for (part in TextNormalizer.normalize(text)) {
            if (part is SpeechPart.Pause) {
                append(part.mark)
                continue
            }
            if (isNotEmpty()) append(' ')
            when (part) {
                is SpeechPart.Spoken -> append(part.words.joinToString(" "))
                is SpeechPart.Unreadable -> append('[').append(part.source).append(']')
                is SpeechPart.Pause -> Unit
            }
        }
    }

    private fun check(vararg cases: Pair<String, String>) {
        for ((written, spoken) in cases) assertEquals(written, spoken, read(written))
    }

    @Test
    fun theRecordingNoticeIsPlainWords() {
        assertEquals(
            "this call is about to be recorded. if you don't agree, please hang up now.",
            read(RECORDING_NOTICE),
        )
    }

    @Test
    fun numbers() = check(
        "I have 3 cats" to "i have three cats",
        "1,250,000 people" to "one million two hundred fifty thousand people",
        "3.14" to "three point one four",
        "-5 outside" to "minus five outside",
        "It is -2.5." to "it is minus two point five.",
        "Agent 007" to "agent zero zero seven",
        "In 1999" to "in nineteen ninety nine",
        "2026" to "twenty twenty six",
        "2,026" to "two thousand twenty six",
        "50%" to "fifty percent",
        "7.5 %" to "seven point five percent",
        "5%off" to "five percent off",
        "the 1st, 2nd and 23rd" to "the first, second and twenty third",
        "the 1990s" to "the nineteen nineties",
        "in his 40's" to "in his forties",
        "version 2.0.1" to "version two point zero point one",
        "72°F" to "seventy two degrees fahrenheit",
        "1 km and 5 mins" to "one kilometer and five minutes",
        "60 mph" to "sixty miles per hour",
        "room B12" to "room b one two",
        "24/7" to "twenty four seven",
    )

    @Test
    fun phoneNumbersAreReadDigitByDigit() = check(
        "555-1234" to "five five five, one two three four",
        "(555) 123-4567" to "five five five, one two three, four five six seven",
        "+1 555 123 4567" to "plus one, five five five, one two three, four five six seven",
        "555.123.4567" to "five five five, one two three, four five six seven",
        "5551234567" to "five five five one two three four five six seven",
        "+44 20 7946 0958" to "plus four four, two zero, seven nine four six, zero nine five eight",
        "Call 911." to "call nine one one.",
        "Your code 4821" to "your code four eight two one",
        "Call 555-1234 at 3 pm" to "call five five five, one two three four at three pm",
    )

    @Test
    fun times() = check(
        "3:00" to "three o'clock",
        "3:05" to "three oh five",
        "at 15:30" to "at fifteen thirty",
        "18:00" to "eighteen hundred",
        "3:45 PM" to "three forty five pm",
        "9:00 a.m." to "nine a m.",
        "9 a.m. tomorrow" to "nine a m tomorrow",
        "5pm" to "five pm",
        "Come at 5 p.m. Then go" to "come at five pm. then go",
        "in the a.m." to "in the a m.",
        "25:99" to "[25:99]",
        "1:02:03" to "[1:02:03]",
    )

    @Test
    fun money() = check(
        "$1" to "one dollar",
        "$20" to "twenty dollars",
        "$1.50" to "one dollar and fifty cents",
        "$0.99" to "ninety nine cents",
        "$3.00" to "three dollars",
        "$1,200.01" to "one thousand two hundred dollars and one cent",
        "-$5" to "minus five dollars",
        "$5 million" to "five million dollars",
        "$1.5m" to "one point five million dollars",
        "£2.05" to "two pounds and five pence",
        "€1" to "one euro",
        "5€" to "five euros",
        "¥500" to "five hundred yen",
        "$5 more" to "five dollars more",
    )

    @Test
    fun abbreviations() = check(
        "Dr. Smith" to "doctor smith",
        "12 Oak Dr." to "twelve oak drive.",
        "St. Louis" to "saint louis",
        "on Main St." to "on main street.",
        "Mr. and Mrs. Jones" to "mister and mrs jones",
        "e.g. cats, i.e. pets" to "for example cats, that is pets",
        "cats, dogs, etc." to "cats, dogs, etc.",
        "No. 5" to "number five",
        "No. I can't" to "no. i can't",
        "ext. 204" to "extension two zero four",
        "Dec 5" to "december five",
        "the U.S.A. team" to "the u s a team",
        "OK, send an SMS to the FBI" to "okay, send an s m s to the f b i",
        "CALL ME" to "call me",
    )

    @Test
    fun symbolsAndAddresses() = check(
        "you & me" to "you and me",
        "press # then *" to "press hash then star",
        "#4" to "number four",
        "and/or" to "and or",
        "a well-known place" to "a well known place",
        "wait - what?" to "wait, what?",
        "yes (really) no" to "yes, really, no",
        "he said \"hi\"" to "he said hi",
        "jo.doe@mail.com" to "jo dot doe at mail dot com",
        "see example.org" to "see example dot org",
        "Café Peña" to "cafe pena",
        "I’m here…" to "i'm here.",
        "one\ntwo" to "one. two",
    )

    @Test
    fun whatCannotBeSaidIsKeptAndNeverDropped() = check(
        "hi 👋" to "hi [👋]",
        "🎉🎉" to "[🎉🎉]",
        "привет John" to "[привет] john",
        "see 12/05" to "see [12/05]",
        "on 2026-12-01" to "on [2026-12-01]",
        "3-4 days" to "[3-4] days",
        "$5-$10" to "five dollars [-] ten dollars",
        "go to https://example.com/a?b=1 now" to "go to [https://example.com/a?b=1] now",
        "the mp3x file" to "the [mp3x] file",
        "a ~ b" to "a [~] b",
        "Bjørn" to "[Bjørn]",
        "٥ cats" to "[٥] cats",
    )

    @Test
    fun punctuationAloneSaysNothing() {
        assertTrue(TextNormalizer.normalize(" ... !? ").isEmpty())
        assertTrue(TextNormalizer.normalize("").isEmpty())
    }

    @Test
    fun everyLetterAndDigitIsSpokenOrReported() {
        // Whatever is thrown at it, text with letters or digits never normalizes to nothing.
        val pieces = listOf("a", "Z", "7", "$", "-", ".", ":", "/", "(", ")", "+", " ", "'", "%", "°", "#", "é", "ß")
        val random = java.util.Random(7)
        repeat(5_000) {
            val text = (0..random.nextInt(14)).joinToString("") { pieces[random.nextInt(pieces.size)] }
            val parts = TextNormalizer.normalize(text)
            if (text.any(Char::isLetterOrDigit)) assertTrue(text, parts.any { it !is SpeechPart.Pause })
            for (part in parts.filterIsInstance<SpeechPart.Spoken>()) {
                assertTrue(text, part.words.isNotEmpty() && part.words.all { it.matches(Regex("[a-z']+")) })
            }
        }
    }
}
