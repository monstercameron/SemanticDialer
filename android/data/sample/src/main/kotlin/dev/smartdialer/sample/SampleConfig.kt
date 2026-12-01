package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateMapOf
import dev.smartdialer.domain.data.NumberListImport
import dev.smartdialer.domain.data.PlaceRepository
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SoundRepository
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.SoundCatalog
import dev.smartdialer.model.TimeWindow
import dev.smartdialer.model.Tone
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.ui.data.Regions
import kotlinx.coroutines.flow.Flow
import java.time.Duration
import java.time.LocalTime
import dev.smartdialer.ui.data.CallRule as UiCallRule
import dev.smartdialer.ui.data.Place as UiPlace
import dev.smartdialer.ui.data.RuleAction as UiRuleAction
import dev.smartdialer.ui.data.RuleMatch as UiRuleMatch
import dev.smartdialer.ui.data.RuleTime as UiRuleTime
import dev.smartdialer.ui.data.VibrationPattern as UiVibrationPattern

/** The hours shown for a custom-hours rule whose hours AppState did not keep. */
private val customHours = TimeWindow(LocalTime.of(20, 0), LocalTime.of(8, 0))

/**
 * Blocking choices from AppState's settings. A rule's own hours and repeat time, and imported
 * number lists, are kept in memory.
 */
internal class SampleRules(private val context: SampleContext) : RuleRepository {
    private val settings = context.app.settings
    private val beyond = Overlay<Int, UiCallRule, CallRule>()
    private val imported = mutableStateMapOf<NumberListKind, NumberList>()
    private val files = mutableStateMapOf<FileRef, Pair<Int, Int>>()
    private val started = context.time.now()

    /** Makes [file] readable as a list with this many good and rejected rows. */
    fun offerFile(file: FileRef, entries: Int, rejected: Int = 0) {
        files[file] = entries to rejected
    }

    /** A country as typed on the rules page, which may be a region's name rather than its code. */
    private fun country(text: String) = RegionCode(
        Regions.all.firstOrNull { it.name.equals(text, ignoreCase = true) }?.code ?: text,
    )

    private fun read(rule: UiCallRule): CallRule {
        val id = RuleId(context.rules.id(rule.id))
        beyond.find(rule.id, rule)?.let { return it.copy(id = id) }
        return CallRule(
            id = id,
            match = when (rule.match) {
                UiRuleMatch.Prefix -> RuleMatch.Prefix(rule.value)
                UiRuleMatch.Country -> RuleMatch.Country(country(rule.value))
                UiRuleMatch.NotInContacts -> RuleMatch.NotInContacts
                UiRuleMatch.Repeat -> RuleMatch.Repeat()
                UiRuleMatch.Pattern -> RuleMatch.Pattern(rule.value)
            },
            action = RuleAction.valueOf(rule.action.name),
            schedule = when (rule.time) {
                UiRuleTime.Any -> RuleSchedule.Always
                UiRuleTime.Nights -> RuleSchedule.Nights
                UiRuleTime.Work -> RuleSchedule.WorkHours
                UiRuleTime.Custom -> RuleSchedule.Custom(customHours)
            },
        )
    }

    private fun legacy(rule: CallRule, number: Int): UiCallRule {
        val match = rule.match
        return UiCallRule(
            id = number,
            match = when (match) {
                is RuleMatch.Prefix -> UiRuleMatch.Prefix
                is RuleMatch.Country -> UiRuleMatch.Country
                RuleMatch.NotInContacts -> UiRuleMatch.NotInContacts
                is RuleMatch.Repeat -> UiRuleMatch.Repeat
                is RuleMatch.Pattern -> UiRuleMatch.Pattern
            },
            value = when (match) {
                is RuleMatch.Prefix -> match.prefix
                is RuleMatch.Pattern -> match.pattern
                is RuleMatch.Country -> Regions.byCode(match.country.value)?.name ?: match.country.value
                RuleMatch.NotInContacts, is RuleMatch.Repeat -> ""
            },
            time = when (rule.schedule) {
                RuleSchedule.Always -> UiRuleTime.Any
                RuleSchedule.Nights -> UiRuleTime.Nights
                RuleSchedule.WorkHours -> UiRuleTime.Work
                is RuleSchedule.Custom -> UiRuleTime.Custom
            },
            action = UiRuleAction.valueOf(rule.action.name),
        )
    }

    private fun config() = BlockingConfig(
        rules = settings.rules.map(::read),
        blockedNumbers = settings.blocked.map(::PhoneNumber),
        blockHidden = settings.blockHidden,
        warnSpam = settings.warnSpam,
        blockSpam = settings.blockSpam,
    )

    private fun write(next: BlockingConfig) {
        val old = config()
        if (next.rules != old.rules) {
            val saved = next.rules.map { rule ->
                val number = context.rules.number(rule.id.value, settings.rules.map { it.id })
                legacy(rule, number).also { beyond.remember(number, it, rule) } to number
            }
            settings.rules.clear()
            settings.rules.addAll(saved.map { it.first })
        }
        if (next.blockedNumbers != old.blockedNumbers) {
            settings.blocked.clear()
            settings.blocked.addAll(next.blockedNumbers.map { it.raw })
        }
        settings.blockHidden = next.blockHidden
        settings.warnSpam = next.warnSpam
        settings.blockSpam = next.blockSpam
    }

    /** The list of one kind: the one imported here, or what the settings page says there is. */
    private fun list(kind: NumberListKind): NumberList? {
        imported[kind]?.let { return it }
        val seeded = context.seed.numberLists.firstOrNull { it.kind == kind }
        return when (kind) {
            NumberListKind.Spam ->
                if (settings.spamListReimported) seeded?.copy(importedAt = started) else seeded

            NumberListKind.CallerNames ->
                if (settings.namesImported) NumberList(kind, "caller-names.csv", started, 0) else seeded

            // The sample starts without a registry; one imported here is kept in memory.
            NumberListKind.DoNotCall -> seeded
        }
    }

    override fun rules(): Flow<BlockingConfig> = context.watch { config() }

    override suspend fun save(config: BlockingConfig) = context.write { write(config) }

    override suspend fun update(change: (BlockingConfig) -> BlockingConfig) = context.write { write(change(config())) }

    override fun numberLists(): Flow<List<NumberList>> = context.watch { NumberListKind.entries.mapNotNull(::list) }

    override suspend fun importNumberList(kind: NumberListKind, file: FileRef, sourceName: String): NumberListImport =
        context.write {
            val rows = files[file]
            if (rows == null) {
                NumberListImport.Unreadable
            } else {
                val list = NumberList(kind, sourceName, context.time.now(), rows.first, rows.second)
                imported[kind] = list
                when (kind) {
                    NumberListKind.Spam -> settings.spamListReimported = true
                    NumberListKind.CallerNames -> settings.namesImported = true
                    NumberListKind.DoNotCall -> Unit
                }
                NumberListImport.Imported(list)
            }
        }
}

/** AppState's places. It has no location for a place, so that is kept in memory. */
internal class SamplePlaces(private val context: SampleContext) : PlaceRepository {
    private val store = context.app.places
    private val centers = mutableStateMapOf<String, GeoPoint>()

    private fun read(place: UiPlace) = Place(
        id = context.placeId(place.id),
        name = place.name,
        kind = PlaceKind.entries.firstOrNull { it.name.equals(place.kind, ignoreCase = true) } ?: PlaceKind.Other,
        region = place.regionCode.takeIf { it.isNotEmpty() }?.let(::RegionCode),
        center = centers[place.id],
        radiusMeters = place.radiusMeters.coerceAtLeast(1),
        neverRecord = place.noRecord,
        tag = place.tag,
    )

    override fun places(): Flow<List<Place>> = context.watch { store.places.map(::read) }

    override fun place(id: PlaceId): Flow<Place?> = context.watch { store.byId(context.placeKey(id))?.let(::read) }

    override suspend fun save(place: Place) = context.write<Unit> {
        val key = context.placeKey(place.id)
        val saved = UiPlace(
            id = key,
            name = place.name,
            kind = place.kind.name.lowercase(),
            regionCode = place.region?.value.orEmpty(),
            radiusMeters = place.radiusMeters,
            noRecord = place.neverRecord,
            tag = place.tag,
        )
        val index = store.places.indexOfFirst { it.id == key }
        if (index >= 0) store.places[index] = saved else store.places.add(saved)
        val center = place.center
        if (center == null) centers.remove(key) else centers[key] = center
    }

    override suspend fun delete(id: PlaceId) = context.write {
        val key = context.placeKey(id)
        store.byId(key)?.let { context.deletedPlaceNames[key] = it.name }
        store.places.removeAll { it.id == key }
        centers.remove(key)
        if (store.hereId == key) store.hereId = null
    }
}

/** AppState's tones and vibration patterns. */
internal class SampleSounds(private val context: SampleContext, private val prefs: SamplePersonPrefs) :
    SoundRepository {
    private val store = context.app.sounds

    /** Patterns whose step is not a whole number of milliseconds. */
    private val exact = Overlay<String, UiVibrationPattern, VibrationPattern>()

    private fun read(pattern: UiVibrationPattern): VibrationPattern {
        val id = context.patternId(pattern.id)
        return exact.find(pattern.id, pattern)?.copy(id = id) ?: VibrationPattern(
            id = id,
            name = pattern.name,
            step = Duration.ofMillis(pattern.stepMillis.toLong().coerceAtLeast(1)),
            steps = pattern.steps.toList(),
            builtIn = pattern.builtIn,
        )
    }

    override fun catalog(): Flow<SoundCatalog> = context.watch {
        SoundCatalog(
            tones = store.tones.map { Tone(context.toneId(it.id), it.name) },
            patterns = store.patterns.map(::read),
        )
    }

    private fun isBuiltIn(key: String) = store.builtInPatterns.any { it.id == key }

    override suspend fun save(pattern: VibrationPattern) = context.write {
        val key = context.patternKey(pattern.id)
        require(!pattern.builtIn && !isBuiltIn(key)) { "A built-in pattern cannot be saved." }
        val millis = pattern.step.toMillis().coerceIn(1, Int.MAX_VALUE.toLong()).toInt()
        val saved = UiVibrationPattern(key, pattern.name, millis, pattern.steps.toList())
        store.savePattern(saved)
        exact.remember(key, saved, pattern)
    }

    override suspend fun deletePattern(id: PatternId) = context.write {
        val key = context.patternKey(id)
        if (store.customPatterns.any { it.id == key } && !isBuiltIn(key)) {
            // Moves those who used it before AppState does, so that nobody is left with an empty entry.
            prefs.changeAll {
                if (it.sound.pattern == id) it.copy(sound = it.sound.copy(pattern = null)) else it
            }
            // AppState itself puts everyone back on the default pattern.
            store.removePattern(key)
            exact.forget(key)
        }
    }
}
