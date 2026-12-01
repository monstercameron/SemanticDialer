package dev.smartdialer.domain.export

import dev.smartdialer.domain.recording.ConsentInput
import dev.smartdialer.domain.recording.LocationConsentPolicy
import dev.smartdialer.domain.recording.Reading
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.domain.recording.RemoteParty
import dev.smartdialer.domain.recording.Whereabouts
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
    fun theStricterOfTwoContactRegionsStaysWhicheverSideHasIt() {
        val ada = PersonId("ada")
        fun merged(local: String?, imported: String?) = mergePrefs(
            PersonPrefs(ada, region = local?.let(::RegionCode)),
            PersonPrefs(ada, region = imported?.let(::RegionCode)),
        ).region?.value

        // Recording off, then everyone, then not known, then one party; each in both directions.
        val strictestFirst = listOf("AU", "US-CA", "FR", "US-NY")
        strictestFirst.forEachIndexed { rank, stricter ->
            strictestFirst.drop(rank + 1).forEach { looser ->
                assertEquals("$stricter, $looser", stricter, merged(stricter, looser))
                assertEquals("$looser, $stricter", stricter, merged(looser, stricter))
            }
        }
        assertEquals("AU-NSW", merged("US-CA", "AU-NSW"))
        // Alike: this phone's. A region set on one side only is never given up.
        assertEquals("US-CA", merged("US-CA", "US-FL"))
        assertEquals("US-FL", merged("US-FL", "US-CA"))
        assertEquals("US-NY", merged(null, "US-NY"))
        assertEquals("US-NY", merged("US-NY", null))
    }

    @Test
    fun theKeptRegionRulesACallAsBothTogetherWould() {
        val regions = RecordingRegions.all.map { it.code } + RegionCode("AU-NSW") + RegionCode("US-ZZ")
        val stricter = setOf(RegionCode("US-OR"))
        // Every choice there is, since which region restricts more depends on them.
        val choices = listOf(ConsentAction.Quiet, ConsentAction.Announce, ConsentAction.Off).flatMap { one ->
            listOf(ConsentAction.Announce, ConsentAction.Off).flatMap { everyone ->
                listOf(ConsentAction.Announce, ConsentAction.Off).map { unknown ->
                    RecordingRuleSettings(one, everyone, unknown, stricter)
                }
            }
        }
        val caller = Party.Known(PhoneNumber("2125550100"))
        val here = Whereabouts(listOf(Place(PlaceId("home"), "Home", region = RegionCode("US-NY"))))
        fun decide(set: List<RegionCode?>, settings: RecordingRuleSettings) = LocationConsentPolicy().evaluate(
            ConsentInput(
                others = set.map { RemoteParty(caller, Reading.Value(it)) },
                whereabouts = Reading.Value(here),
                settings = Reading.Value(settings),
                emergency = false,
                canSpeakNotice = true,
            ),
        )

        for (settings in choices) {
            regions.forEach { first ->
                regions.forEach { second ->
                    val ada = PersonId("ada")
                    val kept = mergePrefs(PersonPrefs(ada, region = first), PersonPrefs(ada, region = second), settings)
                    val both = decide(listOf(first, second), settings)
                    val one = decide(listOf(kept.region), settings)
                    val context = "$first, $second, $settings"
                    assertEquals(context, both.action, one.action)
                    // Where recording is off, the level shown no longer matters.
                    if (both.action != ConsentAction.Off) assertEquals(context, both.level, one.level)
                }
            }
        }
    }

    @Test
    fun theStricterOfTwoPlaceRegionsStays() {
        fun merged(local: String?, imported: String?) = mergePlace(
            Place(PlaceId("p"), "Mine", region = local?.let(::RegionCode)),
            Place(PlaceId("p"), "Theirs", region = imported?.let(::RegionCode)),
        ).region?.value

        assertEquals("AU", merged("US-NY", "AU"))
        assertEquals("AU", merged("AU", "US-NY"))
        assertEquals("US-CA", merged("US-NY", "US-CA"))
        assertEquals("US-CA", merged(null, "US-CA"))
        // A place with no region is judged as not known, which restricts more than one party.
        assertEquals(null, merged(null, "US-NY"))
        assertEquals(null, merged("US-NY", null))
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
