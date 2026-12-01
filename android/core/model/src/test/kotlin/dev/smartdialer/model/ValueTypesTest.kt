package dev.smartdialer.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant

class ValueTypesTest {
    private fun refused(make: () -> Any) {
        assertThrows(IllegalArgumentException::class.java) { make() }
    }

    private fun pattern(steps: List<Int>, step: Duration = Duration.ofMillis(100)) =
        VibrationPattern(PatternId("p"), "Pattern", step, steps)

    @Test
    fun aPatternLastsAsLongAsItsSteps() {
        assertEquals(Duration.ofMillis(400), pattern(listOf(0, 1, 2, 3)).length)
        assertEquals(Duration.ZERO, pattern(emptyList()).length)
    }

    @Test
    fun aPatternRefusesUnplayableValues() {
        refused { pattern(listOf(4)) }
        refused { pattern(listOf(-1)) }
        refused { pattern(listOf(1), step = Duration.ZERO) }
    }

    @Test
    fun aPersonsSoundChoicesReplaceOnlyWhatTheySet() {
        val everyone = RingSettings(startQuiet = false)
        val chosen = PersonSound(mode = RingMode.Vibrate, pattern = PatternId("sos"))

        assertEquals(everyone, everyone.withChoicesOf(PersonSound()))
        assertEquals(
            everyone.copy(mode = RingMode.Vibrate, pattern = PatternId("sos")),
            everyone.withChoicesOf(chosen),
        )
    }

    @Test
    fun aCorrectedLineShowsTheCorrection() {
        val line = TranscriptLine(LineId("1"), Duration.ZERO, Speaker.Them, "Three thirsty works.")

        assertEquals("Three thirsty works.", line.shownText)
        assertEquals("Three thirty works.", line.copy(correction = "Three thirty works.").shownText)
    }

    @Test
    fun aSummaryCountsAsEditedOnlyWhileItDiffersFromTheFirstOne() {
        val call = SavedCall(Party.Hidden, Instant.EPOCH, Duration.ofSeconds(65))
        val made = CallNotes(CallId("c"), call, summary = listOf("Package left at the side door"))
        val edited = made.copy(summary = listOf("Package is inside"))

        assertFalse(made.summaryEdited)
        assertTrue(edited.summaryEdited)
        assertFalse(edited.copy(summary = edited.originalSummary).summaryEdited)
    }

    @Test
    fun recordingWithoutANoticeCanOnlyBeChosenForOnePartyCalls() {
        assertEquals(ConsentAction.Quiet, RecordingRuleSettings().oneParty)

        refused { RecordingRuleSettings(everyone = ConsentAction.Quiet) }
        refused { RecordingRuleSettings(unknown = ConsentAction.Quiet) }
        refused { RecordingRuleSettings().copy(everyone = ConsentAction.Quiet) }
    }

    @Test
    fun aPortraitThatShowsAFileNeedsOne() {
        val person = PersonId("p")
        val media = PortraitMedia(FileRef("clip"))

        refused { Portrait(person, type = PortraitType.Photo) }
        assertEquals(media, Portrait(person, type = PortraitType.Video, media = media).media)
        assertEquals(null, Portrait(person, type = PortraitType.Preset).media)
    }

    @Test
    fun framingStaysOnThePicture() {
        assertEquals(2f, Framing(zoom = 2f, offsetX = -1f, offsetY = 1f).zoom)

        refused { Framing(zoom = 0.5f) }
        refused { Framing(zoom = Float.NaN) }
        refused { Framing(offsetX = 1.5f) }
        refused { Framing(offsetY = Float.NaN) }
    }

    @Test
    fun placesRefuseImpossibleLocations() {
        assertEquals(180.0, GeoPoint(-90.0, 180.0).longitude, 0.0)

        refused { GeoPoint(90.1, 0.0) }
        refused { GeoPoint(0.0, -180.1) }
        refused { GeoPoint(Double.NaN, 0.0) }
        refused { Place(PlaceId("p"), "Home", radiusMeters = 0) }
    }
}
