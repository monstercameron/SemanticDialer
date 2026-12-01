package dev.smartdialer.sample

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.BackupSettings
import dev.smartdialer.model.ColorSource
import dev.smartdialer.model.ColorStyle
import dev.smartdialer.model.ConsentAction
import dev.smartdialer.model.FavoritesLayout
import dev.smartdialer.model.GestureSettings
import dev.smartdialer.model.Greeting
import dev.smartdialer.model.GreetingKind
import dev.smartdialer.model.InCallLayout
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
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import dev.smartdialer.ui.data.SettingsState
import dev.smartdialer.ui.data.assistantVoices
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import java.time.Duration
import dev.smartdialer.designsystem.ColorSource as UiColorSource
import dev.smartdialer.designsystem.ColorStyle as UiColorStyle
import dev.smartdialer.designsystem.SeedColor as UiSeedColor
import dev.smartdialer.designsystem.ThemeMode as UiThemeMode
import dev.smartdialer.designsystem.ThemeSettings as UiThemeSettings
import dev.smartdialer.ui.data.AnswerStyle as UiAnswerStyle
import dev.smartdialer.ui.data.ConsentAction as UiConsentAction
import dev.smartdialer.ui.data.FavoritesLayout as UiFavoritesLayout
import dev.smartdialer.ui.data.Greeting as UiGreeting
import dev.smartdialer.ui.data.InCallLayout as UiInCallLayout
import dev.smartdialer.ui.data.Retention as UiRetention
import dev.smartdialer.ui.data.RingMode as UiRingMode
import dev.smartdialer.ui.data.SpamCallers as UiSpamCallers
import dev.smartdialer.ui.data.UnknownCallers as UiUnknownCallers

/** A value read from Compose state, as the StateFlow the settings contract asks for. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class SnapshotStateFlow<T>(private val read: () -> T) : StateFlow<T> {
    override val value: T get() = read()

    override val replayCache: List<T> get() = listOf(value)

    override suspend fun collect(collector: FlowCollector<T>): Nothing {
        snapshotFlow(read).collect(collector)
        awaitCancellation()
    }
}

private class SampleSettingsStore<T : Any>(
    private val context: SampleContext,
    private val read: () -> T,
    private val save: (T) -> Unit,
) : SettingsStore<T> {
    override val value: StateFlow<T> = SnapshotStateFlow(read)

    override suspend fun update(change: (T) -> T) = context.write {
        val old = read()
        val next = change(old)
        if (next != old) save(next)
    }
}

/** The voice that stands for the phone's own, which the model calls null. */
private val systemVoice = assistantVoices.last()

/** The opening words AppState starts with, which the model calls the app's own. */
private val appScript = SettingsState().script

/**
 * The settings in AppState. Text replies, recorded greetings and the exact length of a greeting
 * have no place there and are kept in memory.
 */
internal class SampleSettings(private val context: SampleContext) {
    private val app = context.app
    private val chosen = app.settings
    private val sounds = app.sounds
    private val places = app.places
    private val replies = mutableStateOf(ReplySettings())
    private val greetings = Overlay<String, Triple<UiGreeting, Int, String>, Greeting>()

    private fun <T : Any> store(read: () -> T, save: (T) -> Unit): SettingsStore<T> =
        SampleSettingsStore(context, read, save)

    val stores = SettingsStores(
        appearance = store(::appearance, ::saveAppearance),
        ring = store(::ring, ::saveRing),
        gestures = store({ GestureSettings(chosen.flipToSilence, chosen.pocketProtection) }) {
            chosen.flipToSilence = it.flipToSilence
            chosen.pocketProtection = it.pocketProtection
        },
        screening = store(::screening, ::saveScreening),
        takeMessage = store(::takeMessage, ::saveTakeMessage),
        replies = store({ replies.value }) { replies.value = it },
        recording = store(::recording, ::saveRecording),
        recordingRules = store(::recordingRules, ::saveRecordingRules),
        places = store({ PlaceSettings(places.tagging, places.hereId?.let(context::placeId)) }) {
            places.tagging = it.tagging
            places.hereId = it.chosenPlace?.let(context::placeKey)
        },
        backup = store({ BackupSettings(chosen.includeRecordings) }) {
            chosen.includeRecordings = it.includeRecordings
        },
    )

    private fun appearance(): AppearanceSettings {
        val theme = app.theme
        return AppearanceSettings(
            themeMode = ThemeMode.valueOf(theme.mode.name),
            colorSource = ColorSource.valueOf(theme.source.name),
            seed = SeedColor.valueOf(theme.seed.name),
            secondSeed = SeedColor.valueOf(theme.secondSeed.name),
            colorStyle = ColorStyle.valueOf(theme.style.name),
            answerStyle = AnswerStyle.valueOf(app.answerStyle.name),
            favoritesLayout = FavoritesLayout.valueOf(app.favoritesLayout.name),
            inCallLayout = InCallLayout.valueOf(app.inCallLayout.name),
        )
    }

    private fun saveAppearance(next: AppearanceSettings) {
        val theme = UiThemeSettings(
            mode = UiThemeMode.valueOf(next.themeMode.name),
            source = UiColorSource.valueOf(next.colorSource.name),
            seed = UiSeedColor.valueOf(next.seed.name),
            secondSeed = UiSeedColor.valueOf(next.secondSeed.name),
            style = UiColorStyle.valueOf(next.colorStyle.name),
        )
        // Setting the theme ends a preview, so only a changed theme is set.
        if (theme != app.theme) app.theme = theme
        app.answerStyle = UiAnswerStyle.valueOf(next.answerStyle.name)
        app.favoritesLayout = UiFavoritesLayout.valueOf(next.favoritesLayout.name)
        app.inCallLayout = UiInCallLayout.valueOf(next.inCallLayout.name)
    }

    private fun ring() = RingSettings(
        mode = RingMode.valueOf(sounds.mode.name),
        tone = context.toneId(sounds.toneId),
        pattern = context.patternId(sounds.patternId),
        startQuiet = sounds.startQuiet,
    )

    private fun saveRing(next: RingSettings) {
        sounds.mode = UiRingMode.valueOf(next.mode.name)
        sounds.toneId = context.toneKey(next.tone)
        sounds.patternId = context.patternKey(next.pattern)
        sounds.startQuiet = next.startQuiet
    }

    private fun screening() = ScreeningSettings(
        unknownCallers = UnknownCallerAction.valueOf(chosen.unknownCallers.name),
        spamCallers = SpamCallerAction.valueOf(chosen.spamCallers.name),
        voice = chosen.voice.takeIf { it != systemVoice }?.let { VoiceId(context.voices.id(it)) },
        script = chosen.script.takeIf { it != appScript },
        liveTranscript = chosen.liveTranscript,
        saveAudio = chosen.saveScreeningAudio,
    )

    private fun saveScreening(next: ScreeningSettings) {
        chosen.unknownCallers = UiUnknownCallers.valueOf(next.unknownCallers.name)
        chosen.spamCallers = UiSpamCallers.valueOf(next.spamCallers.name)
        chosen.voice = next.voice?.let { context.voices.key(it.value) } ?: systemVoice
        chosen.script = next.script ?: appScript
        chosen.liveTranscript = next.liveTranscript
        chosen.saveScreeningAudio = next.saveAudio
    }

    private fun greeting(slot: String, kind: UiGreeting, seconds: Int?, text: String): Greeting =
        greetings.find(slot, Triple(kind, seconds ?: -1, text)) ?: Greeting(
            kind = if (kind == UiGreeting.Recording) GreetingKind.Recorded else GreetingKind.Spoken,
            recordingLength = seconds?.let { Duration.ofSeconds(it.toLong()) },
            text = text,
        )

    private fun takeMessage() = TakeMessageSettings(
        onMissed = chosen.messageOnMissed,
        onDeclined = chosen.messageOnDeclined,
        greeting = greeting("everyone", chosen.greeting, chosen.greetingSeconds, chosen.greetingText),
        contactsGreetingOn = chosen.contactsGreetingOn,
        contactsGreeting = greeting(
            "contacts",
            chosen.contactsGreeting,
            chosen.contactsGreetingSeconds,
            chosen.contactsGreetingText,
        ),
    )

    private fun legacy(kind: GreetingKind) =
        if (kind == GreetingKind.Recorded) UiGreeting.Recording else UiGreeting.Spoken

    private fun saveTakeMessage(next: TakeMessageSettings) {
        chosen.messageOnMissed = next.onMissed
        chosen.messageOnDeclined = next.onDeclined
        chosen.contactsGreetingOn = next.contactsGreetingOn

        val everyone = next.greeting
        chosen.greeting = legacy(everyone.kind)
        // AppState cannot say that everyone's greeting is not recorded, so its length then stays.
        everyone.recordingLength?.let { chosen.greetingSeconds = it.seconds.toInt() }
        chosen.greetingText = everyone.text
        greetings.remember("everyone", Triple(chosen.greeting, chosen.greetingSeconds, everyone.text), everyone)

        val contacts = next.contactsGreeting
        chosen.contactsGreeting = legacy(contacts.kind)
        chosen.contactsGreetingSeconds = contacts.recordingLength?.seconds?.toInt()
        chosen.contactsGreetingText = contacts.text
        val seconds = chosen.contactsGreetingSeconds ?: -1
        greetings.remember("contacts", Triple(chosen.contactsGreeting, seconds, contacts.text), contacts)
    }

    private fun recording() = RecordingSettings(
        unknownNumbers = chosen.recordUnknown,
        allContacts = chosen.recordContacts,
        selectedPeople = chosen.recordSelected.map(context::personId).toSet(),
        transcribe = chosen.transcribe,
        summarize = chosen.summarize,
        retention = Retention.valueOf(chosen.retention.name),
    )

    private fun saveRecording(next: RecordingSettings) {
        chosen.recordUnknown = next.unknownNumbers
        chosen.recordContacts = next.allContacts
        val names = next.selectedPeople.map(context::personKey)
        chosen.recordSelected.removeAll { it !in names }
        chosen.recordSelected.addAll(names.filter { it !in chosen.recordSelected })
        chosen.transcribe = next.transcribe
        chosen.summarize = next.summarize
        chosen.retention = UiRetention.valueOf(next.retention.name)
    }

    /** A saved choice to record silently where that is not allowed reads as giving a notice. */
    private fun withNotice(action: UiConsentAction) = if (action == UiConsentAction.Quiet) {
        ConsentAction.Announce
    } else {
        ConsentAction.valueOf(action.name)
    }

    private fun recordingRules() = RecordingRuleSettings(
        oneParty = ConsentAction.valueOf(places.oneParty.name),
        everyone = withNotice(places.everyone),
        unknown = withNotice(places.unknown),
        stricterRegions = places.stricter.filterValues { it }.keys.map(::RegionCode).toSet(),
    )

    private fun saveRecordingRules(next: RecordingRuleSettings) {
        places.oneParty = UiConsentAction.valueOf(next.oneParty.name)
        places.everyone = UiConsentAction.valueOf(next.everyone.name)
        places.unknown = UiConsentAction.valueOf(next.unknown.name)
        val codes = next.stricterRegions.map { it.value }
        places.stricter.keys.filter { it !in codes }.forEach { places.stricter.remove(it) }
        codes.forEach { places.stricter[it] = true }
    }
}
