/*
 * The repository contracts (ARCHITECTURE.md sections 3 and 4).
 *
 * For every repository here: a read is a Flow that gives the current value to each new collector
 * and again after a change. A write suspends, and a read started after it returns shows it. All
 * implementations are main-safe. Types are immutable, and a `limit` is the most items to return,
 * so a list grows by asking again with a larger one.
 *
 * Making recordings and recording consent records belongs to the recording package, not here.
 */
package dev.smartdialer.domain.data

import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.TakeMessageSettings
import kotlinx.coroutines.flow.StateFlow

/** Whether data is the user's own or invented to preview the app. The two never share a list. */
enum class DataOrigin { Real, Sample }

/** One small group of settings. */
interface SettingsStore<T : Any> {
    /** The settings now. */
    val value: StateFlow<T>

    /**
     * Saves what [change] makes of the current settings, without losing a change made at the same
     * time. [change] has no side effects, as it may run more than once. If it throws, nothing is
     * saved.
     */
    suspend fun update(change: (T) -> T)
}

/** Every group of settings, one store for each area. */
class SettingsStores(
    /** How the app looks. */
    val appearance: SettingsStore<AppearanceSettings>,
    /** How calls ring for everyone. */
    val ring: SettingsStore<RingSettings>,
    /** What movements and sensors do. */
    val gestures: SettingsStore<GestureSettings>,
    /** How the assistant screens calls. */
    val screening: SettingsStore<ScreeningSettings>,
    /** When a message is taken, and the greetings. */
    val takeMessage: SettingsStore<TakeMessageSettings>,
    /** The text replies for declining a call. */
    val replies: SettingsStore<ReplySettings>,
    /** Which calls are recorded and what follows. */
    val recording: SettingsStore<RecordingSettings>,
    /**
     * The choices for each outcome of the location rules. The defaults allow recording, so a store
     * that cannot read the saved choices must not show the defaults: it shows every choice as
     * "do not record".
     */
    val recordingRules: SettingsStore<RecordingRuleSettings>,
    /** Place tagging and the chosen place. */
    val places: SettingsStore<PlaceSettings>,
    /** Choices about the export file. */
    val backup: SettingsStore<BackupSettings>,
)

/**
 * All the data of one [origin]. A page receives exactly one bundle.
 *
 * A [DataOrigin.Real] bundle refuses every write that carries a sample id, whatever stores it is
 * built from, by throwing [SampleIdException] before anything is changed.
 */
class Repositories(
    val origin: DataOrigin,
    contacts: ContactRepository,
    callLog: CallLogRepository,
    notes: CallNotesRepository,
    transcripts: TranscriptRepository,
    recordings: RecordingRepository,
    messages: MessageRepository,
    personPrefs: PersonPrefsRepository,
    rules: RuleRepository,
    places: PlaceRepository,
    portraits: PortraitRepository,
    sounds: SoundRepository,
    settings: SettingsStores,
) {
    private val real = origin == DataOrigin.Real

    /** The people in the contacts. */
    val contacts: ContactRepository = if (real) RealContacts(contacts) else contacts

    /** The call history. */
    val callLog: CallLogRepository = if (real) RealCallLog(callLog) else callLog

    /** What is written about calls. */
    val notes: CallNotesRepository = if (real) RealNotes(notes) else notes

    /** The words of recorded calls. */
    val transcripts: TranscriptRepository = if (real) RealTranscripts(transcripts) else transcripts

    /** What is known about recordings. */
    val recordings: RecordingRepository = if (real) RealRecordings(recordings) else recordings

    /** Voice messages. */
    val messages: MessageRepository = if (real) RealMessages(messages) else messages

    /** Each person's note, SIM, region and sound. */
    val personPrefs: PersonPrefsRepository = if (real) RealPersonPrefs(personPrefs) else personPrefs

    /** Blocking rules and number lists. */
    val rules: RuleRepository = if (real) RealRules(rules) else rules

    /** Saved places. */
    val places: PlaceRepository = if (real) RealPlaces(places) else places

    /** Caller portraits. */
    val portraits: PortraitRepository = if (real) RealPortraits(portraits) else portraits

    /** Tones and vibration patterns. */
    val sounds: SoundRepository = if (real) RealSounds(sounds) else sounds

    /** The app's settings. */
    val settings: SettingsStores = if (real) realSettings(settings) else settings
}
