package dev.smartdialer.testing.data

import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.PersonPrefsRepository
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.VibrationPattern
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import java.time.Duration

/** No rules or lists. [readableFile] makes a list file with the given good and rejected rows. */
class RuleHarness(
    val rules: RuleRepository,
    val readableFile: suspend (entries: Int, rejected: Int) -> FileRef,
    val unreadableFile: FileRef,
)

/** What every [RuleRepository] must do. */
class RuleContract(harness: suspend TestScope.() -> RuleHarness) : Contract<RuleHarness>(harness) {
    private fun rule(id: String) = CallRule(RuleId(id), RuleMatch.NotInContacts, RuleAction.Screen)

    init {
        case("saves the blocking choices and keeps rules in order") { h ->
            expectEquals(BlockingConfig(), h.rules.rules().first())
            val config = BlockingConfig(
                rules = listOf(rule("b"), rule("a")),
                blockedNumbers = listOf(PhoneNumber("(212) 555-0199")),
                blockHidden = true,
            )
            expectUpdate(h.rules.rules(), { it == config }) { h.rules.save(config) }
            h.rules.update { it.copy(rules = it.rules.reversed(), blockedNumbers = emptyList()) }
            val now = h.rules.rules().first()
            expectEquals(listOf(rule("a"), rule("b")), now.rules)
            expect(now.blockHidden && now.blockedNumbers.isEmpty(), "Each change must build on the last")
            expectThrows<IllegalStateException> { h.rules.update { error("no") } }
            expectEquals(now, h.rules.rules().first())
        }
        case("imports one list of each kind and leaves all alone when a file is unreadable") { h ->
            suspend fun import(file: FileRef, name: String) = h.rules.importNumberList(NumberListKind.Spam, file, name)
            import(h.readableFile(10, 0), "old.csv")
            val result = import(h.readableFile(20, 3), "new.csv")
            val list = h.rules.numberLists().first().single()
            expectEquals(NumberListImport.Imported(list), result)
            expectEquals("new.csv", list.sourceName)
            expectEquals(20, list.entries)
            expectEquals(3, list.rejected)
            expectEquals(NumberListImport.Unreadable, import(h.unreadableFile, "bad.csv"))
            expectEquals(listOf(list), h.rules.numberLists().first())
        }
    }
}

/** No places, with the place settings of the same data. */
class PlaceHarness(val places: PlaceRepository, val settings: SettingsStore<PlaceSettings>)

/** What every [PlaceRepository] must do. */
class PlaceContract(harness: suspend TestScope.() -> PlaceHarness) : Contract<PlaceHarness>(harness) {
    private val home = Place(PlaceId("home"), "Home")
    private val office = Place(PlaceId("office"), "Office")

    init {
        case("adds places in order and replaces one where it is") { h ->
            expectUpdate(h.places.places(), { it == listOf(home) }) { h.places.save(home) }
            h.places.save(office)
            val renamed = home.copy(name = "Flat", neverRecord = true)
            h.places.save(renamed)
            expectEquals(listOf(renamed, office), h.places.places().first())
            expectEquals(renamed, h.places.place(home.id).first())
        }
        case("clears the chosen place only when it is the one deleted") { h ->
            h.places.save(home)
            h.places.save(office)
            h.settings.update { it.copy(chosenPlace = office.id) }
            h.places.delete(home.id)
            expectEquals(office.id, h.settings.value.value.chosenPlace)
            h.places.delete(office.id)
            expectEquals(null, h.settings.value.value.chosenPlace)
            expectEquals(emptyList<Place>(), h.places.places().first())
            expectEquals(null, h.places.place(office.id).first())
        }
    }
}

/**
 * Sounds with only the built-in ones, including those [RingSettings] starts with, and the ring
 * settings and person preferences of the same data.
 */
class SoundHarness(val sounds: SoundRepository, val ring: SettingsStore<RingSettings>, val prefs: PersonPrefsRepository)

/** What every [SoundRepository] must do. */
class SoundContract(harness: suspend TestScope.() -> SoundHarness) : Contract<SoundHarness>(harness) {
    private val mine = VibrationPattern(PatternId("mine"), "Mine", Duration.ofMillis(100), listOf(1, 0))

    init {
        case("adds and replaces the user's patterns after the built-in ones") { h ->
            val builtIn = h.sounds.catalog().first().patterns
            expect(builtIn.any { it.id == RingSettings().pattern }, "The default pattern must be there")
            expect(h.sounds.catalog().first().tones.any { it.id == RingSettings().tone }, "The default tone too")
            expectUpdate(h.sounds.catalog(), { it.patterns == builtIn + mine }) { h.sounds.save(mine) }
            val renamed = mine.copy(name = "Renamed")
            h.sounds.save(renamed)
            expectEquals(builtIn + renamed, h.sounds.catalog().first().patterns)
        }
        case("never changes a built-in pattern") { h ->
            val before = h.sounds.catalog().first()
            val builtIn = before.patterns.first()
            expectThrows<IllegalArgumentException> { h.sounds.save(builtIn) }
            expectThrows<IllegalArgumentException> { h.sounds.save(mine.copy(id = builtIn.id)) }
            h.sounds.deletePattern(builtIn.id)
            expectEquals(before, h.sounds.catalog().first())
        }
        case("moves whoever used a deleted pattern back to the usual one") { h ->
            val ada = PersonId("ada")
            val before = h.sounds.catalog().first()
            h.sounds.save(mine)
            h.ring.update { it.copy(pattern = mine.id) }
            h.prefs.update(ada) { it.copy(note = "n", sound = PersonSound(tone = ToneId("t"), pattern = mine.id)) }
            h.sounds.deletePattern(mine.id)
            expectEquals(before, h.sounds.catalog().first())
            expectEquals(RingSettings().pattern, h.ring.value.value.pattern)
            val prefs = h.prefs.prefs(ada).first()
            expectEquals(PersonSound(tone = ToneId("t")), prefs.sound)
            expectEquals("n", prefs.note)
        }
    }
}

/** What every [SettingsStore] must do, checked on one that starts with default [RingSettings]. */
class SettingsContract(harness: suspend TestScope.() -> SettingsStore<RingSettings>) :
    Contract<SettingsStore<RingSettings>>(harness) {
    init {
        case("starts with the defaults and builds each change on the last") { store ->
            expectEquals(RingSettings(), store.value.value)
            expectUpdate(store.value, { !it.startQuiet }) { store.update { it.copy(startQuiet = false) } }
            store.update { it.copy(tone = ToneId("bell")) }
            expectEquals(RingSettings(tone = ToneId("bell"), startQuiet = false), store.value.value)
        }
        case("saves nothing from a change that fails") { store ->
            expectThrows<IllegalStateException> { store.update { error("no") } }
            expectEquals(RingSettings(), store.value.value)
        }
    }
}
