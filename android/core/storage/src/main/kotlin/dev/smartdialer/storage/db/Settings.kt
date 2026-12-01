package dev.smartdialer.storage.db

import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.FileRef
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.InCallLayout
import dev.smartdialer.model.PatternId
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PlaceId
import dev.smartdialer.model.PlaceSettings
import dev.smartdialer.model.RecordingRuleSettings
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.Retention
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.RingSettings
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SeedColor
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.ThemeMode
import dev.smartdialer.model.ToneId
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Duration

/**
 * One group of settings, saved as one item.
 *
 * @param default shown when nothing was ever saved
 * @param fallback shown when something was saved and cannot be read; never looser than [default]
 * @param sealed false only for settings that hold no typed words and nothing about anyone
 *     (DECISIONS.md)
 * @param area set for settings that are not written over while unreadable
 */
internal class SettingStore<T : Any>(
    private val core: Core,
    val name: String,
    private val layout: Layout<T>,
    private val default: T,
    private val fallback: T = default,
    sealed: Boolean = false,
    private val area: GuardedArea? = null,
) : SettingsStore<T> {
    private val item = name.toByteArray()
    private val where = mapOf<String, Any?>("item" to item)
    private val table = Table(core, Tables.SETTING, layout, { item }, sealed)
    private val state = MutableStateFlow(default)

    override val value: StateFlow<T> = state.asStateFlow()

    /** True while a guarded choice cannot be read and the user has not acknowledged it. */
    fun locked(): Boolean = area != null && table.unaccepted(where).isNotEmpty()

    /** The settings as saved now. Call inside a transaction. */
    fun load(): T {
        if (locked()) return fallback
        return table.find(item)
            ?: if (core.db.select(Tables.SETTING, where, limit = 1).isEmpty()) default else fallback
    }

    fun refresh() {
        state.value = core.db.transaction { load() }
    }

    override suspend fun update(change: (T) -> T) = core.write {
        if (locked()) throw UnreadableChoicesException(checkNotNull(area))
        table.put(change(load()))
        Unit
    }

    /** Inside a write: makes a change that follows from another, unless the settings are locked. */
    fun changeIfReadable(change: (T) -> T) {
        if (locked()) return
        val now = load()
        val next = change(now)
        if (next != now) table.put(next)
    }

    /** Inside a write: lets go of what cannot be read and saves [fallback] in its place. */
    fun acknowledge() {
        if (!locked()) return
        table.accept(where)
        if (table.find(item) == null) table.put(fallback)
    }

    // For export and import. All but write and read belong inside a transaction.

    /** Whether anything was ever saved, readable or not. */
    fun everSaved(): Boolean = core.db.select(Tables.SETTING, where, limit = 1).isNotEmpty()

    /** The saved settings, or null when none were saved or they cannot be read. */
    fun readable(): T? = table.find(item)

    fun write(value: T): Fields = layout.write(value)

    /** Throws when [fields] do not fit these settings. */
    fun read(fields: Fields): T = layout.read(fields)

    fun put(value: T) {
        table.put(value)
    }

    /** As if never saved, except that rows which cannot be read are kept, out of use. */
    fun reset() {
        table.clear(where)
    }
}

private val appearanceLayout = Layout<AppearanceSettings>(
    {
        mapOf(
            "themeMode" to it.themeMode.name,
            "colorSource" to it.colorSource.name,
            "seed" to it.seed.name,
            "secondSeed" to it.secondSeed.name,
            "colorStyle" to it.colorStyle.name,
            "answerStyle" to it.answerStyle.name,
            "favoritesLayout" to it.favoritesLayout.name,
            "inCallLayout" to it.inCallLayout.name,
        )
    },
    {
        AppearanceSettings(
            themeMode = it.choice<ThemeMode>("themeMode"),
            colorSource = it.choice<ColorSource>("colorSource"),
            seed = it.choice<SeedColor>("seed"),
            secondSeed = it.choice<SeedColor>("secondSeed"),
            colorStyle = it.choice<ColorStyle>("colorStyle"),
            answerStyle = it.choice<AnswerStyle>("answerStyle"),
            favoritesLayout = it.choice<FavoritesLayout>("favoritesLayout"),
            inCallLayout = it.choice<InCallLayout>("inCallLayout"),
        )
    },
)

private val ringLayout = Layout<RingSettings>(
    {
        mapOf(
            "mode" to it.mode.name,
            "tone" to it.tone.value,
            "pattern" to it.pattern.value,
            "startQuiet" to it.startQuiet,
        )
    },
    {
        RingSettings(
            it.choice<RingMode>("mode"),
            ToneId(it.text("tone")),
            PatternId(it.text("pattern")),
            it.flag("startQuiet"),
        )
    },
)

private val gestureLayout = Layout<GestureSettings>(
    { mapOf("flipToSilence" to it.flipToSilence, "pocketProtection" to it.pocketProtection) },
    { GestureSettings(it.flag("flipToSilence"), it.flag("pocketProtection")) },
)

private val screeningLayout = Layout<ScreeningSettings>(
    {
        mapOf(
            "unknownCallers" to it.unknownCallers.name,
            "spamCallers" to it.spamCallers.name,
            "voice" to it.voice?.value,
            "script" to it.script,
            "liveTranscript" to it.liveTranscript,
            "saveAudio" to it.saveAudio,
        )
    },
    {
        ScreeningSettings(
            it.choice<UnknownCallerAction>("unknownCallers"),
            it.choice<SpamCallerAction>("spamCallers"),
            it.textOrNull("voice")?.let(::VoiceId),
            it.textOrNull("script"),
            it.flag("liveTranscript"),
            it.flag("saveAudio"),
        )
    },
)

private fun writeGreeting(greeting: Greeting): Fields = mapOf(
    "kind" to greeting.kind.name,
    "recording" to greeting.recording?.value,
    "length" to greeting.recordingLength?.toNanos(),
    "text" to greeting.text,
)

private fun readGreeting(fields: Fields) = Greeting(
    fields.choice<GreetingKind>("kind"),
    fields.textOrNull("recording")?.let(::FileRef),
    fields.getValue("length")?.let { Duration.ofNanos(it as Long) },
    fields.text("text"),
)

private val takeMessageLayout = Layout<TakeMessageSettings>(
    {
        mapOf(
            "onMissed" to it.onMissed,
            "onDeclined" to it.onDeclined,
            "greeting" to writeGreeting(it.greeting),
            "contactsGreetingOn" to it.contactsGreetingOn,
            "contactsGreeting" to writeGreeting(it.contactsGreeting),
        )
    },
    {
        TakeMessageSettings(
            it.flag("onMissed"),
            it.flag("onDeclined"),
            readGreeting(it.child("greeting")),
            it.flag("contactsGreetingOn"),
            readGreeting(it.child("contactsGreeting")),
        )
    },
)

private val replyLayout = Layout<ReplySettings>(
    { mapOf("messages" to it.messages) },
    { ReplySettings(it.texts("messages")) },
)

private val recordingLayoutOfSettings = Layout<RecordingSettings>(
    {
        mapOf(
            "unknownNumbers" to it.unknownNumbers,
            "allContacts" to it.allContacts,
            "selectedPeople" to it.selectedPeople.map { person -> person.value },
            "transcribe" to it.transcribe,
            "summarize" to it.summarize,
            "retention" to it.retention.name,
        )
    },
    {
        RecordingSettings(
            it.flag("unknownNumbers"),
            it.flag("allContacts"),
            it.texts("selectedPeople").map(::PersonId).toSet(),
            it.flag("transcribe"),
            it.flag("summarize"),
            it.choice<Retention>("retention"),
        )
    },
)

private val recordingRuleLayout = Layout<RecordingRuleSettings>(
    {
        mapOf(
            "oneParty" to it.oneParty.name,
            "everyone" to it.everyone.name,
            "unknown" to it.unknown.name,
            "stricterRegions" to it.stricterRegions.map { region -> region.value },
        )
    },
    {
        RecordingRuleSettings(
            it.choice<ConsentAction>("oneParty"),
            it.choice<ConsentAction>("everyone"),
            it.choice<ConsentAction>("unknown"),
            it.texts("stricterRegions").map(::RegionCode).toSet(),
        )
    },
)

private val placeSettingsLayout = Layout<PlaceSettings>(
    { mapOf("tagging" to it.tagging, "chosenPlace" to it.chosenPlace?.value) },
    { PlaceSettings(it.flag("tagging"), it.textOrNull("chosenPlace")?.let(::PlaceId)) },
)

private val backupLayout = Layout<BackupSettings>(
    { mapOf("includeRecordings" to it.includeRecordings) },
    { BackupSettings(it.flag("includeRecordings")) },
)

/** What recording choices show while they cannot be read: nothing is recorded. */
internal val NOTHING_RECORDED = RecordingRuleSettings(ConsentAction.Off, ConsentAction.Off, ConsentAction.Off)

// On the user's own data the app records nothing and takes no message by itself until the user
// switches that on, so that passing the phone's audio test never starts anything. Screening is
// already only offered ("Ask me"). The sample preview shows the design's own choices.
private val UNSET_TAKE_MESSAGE = TakeMessageSettings(onMissed = false, onDeclined = false)
private val UNSET_RECORDING = RecordingSettings(unknownNumbers = false)

/** Every group of settings. */
internal class RealSettings(core: Core) {
    private val appearance = SettingStore(core, "appearance", appearanceLayout, AppearanceSettings())
    val ring = SettingStore(core, "ring", ringLayout, RingSettings())
    private val gestures = SettingStore(core, "gestures", gestureLayout, GestureSettings())
    private val screening = SettingStore(
        core,
        "screening",
        screeningLayout,
        ScreeningSettings(),
        fallback = ScreeningSettings(liveTranscript = false),
        sealed = true,
    )
    val takeMessage = SettingStore(
        core,
        "takeMessage",
        takeMessageLayout,
        UNSET_TAKE_MESSAGE,
        sealed = true,
    )
    private val replies = SettingStore(core, "replies", replyLayout, ReplySettings(), sealed = true)
    val recording = SettingStore(
        core,
        "recording",
        recordingLayoutOfSettings,
        UNSET_RECORDING,
        fallback = UNSET_RECORDING.copy(transcribe = false, summarize = false),
        sealed = true,
        area = GuardedArea.RecordingChoices,
    )
    val recordingRules = SettingStore(
        core,
        "recordingRules",
        recordingRuleLayout,
        RecordingRuleSettings(),
        fallback = NOTHING_RECORDED,
        sealed = true,
        area = GuardedArea.RecordingChoices,
    )
    val places = SettingStore(
        core,
        "places",
        placeSettingsLayout,
        PlaceSettings(),
        fallback = PlaceSettings(tagging = false),
        sealed = true,
        area = GuardedArea.Places,
    )
    private val backup = SettingStore(core, "backup", backupLayout, BackupSettings())

    val all: List<SettingStore<*>> = listOf(
        appearance,
        ring,
        gestures,
        screening,
        takeMessage,
        replies,
        recording,
        recordingRules,
        places,
        backup,
    )

    val stores = SettingsStores(
        appearance = appearance,
        ring = ring,
        gestures = gestures,
        screening = screening,
        takeMessage = takeMessage,
        replies = replies,
        recording = recording,
        recordingRules = recordingRules,
        places = places,
        backup = backup,
    )

    init {
        core.afterWrites { changed ->
            if (Tables.SETTING in changed || Tables.ACK in changed) refresh()
        }
    }

    fun refresh() {
        all.forEach { it.refresh() }
    }
}
