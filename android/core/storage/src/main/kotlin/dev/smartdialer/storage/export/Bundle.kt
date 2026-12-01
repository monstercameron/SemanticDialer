package dev.smartdialer.storage.export

import dev.smartdialer.domain.data.isSampleId
import dev.smartdialer.domain.export.ContactIdentity
import dev.smartdialer.domain.export.DamagedExportException
import dev.smartdialer.domain.export.ExportCategory
import dev.smartdialer.domain.export.ExportOptions
import dev.smartdialer.domain.export.HistoryCall
import dev.smartdialer.domain.export.MediaKind
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.ConsentRecord
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.PersonPrefs
import dev.smartdialer.model.Place
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.SavedCall
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.Tone
import dev.smartdialer.model.VibrationPattern
import dev.smartdialer.storage.db.Fields
import dev.smartdialer.storage.db.SavedConsent
import dev.smartdialer.storage.db.SavedLine
import dev.smartdialer.storage.db.SavedMessage
import dev.smartdialer.storage.db.SavedRecording
import dev.smartdialer.storage.db.SettingStore
import dev.smartdialer.storage.db.blockingLayout
import dev.smartdialer.storage.db.child
import dev.smartdialer.storage.db.consentLayout
import dev.smartdialer.storage.db.lineLayout
import dev.smartdialer.storage.db.messageLayout
import dev.smartdialer.storage.db.notesLayout
import dev.smartdialer.storage.db.patternLayout
import dev.smartdialer.storage.db.placeLayout
import dev.smartdialer.storage.db.portraitLayout
import dev.smartdialer.storage.db.prefsLayout
import dev.smartdialer.storage.db.recordingLayout
import dev.smartdialer.storage.db.text
import dev.smartdialer.storage.db.toneLayout

/** One group of settings with the value it is to have. */
internal class SettingValue<T : Any>(val store: SettingStore<T>, val value: T) {
    val name: String get() = store.name

    fun fields(): Fields = store.write(value)

    fun changed(change: (T) -> T) = SettingValue(store, change(value))

    fun save() = store.put(value)
}

private fun <T : Any> SettingStore<T>.parsed(fields: Fields) = SettingValue(this, read(fields))

/** The names of the record types, as written in the file. */
internal object RecordType {
    const val SETTING = "setting"
    const val CONSENT = "consent"
    const val NOTES = "notes"
    const val LINE = "line"
    const val RECORDING = "recording"
    const val MESSAGE = "message"
    const val PERSON = "person"
    const val PORTRAIT = "portrait"
    const val PLACE = "place"
    const val BLOCKING = "blocking"
    const val TONE = "tone"
    const val PATTERN = "pattern"

    /** Since version 2. */
    const val CONTACT = "contact"

    /** Since version 2. */
    const val CALL = "call"
}

/** Everything one export carries, except the content of its files. */
internal data class Bundle(
    val settings: List<SettingValue<*>> = emptyList(),
    val consents: List<SavedConsent> = emptyList(),
    val notes: List<CallNotes> = emptyList(),
    val lines: List<SavedLine> = emptyList(),
    val recordings: List<SavedRecording> = emptyList(),
    val messages: List<SavedMessage> = emptyList(),
    val prefs: List<PersonPrefs> = emptyList(),
    val portraits: List<Portrait> = emptyList(),
    /** In the order the user added them. */
    val places: List<Place> = emptyList(),
    /** One at most. */
    val blocking: List<BlockingConfig> = emptyList(),
    val tones: List<Tone> = emptyList(),
    val patterns: List<VibrationPattern> = emptyList(),
    /** The names and numbers of the contacts this names. Nothing of a contact is saved from it. */
    val identities: List<ContactIdentity> = emptyList(),
    /** Android's call history. */
    val calls: List<HistoryCall> = emptyList(),
) {
    private val itemCount: Int
        get() = listOf(
            settings, consents, notes, lines, recordings, messages,
            prefs, portraits, places, blocking, tones, patterns, identities, calls,
        ).sumOf { it.size }

    /** Each item as its record type and fields, in the order they are written. */
    fun records(): Sequence<Pair<String, Fields>> = sequence {
        settings.forEach { yield(RecordType.SETTING to mapOf("name" to it.name, "value" to it.fields())) }
        consents.forEach { yield(RecordType.CONSENT to consentLayout.write(it)) }
        notes.forEach { yield(RecordType.NOTES to notesLayout.write(it)) }
        lines.forEach { yield(RecordType.LINE to lineLayout.write(it)) }
        recordings.forEach { yield(RecordType.RECORDING to recordingLayout.write(it)) }
        messages.forEach { yield(RecordType.MESSAGE to messageLayout.write(it)) }
        prefs.forEach { yield(RecordType.PERSON to prefsLayout.write(it)) }
        portraits.forEach { yield(RecordType.PORTRAIT to portraitLayout.write(it)) }
        places.forEach { yield(RecordType.PLACE to placeLayout.write(it)) }
        blocking.forEach { yield(RecordType.BLOCKING to blockingLayout.write(it)) }
        tones.forEach { yield(RecordType.TONE to toneLayout.write(it)) }
        patterns.forEach { yield(RecordType.PATTERN to patternLayout.write(it)) }
        identities.forEach { yield(RecordType.CONTACT to identityLayout.write(it)) }
        calls.forEach { yield(RecordType.CALL to historyLayout.write(it)) }
    }

    fun counts(): Map<ExportCategory, Int> = mapOf(
        ExportCategory.Settings to settings.size,
        ExportCategory.PersonChoices to prefs.size,
        ExportCategory.Portraits to portraits.size,
        ExportCategory.Ringtones to tones.size,
        ExportCategory.Vibrations to patterns.size,
        ExportCategory.Places to places.size,
        ExportCategory.BlockingRules to blocking.sumOf { it.rules.size + it.blockedNumbers.size },
        ExportCategory.CallNotes to notes.size,
        ExportCategory.TranscriptLines to lines.size,
        ExportCategory.Recordings to recordings.size,
        ExportCategory.Messages to messages.size,
        ExportCategory.CallHistory to calls.size,
    ).filterValues { it > 0 }

    /**
     * This with every file name put through [map]. Where it answers null the file is missing: a
     * recording, a ringtone and a portrait that shows the file are left out, and anything else
     * goes on without it.
     */
    fun mapFiles(map: (FileRef, MediaKind) -> FileRef?): Bundle {
        fun greeting(greeting: Greeting): Greeting {
            val old = greeting.recording ?: return greeting
            val new = map(old, MediaKind.Greeting)
            return greeting.copy(recording = new, recordingLength = greeting.recordingLength.takeIf { new != null })
        }
        return copy(
            settings = settings.map { setting ->
                setting.changedIfTakeMessage {
                    it.copy(greeting = greeting(it.greeting), contactsGreeting = greeting(it.contactsGreeting))
                }
            },
            recordings = recordings.mapNotNull { recording ->
                map(recording.audio, MediaKind.Recording)?.let { recording.copy(audio = it) }
            },
            messages = messages.map { saved ->
                val audio = saved.message.audio?.let { map(it, MediaKind.Message) }
                saved.copy(message = saved.message.copy(audio = audio))
            },
            portraits = portraits.mapNotNull { portrait ->
                val media = portrait.media ?: return@mapNotNull portrait
                val file = map(media.file, MediaKind.Portrait)
                when {
                    file != null -> portrait.copy(media = media.copy(file = file))
                    portrait.type.usesFile -> null
                    else -> portrait.copy(media = null)
                }
            },
            tones = tones.mapNotNull { tone ->
                tone.file?.let { map(it, MediaKind.Ringtone) }?.let { tone.copy(file = it) }
            },
        )
    }

    /** Every file named, with what it is for. */
    fun files(): List<Pair<FileRef, MediaKind>> {
        val found = mutableListOf<Pair<FileRef, MediaKind>>()
        mapFiles { file, kind -> file.also { found.add(it to kind) } }
        return found
    }

    /** This without anything that carries the id of sample data. */
    fun withoutSamples(): Bundle = Bundle(
        settings = settings.filter { real(settingIds(it.value)) },
        consents = consents.filter { real(listOf(it.id, it.call.value)) },
        notes = notes.filter { note ->
            real(
                listOf(note.id.value) + callIds(note.call) + note.nextSteps.map { it.id.value } +
                    note.timedNotes.map { it.id.value } + note.highlights.map { it.value },
            )
        },
        lines = lines.filter { real(listOf(it.call.value, it.line.id.value)) },
        recordings = recordings.filter {
            real(listOf(it.id.value, it.call.value, it.audio.value, it.consentId) + callIds(it.saved))
        },
        messages = messages.filter {
            val message = it.message
            real(
                listOf(message.id.value, message.call?.value, message.audio?.value, it.consentId) +
                    (message.party as? Party.Known)?.person?.value,
            )
        },
        prefs = prefs.filter {
            real(listOf(it.person.value, it.sim?.value, it.sound.tone?.value, it.sound.pattern?.value))
        },
        portraits = portraits.filter { real(listOf(it.person.value, it.media?.file?.value)) },
        places = places.filter { real(listOf(it.id.value)) },
        blocking = blocking.filter { config -> real(config.rules.map { it.id.value }) },
        tones = tones.filter { real(listOf(it.id.value, it.file?.value)) },
        patterns = patterns.filter { real(listOf(it.id.value)) },
        identities = identities.filter { real(listOf(it.person.value)) },
        // Android's own history holds nothing of the sample data.
        calls = calls,
    )

    /**
     * What goes into a file made with [options], and how many items are left out because the record
     * of why their words or audio could be saved cannot be read.
     */
    fun sendable(options: ExportOptions): Pair<Bundle, Int> {
        val real = withoutSamples()
        val records = real.consents.associateBy { it.id }
        val spoken = real.consents.map { it.call }.toSet()
        val messages = real.messages.filter { allowed(it, records) }
        val lines = if (options.includeTranscripts) real.lines else emptyList()
        val allowedLines = lines.filter { it.call in spoken }
        val recordings = if (options.includeRecordings) {
            real.recordings.filter { records[it.consentId]?.call == it.call }
        } else {
            emptyList()
        }
        val sent = messages.map {
            it.copy(
                message = it.message.copy(
                    audio = it.message.audio.takeIf { _ -> options.includeRecordings },
                    transcript = it.message.transcript.takeIf { _ -> options.includeTranscripts },
                ),
            )
        }
        val calls = real.notes.map { it.id }.toSet() + allowedLines.map { it.call } +
            recordings.map { it.call } + sent.mapNotNull { it.message.call }
        val kept = real.copy(
            consents = real.consents.filter { it.call in calls },
            lines = allowedLines,
            recordings = recordings,
            messages = sent,
        )
        val unexplained = if (options.includeRecordings) real.recordings.size - recordings.size else 0
        val refused = (lines.size - allowedLines.size) + (real.messages.size - messages.size) + unexplained
        return kept to refused
    }

    /** Throws [DamagedExportException] unless this, read from a file, holds together. */
    fun validate(options: ExportOptions, media: Map<String, MediaKind>) {
        fun check(holds: Boolean, what: String) {
            if (!holds) throw DamagedExportException(what)
        }

        fun <T> unique(items: List<T>, key: (T) -> Any) = check(items.map(key).toSet().size == items.size, "Twice.")

        check(withoutSamples().itemCount == itemCount, "Sample data.")
        unique(settings) { it.name }
        unique(consents) { it.id }
        unique(notes) { it.id }
        unique(lines) { it.call to it.line.id }
        unique(recordings) { it.id }
        unique(messages) { it.message.id }
        unique(prefs) { it.person }
        unique(portraits) { it.person }
        unique(places) { it.id }
        unique(tones) { it.id }
        unique(patterns) { it.id }
        unique(identities) { it.person }
        check(blocking.size <= 1, "Twice.")

        val records = consents.associateBy { it.id }
        val spoken = consents.map { it.call }.toSet()
        check(recordings.all { records[it.consentId]?.call == it.call }, "A recording without its consent record.")
        check(messages.all { allowed(it, records) }, "A message without its consent record.")
        check(lines.all { it.call in spoken }, "Words without a consent record.")
        if (!options.includeRecordings) {
            check(recordings.isEmpty() && messages.all { it.message.audio == null }, "Unannounced recordings.")
        }
        if (!options.includeTranscripts) {
            check(lines.isEmpty() && messages.all { it.message.transcript == null }, "Unannounced words.")
        }
        check(tones.all { it.file != null }, "A ringtone without a file.")

        val named = files()
        check(named.all { (file, kind) -> media[file.value] == kind }, "A file that is not there.")
        check(named.map { it.first.value }.toSet() == media.keys, "A file nothing names.")
        // Each of these removes its file when it goes, so no two may share one.
        val owned = recordings.map { it.audio } + messages.mapNotNull { it.message.audio } +
            tones.mapNotNull { it.file }
        unique(owned) { it }
    }

    private companion object {
        fun real(ids: List<String?>): Boolean = ids.none { it != null && isSampleId(it) }

        fun callIds(call: SavedCall): List<String?> =
            listOf((call.party as? Party.Known)?.person?.value, call.place?.place?.value)

        fun settingIds(value: Any): List<String?> = when (value) {
            is RingSettings -> listOf(value.tone.value, value.pattern.value)
            is ScreeningSettings -> listOf(value.voice?.value)
            is TakeMessageSettings -> listOf(value.greeting.recording?.value, value.contactsGreeting.recording?.value)
            is RecordingSettings -> value.selectedPeople.map { it.value }
            is PlaceSettings -> listOf(value.chosenPlace?.value)
            else -> emptyList()
        }

        /**
         * The rule storage keeps (RealStorage): a consent record named by a message is its call's,
         * and a message this app took has audio or words only with a record that a notice was given.
         */
        fun allowed(saved: SavedMessage, records: Map<String, SavedConsent>): Boolean {
            val message = saved.message
            val consent = saved.consentId?.let { records[it] }
            if (saved.consentId != null && (consent == null || consent.call != message.call)) return false
            val heard = message.audio != null || message.transcript != null
            return message.origin == MessageOrigin.CarrierVoicemail || !heard ||
                consent?.record is ConsentRecord.NoticeGiven
        }

        @Suppress("UNCHECKED_CAST")
        fun SettingValue<*>.changedIfTakeMessage(change: (TakeMessageSettings) -> TakeMessageSettings) =
            if (value is TakeMessageSettings) (this as SettingValue<TakeMessageSettings>).changed(change) else this
    }
}

@Suppress("UNCHECKED_CAST")
internal fun SettingValue<*>.changedIfRecording(change: (RecordingSettings) -> RecordingSettings): SettingValue<*> =
    if (value is RecordingSettings) (this as SettingValue<RecordingSettings>).changed(change) else this

/** Collects the records of a file. [stores] are the groups of settings this app has. */
internal class BundleBuilder(private val stores: List<SettingStore<*>>) {
    private val settings = mutableListOf<SettingValue<*>>()
    private val consents = mutableListOf<SavedConsent>()
    private val notes = mutableListOf<CallNotes>()
    private val lines = mutableListOf<SavedLine>()
    private val recordings = mutableListOf<SavedRecording>()
    private val messages = mutableListOf<SavedMessage>()
    private val prefs = mutableListOf<PersonPrefs>()
    private val portraits = mutableListOf<Portrait>()
    private val places = mutableListOf<Place>()
    private val blocking = mutableListOf<BlockingConfig>()
    private val tones = mutableListOf<Tone>()
    private val patterns = mutableListOf<VibrationPattern>()
    private val identities = mutableListOf<ContactIdentity>()
    private val calls = mutableListOf<HistoryCall>()

    /** Throws for a type this version does not have or fields that do not fit it. */
    fun add(type: String, fields: Fields) {
        when (type) {
            RecordType.SETTING -> {
                val name = fields.text("name")
                settings.add(stores.single { it.name == name }.parsed(fields.child("value")))
            }

            RecordType.CONSENT -> consents.add(consentLayout.read(fields))

            RecordType.NOTES -> notes.add(notesLayout.read(fields))

            RecordType.LINE -> lines.add(lineLayout.read(fields))

            RecordType.RECORDING -> recordings.add(recordingLayout.read(fields))

            RecordType.MESSAGE -> messages.add(messageLayout.read(fields))

            RecordType.PERSON -> prefs.add(prefsLayout.read(fields))

            RecordType.PORTRAIT -> portraits.add(portraitLayout.read(fields))

            RecordType.PLACE -> places.add(placeLayout.read(fields))

            RecordType.BLOCKING -> blocking.add(blockingLayout.read(fields))

            RecordType.TONE -> tones.add(toneLayout.read(fields))

            RecordType.PATTERN -> patterns.add(patternLayout.read(fields))

            RecordType.CONTACT -> identities.add(identityLayout.read(fields))

            RecordType.CALL -> calls.add(historyLayout.read(fields))

            else -> throw DamagedExportException("An unknown kind of record.")
        }
    }

    fun build() = Bundle(
        settings, consents, notes, lines, recordings, messages,
        prefs, portraits, places, blocking, tones, patterns, identities, calls,
    )
}
