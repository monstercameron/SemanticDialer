package dev.smartdialer.domain.export

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.SimId
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VoiceMessage
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant

class MergeRulesTest {
    @Test
    fun mergeIsPreselected() {
        assertEquals(ImportMode.Merge, ImportMode.entries.first())
    }

    @Test
    fun bothExportBoxesStartTicked() {
        assertEquals(ExportOptions(includeRecordings = true, includeTranscripts = true), ExportOptions())
    }

    @Test
    fun aPersonsChoicesStayAndOnlyGapsAreFilled() {
        val ada = PersonId("ada")
        val local = PersonPrefs(ada, "mine", region = RegionCode("DE"), sound = PersonSound(mode = RingMode.Ring))
        val imported = PersonPrefs(
            ada,
            "theirs",
            SimId("sim"),
            RegionCode("US-TX"),
            PersonSound(RingMode.Silent, ToneId("tone"), ringThroughSilent = true),
        )

        val merged = mergePrefs(local, imported)

        assertEquals(
            PersonPrefs(
                ada,
                "mine",
                SimId("sim"),
                RegionCode("DE"),
                PersonSound(RingMode.Ring, ToneId("tone"), ringThroughSilent = false),
            ),
            merged,
        )
        assertEquals("theirs", mergePrefs(PersonPrefs(ada, "  "), imported).note)
    }

    @Test
    fun neverRecordIsKeptFromEitherSide() {
        val local = Place(PlaceId("p"), "Mine")
        val imported = Place(PlaceId("p"), "Theirs", neverRecord = true)

        assertEquals(local.copy(neverRecord = true), mergePlace(local, imported))
        assertEquals(imported, mergePlace(imported, local))
    }

    @Test
    fun theirRulesAndNumbersFollowMine() {
        fun rule(id: String, prefix: String, action: RuleAction = RuleAction.Block) =
            CallRule(RuleId(id), RuleMatch.Prefix(prefix), action)
        val local = BlockingConfig(
            rules = listOf(rule("1", "900")),
            blockedNumbers = listOf(PhoneNumber("(212) 555-0199")),
            blockSpam = false,
        )
        val imported = BlockingConfig(
            rules = listOf(
                // The same id, the same rule under another id, and one that is new.
                rule("1", "901"),
                rule("2", "900"),
                rule("3", "900", RuleAction.Allow),
            ),
            blockedNumbers = listOf(PhoneNumber("2125550199"), PhoneNumber("2125550100")),
            blockHidden = true,
        )

        val merged = mergeBlocking(local, imported)

        assertEquals(local.rules + imported.rules[2], merged.rules)
        assertEquals(local.blockedNumbers + PhoneNumber("2125550100"), merged.blockedNumbers)
        assertEquals(false, merged.blockSpam)
        assertEquals(false, merged.blockHidden)
        assertEquals(merged, mergeBlocking(merged, imported))
    }

    @Test
    fun recordingRulesOnlyGetStricter() {
        val first = RecordingRuleSettings(
            oneParty = ConsentAction.Off,
            everyone = ConsentAction.Announce,
            stricterRegions = setOf(RegionCode("US-TX")),
        )
        val second = RecordingRuleSettings(
            oneParty = ConsentAction.Announce,
            everyone = ConsentAction.Off,
            stricterRegions = setOf(RegionCode("GB")),
        )
        val expected = RecordingRuleSettings(
            ConsentAction.Off,
            ConsentAction.Off,
            ConsentAction.Announce,
            setOf(RegionCode("US-TX"), RegionCode("GB")),
        )

        assertEquals(expected, mergeRecordingRules(first, second))
        assertEquals(expected, mergeRecordingRules(second, first))
        assertEquals(first, mergeRecordingRules(first, RecordingRuleSettings()))
    }

    @Test
    fun aMessageGainsOnlyWhatItLacks() {
        val local = VoiceMessage(
            MessageId("m"),
            Party.Hidden,
            Instant.EPOCH,
            Duration.ZERO,
            MessageOrigin.TakenHere,
            unread = false,
            call = CallId("c"),
        )
        val imported = local.copy(unread = true, transcript = "words", audio = FileRef("audio"))

        assertEquals(local.copy(transcript = "words", audio = FileRef("audio")), mergeMessage(local, imported))
        val own = local.copy(transcript = "mine", audio = FileRef("mine"))
        assertEquals(own, mergeMessage(own, imported))
        assertEquals(local, mergeMessage(local, imported.copy(call = CallId("another"))))
        assertEquals(local, mergeMessage(local, imported.copy(origin = MessageOrigin.CarrierVoicemail)))
    }
}
