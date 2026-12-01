package dev.smartdialer.storage

import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.ColorStyle
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.CallRule
import dev.smartdialer.ui.data.ConsentAction
import dev.smartdialer.ui.data.FavoritesLayout
import dev.smartdialer.ui.data.Greeting
import dev.smartdialer.ui.data.InCallLayout
import dev.smartdialer.ui.data.NextStep
import dev.smartdialer.ui.data.PersonSound
import dev.smartdialer.ui.data.Place
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.PresetArt
import dev.smartdialer.ui.data.Retention
import dev.smartdialer.ui.data.RingMode
import dev.smartdialer.ui.data.RuleAction
import dev.smartdialer.ui.data.RuleMatch
import dev.smartdialer.ui.data.RuleTime
import dev.smartdialer.ui.data.TimedNote
import dev.smartdialer.ui.data.VibrationPattern
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration

private const val SECRET = "zebra-secret"

/** Changes every saved item and setting away from its default. */
private fun changeEverything(app: AppState) {
    app.theme = app.theme.copy(
        mode = ThemeMode.Dark,
        source = ColorSource.Seed,
        seed = SeedColor.Rose,
        secondSeed = SeedColor.Green,
        style = ColorStyle.Cmf,
    )
    app.answerStyle = AnswerStyle.Tap
    app.favoritesLayout = FavoritesLayout.Grid
    app.inCallLayout = InCallLayout.LargePills

    app.sounds.mode = RingMode.Vibrate
    app.sounds.toneId = "bell"
    app.sounds.patternId = "mine-1"
    app.sounds.startQuiet = false
    app.sounds.savePattern(VibrationPattern("mine-1", "$SECRET melody", 85, listOf(3, 0, 1, 2)))
    app.sounds.people["Ada Okafor"] = PersonSound(mode = RingMode.Silent, patternId = "mine-1")

    app.places.tagging = false
    app.places.oneParty = ConsentAction.Off
    app.places.everyone = ConsentAction.Off
    app.places.unknown = ConsentAction.Off
    app.places.stricter["US-TX"] = true
    app.places.places.removeAll { it.id == "gym" }
    app.places.places.add(Place("place-1", "$SECRET studio", "work", "US-CA", 350, true, "Work"))
    app.places.hereId = null
    app.places.contactRegion["Ben Alvarez"] = "DE"

    app.portraits.save(
        app.portraits.cardFor("Mom").copy(type = PortraitType.Preset, preset = PresetArt.Plum, letterStyle = 2),
    )

    app.people.favorites["Ada Okafor"] = false
    app.people.notes["Ada Okafor"] = "$SECRET contact note"
    app.people.sims["Mom"] = 2
    app.people.deletedHistory["Ben Alvarez"] = true
    app.people.deletedMessages.add("Gus Lindqvist")

    app.settings.rules.removeAt(0)
    app.settings.saveRule(CallRule(7, RuleMatch.Prefix, "+44 70", RuleTime.Work, RuleAction.Silence))
    app.settings.blocked.add("(303) 555-0100")
    app.settings.recordSelected.remove("Hana Sato")
    app.settings.warnSpam = false
    app.settings.blockSpam = false
    app.settings.blockHidden = true
    app.settings.unknownCallers = dev.smartdialer.ui.data.UnknownCallers.Screen
    app.settings.spamCallers = dev.smartdialer.ui.data.SpamCallers.Ring
    app.settings.voice = "Android system voice"
    app.settings.script = "Who is calling?"
    app.settings.liveTranscript = false
    app.settings.saveScreeningAudio = true
    app.settings.messageOnMissed = false
    app.settings.messageOnDeclined = false
    app.settings.greeting = Greeting.Spoken
    app.settings.greetingSeconds = 4
    app.settings.greetingText = "Leave a message"
    app.settings.contactsGreetingOn = true
    app.settings.contactsGreeting = Greeting.Spoken
    app.settings.contactsGreetingSeconds = 5
    app.settings.contactsGreetingText = "Hi there"
    app.settings.recordUnknown = false
    app.settings.recordContacts = true
    app.settings.transcribe = false
    app.settings.summarize = false
    app.settings.retention = Retention.Year
    app.settings.includeRecordings = false
    app.settings.flipToSilence = false
    app.settings.pocketProtection = false

    app.calls.looseNotes["(303) 555-0100"] = "$SECRET loose note"
    val call = app.calls.byId("ada")
    call.note = "$SECRET call note"
    call.timedNotes.add(TimedNote(12, "$SECRET timed note"))
    call.highlights.add(2)
    call.fixes[1] = "$SECRET fix"
    call.summary[0] = "$SECRET summary"
    call.steps[0] = NextStep("$SECRET step", true)
    call.tags.add("$SECRET tag")
    call.consent = ConsentRecord.NoNotice(Duration.ofSeconds(9))
}

private fun everything(app: AppState): Map<String, Any> = plainSettings(app).associate { it.key to it.read() } +
    privateParts(app).associate { "${it.section}/${it.id}" to it.read() }

class StorageTest {
    private val disk = Disk()

    private fun savedChanges() = Run(disk).also {
        changeEverything(it.app)
        it.save()
        assertEquals(emptyList<Problem>(), it.failures)
    }

    @Test
    fun everyChangeSurvivesARestart() {
        val first = savedChanges()
        val second = Run(disk)

        assertEquals(emptyList<Problem>(), second.problems)
        assertEquals(everything(first.app), everything(second.app))
        // The test above would pass for an item it forgot to change, so check that it did.
        val defaults = everything(AppState())
        everything(first.app)
            .filterKeys { it != "call/hana" && it != "call/delivery" }
            .forEach { (key, value) -> assertNotEquals(key, defaults[key], value) }
        assertNull(second.app.places.hereId)
        assertNull(second.app.places.byId("gym"))
    }

    @Test
    fun startingAndSavingWithoutChangesWritesNothing() {
        Run(disk).save()
        assertEquals(0, disk.rows.writes)
        assertEquals(0, disk.settings.writes)

        savedChanges()
        val rows = disk.rows.writes
        val settings = disk.settings.writes
        Run(disk).save()
        assertEquals(rows, disk.rows.writes)
        assertEquals(settings, disk.settings.writes)
    }

    @Test
    fun onlyWhatChangedIsWritten() {
        val run = Run(disk)
        run.app.people.notes["Mom"] = "Call on Sundays"
        run.save()
        run.app.people.notes["Mom"] = "Call on Saturdays"
        run.save()

        assertEquals(2, disk.rows.writes)
        assertEquals(listOf("contactNotes"), disk.rows.rows.map { it.section })
        assertEquals(0, disk.settings.writes)
    }

    @Test
    fun removedThingsStayRemoved() {
        savedChanges()
        val second = Run(disk)
        second.app.people.notes.clear()
        second.app.settings.blocked.clear()
        second.app.portraits.reset("Mom")
        second.app.calls.byId("ada").timedNotes.clear()
        second.save()

        val third = Run(disk)
        assertTrue(third.app.people.notes.isEmpty())
        assertTrue(third.app.settings.blocked.isEmpty())
        assertTrue(third.app.portraits.custom.isEmpty())
        assertTrue(third.app.calls.byId("ada").timedNotes.isEmpty())
    }

    @Test
    fun aSavedCallKeepsItsOwnCopyAndCanBeRestored() {
        val original = AppState().calls.byId("ada")
        savedChanges()
        val call = Run(disk).app.calls.byId("ada")

        assertEquals("Ada Okafor", call.name)
        assertEquals("(415) 555-0112", call.number)
        assertEquals(original.startedAt, call.startedAt)
        assertEquals(original.seconds, call.seconds)
        assertEquals(original.lines, call.lines)
        assertTrue(call.edited)
        call.restoreOriginal()
        assertEquals(original.summary.toList(), call.summary.toList())
        assertEquals(original.lineText(1), call.lineText(1))
    }

    @Test
    fun blankRowsFromAnUnfinishedEditAreDropped() {
        val run = Run(disk)
        run.app.calls.byId("ada").summary.add("")
        run.app.calls.byId("ada").steps.add(NextStep(" "))
        run.save()

        val call = Run(disk).app.calls.byId("ada")
        assertEquals(3, call.summary.size)
        assertEquals(3, call.steps.size)
    }

    @Test
    fun privateTextIsNeverStoredInTheClear() {
        savedChanges()
        val private = listOf(
            SECRET, "Ada", "Okafor", "Alvarez", "Gus", "555-01", "+44 70", "printed copies", "Thursday",
        )
        val inRows = disk.rows.rows.joinToString { it.section + String(it.value, Charsets.ISO_8859_1) }
        val inSettings = disk.settings.values.entries.joinToString { "${it.key}=${it.value}" }
        private.forEach {
            assertTrue("$it is readable in the database", it !in inRows)
            assertTrue("$it is readable in the settings", it !in inSettings)
        }
    }

    @Test
    fun aValueThatCannotBeOpenedIsKeptAndTheRestStillLoads() {
        savedChanges()
        val damaged = disk.rows.rows.indexOfFirst { it.section == "contactNotes" }
        val bytes = byteArrayOf(1, 2, 3)
        disk.rows.rows[damaged] = Row(disk.rows.rows[damaged].key, "contactNotes", bytes)

        val second = Run(disk)
        assertEquals(listOf("contactNotes"), second.problems.map { it.section })
        assertTrue(second.app.people.notes.isEmpty())
        assertEquals(2, second.app.people.sims["Mom"])

        second.app.people.notes["Mom"] = "New note"
        second.save()
        assertArrayEquals(bytes, disk.rows.rows[damaged].value)
        assertEquals("New note", Run(disk).app.people.notes["Mom"])
    }

    @Test
    fun aValueThatCannotBeUnderstoodIsKept() {
        val vault = Vault(disk.rows, FakeCipher(), FakeFormat)
        vault.write("sims", "", mapOf("Mom" to "two"))
        vault.write("call", "ada", mapOf("id" to "ada"))
        vault.write("somethingNewer", "", listOf("x"))
        val before = disk.rows.rows.map { it.value.copyOf() }

        val run = Run(disk)
        // An unknown section is simply left alone; the other two are reported.
        assertEquals(listOf("sims", "call"), run.problems.map { it.section })
        assertEquals(3, run.app.calls.calls.size)
        run.app.people.sims["Mom"] = 2
        run.app.calls.byId("ada").note = "Still works"
        run.save()

        before.forEachIndexed { i, value -> assertArrayEquals(value, disk.rows.rows[i].value) }
        val next = Run(disk)
        assertEquals(2, next.app.people.sims["Mom"])
        assertEquals("Still works", next.app.calls.byId("ada").note)
    }

    @Test
    fun aLostKeyKeepsEveryOldValue() {
        savedChanges()
        val before = disk.rows.rows.map { it.value.copyOf() }

        val other = Run(disk, FakeCipher(0x33))
        assertEquals(before.size, other.problems.size)
        assertTrue(other.app.people.notes.isEmpty())
        other.save()
        other.app.people.notes["Mom"] = "After the key changed"
        other.save()

        before.forEachIndexed { i, value -> assertArrayEquals(value, disk.rows.rows[i].value) }
        assertEquals(before.size + 1, disk.rows.rows.size)
        assertEquals("After the key changed", Run(disk, FakeCipher(0x33)).app.people.notes["Mom"])
    }

    @Test
    fun whatEarlierVersionsSavedAsDisplayTextStillLoads() {
        val vault = Vault(disk.rows, FakeCipher(), FakeFormat)
        val call = mapOf(
            "id" to "ada",
            "name" to "Ada Okafor",
            "number" to "(415) 555-0112",
            "when" to "Today, 2:14 PM",
            "seconds" to 252,
            "place" to "office",
            "lines" to emptyList<Any>(),
            "originalSummary" to emptyList<Any>(),
            "summary" to emptyList<Any>(),
            "steps" to emptyList<Any>(),
            "note" to "Kept",
            "timedNotes" to emptyList<Any>(),
            "highlights" to emptyList<Any>(),
            "fixes" to emptyMap<String, Any>(),
            "consent" to "Notice given; they stayed on the line at 0:06",
            "tags" to emptyList<Any>(),
        )
        vault.write("call", "ada", call)
        val rule = mapOf("id" to 4, "match" to "Country", "value" to "germany", "time" to "Any", "action" to "Block")
        vault.write("blockingRules", "", listOf(rule))

        val run = Run(disk)
        assertEquals(emptyList<Problem>(), run.problems)
        val shipped = AppState().calls.byId("ada")
        val loaded = run.app.calls.byId("ada")
        assertEquals("Kept", loaded.note)
        assertEquals(shipped.startedAt, loaded.startedAt)
        assertEquals(shipped.consent, loaded.consent)
        assertEquals("DE", run.app.settings.rules.single().value)
    }

    @Test
    fun theTimeAndTheConsentOfACallAreSavedAsValues() {
        val first = Run(disk)
        val call = first.app.calls.byId("ada")
        call.consent = null
        call.note = "changed"
        first.save()
        assertNull(Run(disk).app.calls.byId("ada").consent)

        call.consent = ConsentRecord.NoticeGiven(Duration.ofSeconds(7), NoticeOccasion.Screening)
        first.save()
        assertEquals(call.consent, Run(disk).app.calls.byId("ada").consent)
    }

    @Test
    fun aValueCannotBeMovedToAnotherSection() {
        savedChanges()
        val notes = disk.rows.rows.first { it.section == "contactNotes" }
        disk.rows.rows.add(Row(disk.rows.rows.last().key + 1, "looseNotes", notes.value))

        val run = Run(disk)
        assertEquals(listOf("looseNotes"), run.problems.map { it.section })
        assertEquals(setOf("(303) 555-0100"), run.app.calls.looseNotes.keys.toSet())
    }

    @Test
    fun anEditAfterAnUnreadableNewerRowStillWins() {
        val first = Run(disk)
        first.app.people.notes["Mom"] = "Old"
        first.save()
        // A newer row sealed with a key that is not available just now.
        Vault(disk.rows, FakeCipher(0x33), FakeFormat).write("contactNotes", "", mapOf("Mom" to "Other key"))

        val second = Run(disk)
        second.app.people.notes["Mom"] = "Newest"
        second.save()
        assertEquals(3, disk.rows.rows.size)
        assertEquals("Newest", Run(disk).app.people.notes["Mom"])
    }

    @Test
    fun anUnknownSettingStaysUntilTheUserChangesIt() {
        disk.settings.values["layout.answer"] = "Wave"
        disk.settings.values["blocking.warnSpam"] = "not a switch"
        disk.settings.values["layout.favorites"] = "Grid"

        val run = Run(disk)
        run.save()
        assertEquals(setOf("layout.answer", "blocking.warnSpam"), run.problems.map { it.section }.toSet())
        assertEquals(AnswerStyle.Swipe, run.app.answerStyle)
        assertEquals(FavoritesLayout.Grid, run.app.favoritesLayout)
        assertEquals("Wave", disk.settings.values["layout.answer"])
        assertEquals(0, disk.settings.writes)

        run.app.answerStyle = AnswerStyle.Tap
        run.save()
        assertEquals("Tap", disk.settings.values["layout.answer"])
    }

    @Test
    fun aFailedWriteIsReportedWithoutItsContent() {
        val cipher = FakeCipher()
        val run = Run(disk, cipher)
        cipher.broken = true
        run.app.people.notes["Mom"] = SECRET
        run.save()

        assertEquals(listOf(Problem("contactNotes", "IllegalStateException")), run.failures)
        assertTrue(disk.rows.rows.isEmpty())
    }

    @Test
    fun aPreviewThemeIsNotSaved() {
        val run = Run(disk)
        run.app.previewMode = ThemeMode.Dark
        run.save()
        assertEquals(0, disk.settings.writes)
        assertEquals(ThemeMode.Dark, run.app.shownTheme.mode)

        run.app.theme = run.app.theme.copy(mode = ThemeMode.Light)
        assertEquals(ThemeMode.Light, run.app.shownTheme.mode)
    }
}
