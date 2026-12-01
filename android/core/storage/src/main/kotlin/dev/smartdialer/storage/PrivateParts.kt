package dev.smartdialer.storage

import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateMap
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.CallRule
import dev.smartdialer.ui.data.NextStep
import dev.smartdialer.ui.data.PersonSound
import dev.smartdialer.ui.data.Place
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.PresetArt
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.data.RingMode
import dev.smartdialer.ui.data.RuleAction
import dev.smartdialer.ui.data.RuleMatch
import dev.smartdialer.ui.data.RuleTime
import dev.smartdialer.ui.data.SampleDay
import dev.smartdialer.ui.data.SampleTime
import dev.smartdialer.ui.data.TimedNote
import dev.smartdialer.ui.data.TranscriptLine
import dev.smartdialer.ui.data.TypeLayout
import dev.smartdialer.ui.data.VibrationPattern
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime

/**
 * One private item of the app state: what to save of it, and how to put a saved copy back.
 * [read] returns a fresh tree that shares nothing with the state. [decode] checks a whole saved
 * tree without touching the state, and returns the step that applies it.
 */
internal class SavedPart(
    val section: String,
    val id: String = "",
    val read: () -> Any,
    val decode: (Any?) -> () -> Unit,
)

/**
 * Everything private that is saved. The names of sections and fields are the saved format: add
 * new ones freely, but changing one makes what was saved before unreadable.
 */
internal fun privateParts(app: AppState): List<SavedPart> {
    val people = app.people
    val sounds = app.sounds
    val places = app.places
    val settings = app.settings
    return listOf(
        SavedPart(
            "places",
            read = { mapOf("here" to places.hereId, "list" to places.places.map(::encodePlace)) },
            decode = { tree ->
                val saved = tree.obj()
                val here = saved["here"]?.text()
                val list = saved["list"].list().map(::decodePlace)
                ; {
                    places.places.replaceWith(list)
                    places.hereId = here
                }
            },
        ),
        mapPart("contactRegions", places.contactRegion, { it }, { it.text() }),
        SavedPart(
            "portraits",
            read = { app.portraits.custom.map(::encodePortrait) },
            decode = { tree ->
                val cards = tree.list().map(::decodePortrait)
                ; { app.portraits.restore(cards) }
            },
        ),
        mapPart("personSounds", sounds.people, ::encodeSound, ::decodeSound),
        listPart("melodies", sounds.customPatterns, ::encodeMelody, ::decodeMelody),
        mapPart("favorites", people.favorites, { it }, { it.flag() }),
        mapPart("contactNotes", people.notes, { it }, { it.text() }),
        mapPart("sims", people.sims, { it }, { it.int() }),
        mapPart("deletedHistory", people.deletedHistory, { it }, { it.flag() }),
        listPart("deletedMessages", people.deletedMessages, { it }, { it.text() }),
        mapPart("looseNotes", app.calls.looseNotes, { it }, { it.text() }),
        listPart("blockingRules", settings.rules, ::encodeRule, ::decodeRule),
        listPart("blockedNumbers", settings.blocked, { it }, { it.text() }),
        listPart("recordSelected", settings.recordSelected, { it }, { it.text() }),
    ) + app.calls.calls.map { callPart(app, it.id) }
}

private fun callPart(app: AppState, id: String): SavedPart {
    // The record as the app ships it, taken before anything saved takes its place.
    val shipped = app.calls.byId(id)
    return SavedPart(
        "call",
        id,
        read = { encodeCall(app.calls.byId(id)) },
        decode = { tree ->
            require(tree.obj()["id"].text() == id)
            val build = decodeCall(tree, shipped)
            ; { app.calls.restore(build()) }
        },
    )
}

private fun <V : Any> mapPart(
    section: String,
    map: SnapshotStateMap<String, V>,
    encode: (V) -> Any,
    decode: (Any?) -> V,
) = SavedPart(
    section,
    read = { map.toMap().mapValues { encode(it.value) } },
    decode = { tree ->
        val values = tree.obj().entries.associate { it.key.text() to decode(it.value) }
        ; {
            map.clear()
            map.putAll(values)
        }
    },
)

private fun <V : Any> listPart(section: String, list: SnapshotStateList<V>, encode: (V) -> Any, decode: (Any?) -> V) =
    SavedPart(
        section,
        read = { list.toList().map(encode) },
        decode = { tree ->
            val values = tree.list().map(decode)
            ; { list.replaceWith(values) }
        },
    )

private fun <T> SnapshotStateList<T>.replaceWith(values: List<T>) {
    clear()
    addAll(values)
}

// Reading a tree. A wrong or missing value throws, which marks the saved item as unreadable.

internal fun Any?.obj(): Map<*, *> = this as Map<*, *>
internal fun Any?.list(): List<*> = this as List<*>
internal fun Any?.text(): String = this as String
internal fun Any?.int(): Int = (this as Number).toInt()
internal fun Any?.long(): Long = (this as Number).toLong()
internal fun Any?.flag(): Boolean = this as Boolean
internal inline fun <reified E : Enum<E>> Any?.choice(): E = enumValueOf<E>(text())

private fun encodePlace(place: Place) = mapOf(
    "id" to place.id,
    "name" to place.name,
    "kind" to place.kind,
    "region" to place.regionCode,
    "radius" to place.radiusMeters,
    "noRecord" to place.noRecord,
    "tag" to place.tag,
)

private fun decodePlace(tree: Any?): Place {
    val saved = tree.obj()
    return Place(
        id = saved["id"].text(),
        name = saved["name"].text(),
        kind = saved["kind"].text(),
        regionCode = saved["region"].text(),
        radiusMeters = saved["radius"].int(),
        noRecord = saved["noRecord"].flag(),
        tag = saved["tag"].text(),
    )
}

private fun encodePortrait(card: PortraitCard) = mapOf(
    "name" to card.name,
    "type" to card.type.name,
    "layout" to card.layout.name,
    "seed" to card.seed,
    "preset" to card.preset.name,
    "letterStyle" to card.letterStyle,
    "nameAtBottom" to card.nameAtBottom,
    "matchColors" to card.matchColors,
    "keepDuringCall" to card.keepDuringCall,
    "fullScreen" to card.fullScreen,
    "useAsContactPicture" to card.useAsContactPicture,
)

private fun decodePortrait(tree: Any?): PortraitCard {
    val saved = tree.obj()
    return PortraitCard(
        name = saved["name"].text(),
        type = saved["type"].choice<PortraitType>(),
        layout = saved["layout"].choice<TypeLayout>(),
        seed = saved["seed"].long(),
        preset = saved["preset"].choice<PresetArt>(),
        letterStyle = saved["letterStyle"].int(),
        nameAtBottom = saved["nameAtBottom"].flag(),
        matchColors = saved["matchColors"].flag(),
        keepDuringCall = saved["keepDuringCall"].flag(),
        fullScreen = saved["fullScreen"].flag(),
        useAsContactPicture = saved["useAsContactPicture"]?.flag() ?: false,
    )
}

private fun encodeSound(sound: PersonSound) =
    mapOf("mode" to sound.mode?.name, "tone" to sound.toneId, "pattern" to sound.patternId)

private fun decodeSound(tree: Any?): PersonSound {
    val saved = tree.obj()
    return PersonSound(
        mode = saved["mode"]?.choice<RingMode>(),
        toneId = saved["tone"]?.text(),
        patternId = saved["pattern"]?.text(),
    )
}

private fun encodeMelody(melody: VibrationPattern) = mapOf(
    "id" to melody.id,
    "name" to melody.name,
    "stepMillis" to melody.stepMillis,
    "steps" to melody.steps.toList(),
)

private fun decodeMelody(tree: Any?): VibrationPattern {
    val saved = tree.obj()
    val millis = saved["stepMillis"].int()
    val steps = saved["steps"].list().map { it.int() }
    require(millis > 0 && steps.all { it in 0..3 })
    return VibrationPattern(saved["id"].text(), saved["name"].text(), millis, steps)
}

private fun encodeRule(rule: CallRule) = mapOf(
    "id" to rule.id,
    "match" to rule.match.name,
    "value" to rule.value,
    "time" to rule.time.name,
    "action" to rule.action.name,
)

private fun decodeRule(tree: Any?): CallRule {
    val saved = tree.obj()
    val match = saved["match"].choice<RuleMatch>()
    val value = saved["value"].text()
    return CallRule(
        id = saved["id"].int(),
        match = match,
        // Earlier versions saved a country's English name where the code belongs.
        value = if (match == RuleMatch.Country) countryCode(value) else value,
        time = saved["time"].choice<RuleTime>(),
        action = saved["action"].choice<RuleAction>(),
    )
}

private fun countryCode(saved: String) =
    Regions.all.firstOrNull { it.name.equals(saved, ignoreCase = true) }?.code ?: saved

private fun encodeTime(time: SampleTime): Map<String, Any> {
    val day = when (val day = time.day) {
        is SampleDay.Ago -> "ago" to day.days
        is SampleDay.Last -> "weekday" to day.weekday.name
        is SampleDay.On -> "date" to day.date.toString()
    }
    return mapOf(day, "clock" to time.clock.toString())
}

private fun decodeTime(tree: Any?): SampleTime {
    val saved = tree.obj()
    val day = when {
        "ago" in saved -> SampleDay.Ago(saved["ago"].int())
        "weekday" in saved -> SampleDay.Last(saved["weekday"].choice<DayOfWeek>())
        else -> SampleDay.On(LocalDate.parse(saved["date"].text()))
    }
    return SampleTime(day, LocalTime.parse(saved["clock"].text()))
}

private fun encodeConsent(record: ConsentRecord) = mapOf(
    "at" to record.at.toMillis(),
    // Absent where there was no notice.
    "occasion" to (record as? ConsentRecord.NoticeGiven)?.occasion?.name.orEmpty(),
)

private fun decodeConsent(tree: Any?): ConsentRecord {
    val saved = tree.obj()
    val at = Duration.ofMillis(saved["at"].long())
    val occasion = saved["occasion"].text()
    return if (occasion.isEmpty()) {
        ConsentRecord.NoNotice(at)
    } else {
        ConsentRecord.NoticeGiven(at, NoticeOccasion.valueOf(occasion))
    }
}

/** A whole call record, with its own copy of the name, number, time and length. */
private fun encodeCall(call: CallRecord) = mapOf(
    "id" to call.id,
    "name" to call.name,
    "number" to call.number,
    "startedAt" to encodeTime(call.startedAt),
    "seconds" to call.seconds,
    "place" to call.placeId,
    "lines" to call.lines.map { mapOf("at" to it.atSeconds, "me" to it.fromMe, "text" to it.text) },
    "originalSummary" to call.originalSummary.toList(),
    // ArrayList copies: toList() on a state list returns its internal list type.
    "summary" to ArrayList(call.summary),
    "steps" to call.steps.map { mapOf("text" to it.text, "done" to it.done) },
    "note" to call.note,
    "timedNotes" to call.timedNotes.map { mapOf("at" to it.atSeconds, "text" to it.text) },
    "highlights" to ArrayList(call.highlights),
    // Line index to corrected wording.
    "fixes" to call.fixes.toMap().mapKeys { it.key.toString() },
    // An empty list where the call was not recorded.
    "consentRecord" to listOfNotNull(call.consent?.let(::encodeConsent)),
    "tags" to ArrayList(call.tags),
)

/**
 * Reads a saved record and returns the step that builds it. Earlier versions saved the time and
 * the consent as English display text under other names; those are not read, and the [shipped]
 * record's values stand in, which no screen of those versions could change.
 */
private fun decodeCall(tree: Any?, shipped: CallRecord): () -> CallRecord {
    val saved = tree.obj()
    val id = saved["id"].text()
    val name = saved["name"].text()
    val number = saved["number"].text()
    val startedAt = saved["startedAt"]?.let(::decodeTime) ?: shipped.startedAt
    val seconds = saved["seconds"].int()
    val placeId = saved["place"]?.text()
    val lines = saved["lines"].list().map {
        val line = it.obj()
        TranscriptLine(line["at"].int(), line["me"].flag(), line["text"].text())
    }
    val originalSummary = saved["originalSummary"].list().map { it.text() }
    // Blank points and steps are rows that were being typed when the app closed.
    val summary = saved["summary"].list().map { it.text() }.filter { it.isNotBlank() }
    val steps = saved["steps"].list().map {
        val step = it.obj()
        NextStep(step["text"].text(), step["done"].flag())
    }.filter { it.text.isNotBlank() }
    val note = saved["note"].text()
    val timedNotes = saved["timedNotes"].list().map {
        val timed = it.obj()
        TimedNote(timed["at"].int(), timed["text"].text())
    }
    val highlights = saved["highlights"].list().map { it.int() }
    val fixes = saved["fixes"].obj().entries.associate { it.key.text().toInt() to it.value.text() }
    require(highlights.all { it in lines.indices } && fixes.keys.all { it in lines.indices })
    val consent = if ("consentRecord" in saved) {
        saved["consentRecord"].list().map(::decodeConsent).singleOrNull()
    } else {
        shipped.consent
    }
    val tags = saved["tags"].list().map { it.text() }

    return {
        CallRecord(
            id = id,
            name = name,
            startedAt = startedAt,
            seconds = seconds,
            summary = summary,
            steps = emptyList(),
            lines = lines,
            placeId = placeId,
            consent = consent,
            tags = tags,
            number = number,
            originalSummary = originalSummary,
        ).also { record ->
            record.steps.addAll(steps)
            record.note = note
            record.timedNotes.addAll(timedNotes)
            record.highlights.addAll(highlights)
            record.fixes.putAll(fixes)
        }
    }
}
