package dev.smartdialer.storage.db

import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.CallRule
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.ConsentRule
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Framing
import dev.smartdialer.model.GeoPoint
import dev.smartdialer.model.LetterStyle
import dev.smartdialer.model.LineId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.NoteId
import dev.smartdialer.model.NoticeOccasion
import dev.smartdialer.model.NumberList
import dev.smartdialer.model.NumberListKind
import dev.smartdialer.model.Party
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.PersonScreening
import dev.smartdialer.model.PersonSound
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceKind
import dev.smartdialer.model.PlaceTag
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitMedia
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RuleAction
import dev.smartdialer.model.RuleId
import dev.smartdialer.model.RuleMatch
import dev.smartdialer.model.RuleSchedule
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.ScreenShape
import dev.smartdialer.model.SimId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.StepId
import dev.smartdialer.model.TimeWindow
import dev.smartdialer.model.TimedNote
import dev.smartdialer.model.Tone
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.model.VoiceMessage
import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/*
 * How each item is laid out when saved. Reading is strict: a missing field, an unknown choice or a
 * value the model refuses throws, and the row counts as unreadable instead of becoming a default.
 * A field added later must be read with a default for rows written before it.
 */

/** One item's layout. */
internal class Layout<T>(val write: (T) -> Fields, val read: (Fields) -> T)

internal fun Fields.text(key: String): String = getValue(key) as String

internal fun Fields.textOrNull(key: String): String? = getValue(key) as String?

internal fun Fields.long(key: String): Long = getValue(key) as Long

internal fun Fields.int(key: String): Int = Math.toIntExact(long(key))

internal fun Fields.flag(key: String): Boolean = getValue(key) as Boolean

internal fun Fields.number(key: String): Double = getValue(key) as Double

internal fun Fields.list(key: String): List<Any?> = getValue(key) as List<*>

internal fun Fields.texts(key: String): List<String> = list(key).map { it as String }

@Suppress("UNCHECKED_CAST")
internal fun asFields(value: Any?): Fields = value as Fields

internal fun Fields.child(key: String): Fields = asFields(getValue(key))

internal fun <T> Fields.childOrNull(key: String, read: (Fields) -> T): T? = getValue(key)?.let { read(asFields(it)) }

internal fun <T> Fields.children(key: String, read: (Fields) -> T): List<T> = list(key).map { read(asFields(it)) }

internal inline fun <reified E : Enum<E>> Fields.choice(key: String): E = enumValueOf<E>(text(key))

internal inline fun <reified E : Enum<E>> Fields.choiceOrNull(key: String): E? =
    textOrNull(key)?.let { enumValueOf<E>(it) }

// ---- Time -------------------------------------------------------------------------------------

private fun time(value: Duration): List<Long> = listOf(value.seconds, value.nano.toLong())

private fun Fields.duration(key: String): Duration {
    val (seconds, nanos) = list(key).map { it as Long }
    return Duration.ofSeconds(seconds, nanos)
}

private fun moment(value: Instant): List<Long> = listOf(value.epochSecond, value.nano.toLong())

private fun Fields.instant(key: String): Instant {
    val (seconds, nanos) = list(key).map { it as Long }
    return Instant.ofEpochSecond(seconds, nanos)
}

// ---- Calls ------------------------------------------------------------------------------------

private fun writeParty(party: Party): Fields? = when (party) {
    is Party.Known -> mapOf("number" to party.number.raw, "person" to party.person?.value)
    Party.Hidden -> null
}

private fun Fields.party(key: String): Party = childOrNull(key) {
    Party.Known(PhoneNumber(it.text("number")), it.textOrNull("person")?.let(::PersonId))
} ?: Party.Hidden

internal fun writeSavedCall(call: SavedCall): Fields = mapOf(
    "party" to writeParty(call.party),
    "startedAt" to moment(call.startedAt),
    "duration" to time(call.duration),
    "name" to call.name,
    "place" to call.place?.let { mapOf("id" to it.place.value, "name" to it.name) },
)

internal fun readSavedCall(fields: Fields) = SavedCall(
    party = fields.party("party"),
    startedAt = fields.instant("startedAt"),
    duration = fields.duration("duration"),
    name = fields.textOrNull("name"),
    place = fields.childOrNull("place") { PlaceTag(PlaceId(it.text("id")), it.text("name")) },
)

// ---- Consent ----------------------------------------------------------------------------------

private fun writeSide(side: ConsentSide): Fields =
    mapOf("basis" to side.basis.name, "region" to side.region?.value, "rule" to side.rule.name)

private fun readSide(fields: Fields) = ConsentSide(
    fields.choice<ConsentBasis>("basis"),
    fields.textOrNull("region")?.let(::RegionCode),
    fields.choice<ConsentRule>("rule"),
)

internal fun writeConsent(record: ConsentRecord): Fields = mapOf(
    // No occasion means that there was no notice.
    "notice" to (record as? ConsentRecord.NoticeGiven)?.occasion?.name,
    "at" to time(record.at),
    "sides" to record.sides.map(::writeSide),
)

internal fun readConsent(fields: Fields): ConsentRecord {
    val at = fields.duration("at")
    val sides = fields.children("sides", ::readSide)
    val occasion = fields.choiceOrNull<NoticeOccasion>("notice")
    return if (occasion == null) {
        ConsentRecord.NoNotice(at, sides)
    } else {
        ConsentRecord.NoticeGiven(at, occasion, sides)
    }
}

/** A consent record as saved: the call it belongs to and an id of its own. */
internal data class SavedConsent(val id: String, val call: CallId, val record: ConsentRecord)

internal val consentLayout = Layout<SavedConsent>(
    { mapOf("id" to it.id, "call" to it.call.value, "record" to writeConsent(it.record)) },
    { SavedConsent(it.text("id"), CallId(it.text("call")), readConsent(it.child("record"))) },
)

// ---- Records ----------------------------------------------------------------------------------

private fun writeStep(step: NextStep): Fields = mapOf("id" to step.id.value, "text" to step.text, "done" to step.done)

private fun writeTimed(note: TimedNote): Fields =
    mapOf("id" to note.id.value, "at" to time(note.at), "text" to note.text)

/** Consent records are saved on their own, so notes are written and read without them. */
internal val notesLayout = Layout<CallNotes>(
    { notes ->
        mapOf(
            "id" to notes.id.value,
            "call" to writeSavedCall(notes.call),
            "summary" to notes.summary,
            "originalSummary" to notes.originalSummary,
            "nextSteps" to notes.nextSteps.map(::writeStep),
            "note" to notes.note,
            "timedNotes" to notes.timedNotes.map(::writeTimed),
            "highlights" to notes.highlights.map { it.value },
            "tags" to notes.tags,
        )
    },
    { fields ->
        CallNotes(
            id = CallId(fields.text("id")),
            call = readSavedCall(fields.child("call")),
            summary = fields.texts("summary"),
            originalSummary = fields.texts("originalSummary"),
            nextSteps = fields.children("nextSteps") {
                NextStep(StepId(it.text("id")), it.text("text"), it.flag("done"))
            },
            note = fields.text("note"),
            timedNotes = fields.children("timedNotes") {
                TimedNote(NoteId(it.text("id")), it.duration("at"), it.text("text"))
            },
            highlights = fields.texts("highlights").map(::LineId).toSet(),
            tags = fields.texts("tags"),
        )
    },
)

internal data class SavedLine(val call: CallId, val line: TranscriptLine)

internal val lineLayout = Layout<SavedLine>(
    { saved ->
        mapOf(
            "call" to saved.call.value,
            "id" to saved.line.id.value,
            "at" to time(saved.line.at),
            "speaker" to saved.line.speaker.name,
            "text" to saved.line.text,
            "correction" to saved.line.correction,
            "length" to saved.line.length?.let(::time),
            "sourceRecording" to saved.line.sourceRecording?.value,
        )
    },
    {
        SavedLine(
            CallId(it.text("call")),
            TranscriptLine(
                LineId(it.text("id")),
                it.duration("at"),
                it.choice<Speaker>("speaker"),
                it.text("text"),
                it.textOrNull("correction"),
                it["length"]?.let { _ -> it.duration("length") },
                (it["sourceRecording"] as String?)?.let(::RecordingId),
            ),
        )
    },
)

/** A recording as saved. Its consent record is another row, named here so it cannot be swapped. */
internal data class SavedRecording(
    val id: RecordingId,
    val call: CallId,
    val startedAt: Instant,
    val duration: Duration,
    val audio: FileRef,
    val complete: Boolean,
    val consentId: String,
    /** The recording's own copy of the call: its number, time and length. */
    val saved: SavedCall,
) {
    fun with(consent: ConsentRecord) = Recording(id, call, startedAt, duration, audio, consent, complete)
}

internal val recordingLayout = Layout<SavedRecording>(
    { recording ->
        mapOf(
            "id" to recording.id.value,
            "call" to recording.call.value,
            "startedAt" to moment(recording.startedAt),
            "duration" to time(recording.duration),
            "audio" to recording.audio.value,
            "complete" to recording.complete,
            "consent" to recording.consentId,
            "saved" to writeSavedCall(recording.saved),
        )
    },
    {
        SavedRecording(
            RecordingId(it.text("id")),
            CallId(it.text("call")),
            it.instant("startedAt"),
            it.duration("duration"),
            FileRef(it.text("audio")),
            it.flag("complete"),
            it.text("consent"),
            readSavedCall(it.child("saved")),
        )
    },
)

/** A message as saved. [message] carries no consent record; [consentId] names its row. */
internal data class SavedMessage(val message: VoiceMessage, val consentId: String?)

internal val messageLayout = Layout<SavedMessage>(
    { saved ->
        val message = saved.message
        mapOf(
            "id" to message.id.value,
            "party" to writeParty(message.party),
            "receivedAt" to moment(message.receivedAt),
            "duration" to time(message.duration),
            "origin" to message.origin.name,
            "unread" to message.unread,
            "transcript" to message.transcript,
            "audio" to message.audio?.value,
            "call" to message.call?.value,
            "consent" to saved.consentId,
        )
    },
    {
        SavedMessage(
            VoiceMessage(
                id = MessageId(it.text("id")),
                party = it.party("party"),
                receivedAt = it.instant("receivedAt"),
                duration = it.duration("duration"),
                origin = it.choice<MessageOrigin>("origin"),
                unread = it.flag("unread"),
                transcript = it.textOrNull("transcript"),
                audio = it.textOrNull("audio")?.let(::FileRef),
                call = it.textOrNull("call")?.let(::CallId),
            ),
            it.textOrNull("consent"),
        )
    },
)

// ---- People -----------------------------------------------------------------------------------

internal val prefsLayout = Layout<PersonPrefs>(
    { prefs ->
        mapOf(
            "person" to prefs.person.value,
            "note" to prefs.note,
            "sim" to prefs.sim?.value,
            "region" to prefs.region?.value,
            "mode" to prefs.sound.mode?.name,
            "tone" to prefs.sound.tone?.value,
            "pattern" to prefs.sound.pattern?.value,
            "ringThroughSilent" to prefs.sound.ringThroughSilent,
            "screening" to prefs.screening?.name,
            "speedDial" to prefs.speedDial.map { (key, number) -> mapOf("key" to key, "number" to number.raw) },
        )
    },
    {
        PersonPrefs(
            person = PersonId(it.text("person")),
            note = it.text("note"),
            sim = it.textOrNull("sim")?.let(::SimId),
            region = it.textOrNull("region")?.let(::RegionCode),
            sound = PersonSound(
                mode = it.choiceOrNull<RingMode>("mode"),
                tone = it.textOrNull("tone")?.let(::ToneId),
                pattern = it.textOrNull("pattern")?.let(::PatternId),
                ringThroughSilent = it.flag("ringThroughSilent"),
            ),
            // These two came later, so rows and files written before have neither.
            screening = (it["screening"] as String?)?.let { name -> enumValueOf<PersonScreening>(name) },
            speedDial = if (it["speedDial"] == null) {
                emptyMap()
            } else {
                it.children("speedDial") { dial -> dial.int("key") to PhoneNumber(dial.text("number")) }.toMap()
            },
        )
    },
)

private fun writeMedia(media: PortraitMedia): Fields = mapOf(
    "file" to media.file.value,
    "framing" to media.framing.map { (shape, framing) ->
        mapOf(
            "shape" to shape.name,
            "zoom" to framing.zoom.toDouble(),
            "x" to framing.offsetX.toDouble(),
            "y" to framing.offsetY.toDouble(),
        )
    },
    "videoStart" to time(media.videoStart),
    "useVideoSound" to media.useVideoSound,
    "showAll" to media.showAll,
    "fileName" to media.fileName,
)

private fun readMedia(fields: Fields) = PortraitMedia(
    file = FileRef(fields.text("file")),
    framing = fields.children("framing") {
        it.choice<ScreenShape>("shape") to
            Framing(it.number("zoom").toFloat(), it.number("x").toFloat(), it.number("y").toFloat())
    }.toMap(),
    videoStart = fields.duration("videoStart"),
    useVideoSound = fields.flag("useVideoSound"),
    // These two came later, so rows and files written before have neither.
    showAll = fields["showAll"] as Boolean? ?: false,
    fileName = fields["fileName"] as String?,
)

internal val portraitLayout = Layout<Portrait>(
    { portrait ->
        mapOf(
            "person" to portrait.person.value,
            "type" to portrait.type.name,
            "layout" to portrait.layout.name,
            "seedColor" to portrait.seedColor,
            "preset" to portrait.preset.name,
            "media" to portrait.media?.let(::writeMedia),
            "letterStyle" to portrait.letterStyle.name,
            "nameAtBottom" to portrait.nameAtBottom,
            "matchColors" to portrait.matchColors,
            "keepDuringCall" to portrait.keepDuringCall,
            "fullScreen" to portrait.fullScreen,
            "useAsContactPicture" to portrait.useAsContactPicture,
        )
    },
    {
        Portrait(
            person = PersonId(it.text("person")),
            type = it.choice<PortraitType>("type"),
            layout = it.choice<TypeLayout>("layout"),
            seedColor = it.long("seedColor"),
            preset = it.choice<PresetArt>("preset"),
            media = it.childOrNull("media", ::readMedia),
            letterStyle = it.choice<LetterStyle>("letterStyle"),
            nameAtBottom = it.flag("nameAtBottom"),
            matchColors = it.flag("matchColors"),
            keepDuringCall = it.flag("keepDuringCall"),
            fullScreen = it.flag("fullScreen"),
            useAsContactPicture = "useAsContactPicture" in it && it.flag("useAsContactPicture"),
        )
    },
)

// ---- Places and rules -------------------------------------------------------------------------

internal val placeLayout = Layout<Place>(
    { place ->
        mapOf(
            "id" to place.id.value,
            "name" to place.name,
            "kind" to place.kind.name,
            "region" to place.region?.value,
            "center" to place.center?.let { listOf(it.latitude, it.longitude) },
            "radius" to place.radiusMeters,
            "neverRecord" to place.neverRecord,
            "tag" to place.tag,
        )
    },
    { fields ->
        Place(
            id = PlaceId(fields.text("id")),
            name = fields.text("name"),
            kind = fields.choice<PlaceKind>("kind"),
            region = fields.textOrNull("region")?.let(::RegionCode),
            center = if (fields.getValue("center") == null) {
                null
            } else {
                val (latitude, longitude) = fields.list("center").map { it as Double }
                GeoPoint(latitude, longitude)
            },
            radiusMeters = fields.int("radius"),
            neverRecord = fields.flag("neverRecord"),
            tag = fields.text("tag"),
        )
    },
)

private fun writeMatch(match: RuleMatch): Fields = when (match) {
    is RuleMatch.Prefix -> mapOf("type" to "prefix", "prefix" to match.prefix)
    is RuleMatch.Pattern -> mapOf("type" to "pattern", "pattern" to match.pattern)
    is RuleMatch.Country -> mapOf("type" to "country", "country" to match.country.value)
    RuleMatch.NotInContacts -> mapOf("type" to "notInContacts")
    is RuleMatch.Repeat -> mapOf("type" to "repeat", "within" to time(match.within))
}

private fun readMatch(fields: Fields): RuleMatch = when (fields.text("type")) {
    "prefix" -> RuleMatch.Prefix(fields.text("prefix"))
    "pattern" -> RuleMatch.Pattern(fields.text("pattern"))
    "country" -> RuleMatch.Country(RegionCode(fields.text("country")))
    "notInContacts" -> RuleMatch.NotInContacts
    "repeat" -> RuleMatch.Repeat(fields.duration("within"))
    else -> error("Unknown rule.")
}

private fun writeSchedule(schedule: RuleSchedule): Fields = when (schedule) {
    RuleSchedule.Always -> mapOf("type" to "always")

    RuleSchedule.Nights -> mapOf("type" to "nights")

    RuleSchedule.WorkHours -> mapOf("type" to "workHours")

    is RuleSchedule.Custom -> mapOf(
        "type" to "custom",
        "start" to schedule.window.start.toNanoOfDay(),
        "end" to schedule.window.end.toNanoOfDay(),
    )
}

private fun readSchedule(fields: Fields): RuleSchedule = when (fields.text("type")) {
    "always" -> RuleSchedule.Always

    "nights" -> RuleSchedule.Nights

    "workHours" -> RuleSchedule.WorkHours

    "custom" -> RuleSchedule.Custom(
        TimeWindow(LocalTime.ofNanoOfDay(fields.long("start")), LocalTime.ofNanoOfDay(fields.long("end"))),
    )

    else -> error("Unknown schedule.")
}

internal val blockingLayout = Layout<BlockingConfig>(
    { config ->
        mapOf(
            "rules" to config.rules.map {
                mapOf(
                    "id" to it.id.value,
                    "match" to writeMatch(it.match),
                    "action" to it.action.name,
                    "schedule" to writeSchedule(it.schedule),
                )
            },
            "blockedNumbers" to config.blockedNumbers.map { it.raw },
            "blockHidden" to config.blockHidden,
            "warnSpam" to config.warnSpam,
            "blockSpam" to config.blockSpam,
        )
    },
    { fields ->
        BlockingConfig(
            rules = fields.children("rules") {
                CallRule(
                    RuleId(it.text("id")),
                    readMatch(it.child("match")),
                    it.choice<RuleAction>("action"),
                    readSchedule(it.child("schedule")),
                )
            },
            blockedNumbers = fields.texts("blockedNumbers").map(::PhoneNumber),
            blockHidden = fields.flag("blockHidden"),
            warnSpam = fields.flag("warnSpam"),
            blockSpam = fields.flag("blockSpam"),
        )
    },
)

internal val numberListLayout = Layout<NumberList>(
    {
        mapOf(
            "kind" to it.kind.name,
            "sourceName" to it.sourceName,
            "importedAt" to moment(it.importedAt),
            "entries" to it.entries,
            "rejected" to it.rejected,
        )
    },
    {
        NumberList(
            it.choice<NumberListKind>("kind"),
            it.text("sourceName"),
            it.instant("importedAt"),
            it.int("entries"),
            it.int("rejected"),
        )
    },
)

internal data class SavedEntry(val kind: NumberListKind, val number: String, val name: String?)

internal val numberEntryLayout = Layout<SavedEntry>(
    { mapOf("kind" to it.kind.name, "number" to it.number, "name" to it.name) },
    { SavedEntry(it.choice<NumberListKind>("kind"), it.text("number"), it.textOrNull("name")) },
)

// ---- Sounds and files -------------------------------------------------------------------------

internal val toneLayout = Layout<Tone>(
    { mapOf("id" to it.id.value, "name" to it.name, "file" to it.file?.value, "startAt" to time(it.startAt)) },
    {
        Tone(
            ToneId(it.text("id")),
            it.text("name"),
            // Only the user's own tones are saved, and each has a file.
            FileRef(it.text("file")),
            it.duration("startAt"),
        )
    },
)

internal val patternLayout = Layout<VibrationPattern>(
    { mapOf("id" to it.id.value, "name" to it.name, "step" to time(it.step), "steps" to it.steps) },
    { fields ->
        VibrationPattern(
            PatternId(fields.text("id")),
            fields.text("name"),
            fields.duration("step"),
            fields.list("steps").map { Math.toIntExact(it as Long) },
        )
    },
)

internal val fileLayout = Layout<FileRef>({ mapOf("file" to it.value) }, { FileRef(it.text("file")) })
