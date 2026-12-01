package dev.smartdialer.storage

import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.ColorStyle
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.AppState
import dev.smartdialer.ui.data.ConsentAction
import dev.smartdialer.ui.data.FavoritesLayout
import dev.smartdialer.ui.data.Greeting
import dev.smartdialer.ui.data.InCallLayout
import dev.smartdialer.ui.data.Retention
import dev.smartdialer.ui.data.RingMode
import dev.smartdialer.ui.data.SpamCallers
import dev.smartdialer.ui.data.UnknownCallers
import kotlin.reflect.KMutableProperty0

/**
 * Settings that say nothing about anyone, kept unencrypted. A value is a String, Boolean, Int or
 * Set of Strings. Never put names, numbers, places or anything about one person here.
 */
internal interface PlainSettings {
    fun readAll(): Map<String, Any?>
    /** Returns only once the value is on disk. */
    fun write(key: String, value: Any)
}

/** One setting: its saved value, and how to put a saved one back. [decode] works as in [SavedPart]. */
internal class Setting(val key: String, val read: () -> Any, val decode: (Any?) -> () -> Unit)

private fun flag(key: String, property: KMutableProperty0<Boolean>) =
    Setting(key, { property.get() }) { raw ->
        val value = raw.flag()
        ;{ property.set(value) }
    }

private fun text(key: String, property: KMutableProperty0<String>) =
    Setting(key, { property.get() }) { raw ->
        val value = raw.text()
        ;{ property.set(value) }
    }

/** Choices are saved by name, so their order can change. */
private inline fun <reified E : Enum<E>> choice(
    key: String,
    noinline get: () -> E,
    noinline set: (E) -> Unit,
) = Setting(key, { get().name }) { raw ->
    val value = raw.choice<E>()
    ;{ set(value) }
}

private inline fun <reified E : Enum<E>> choice(key: String, property: KMutableProperty0<E>) =
    choice(key, { property.get() }, { property.set(it) })

internal fun plainSettings(app: AppState): List<Setting> {
    val sounds = app.sounds
    val places = app.places
    val chosen = app.settings
    return listOf(
        choice<ThemeMode>("theme.mode", { app.theme.mode }, { app.theme = app.theme.copy(mode = it) }),
        choice<ColorSource>("theme.source", { app.theme.source }, { app.theme = app.theme.copy(source = it) }),
        choice<SeedColor>("theme.seed", { app.theme.seed }, { app.theme = app.theme.copy(seed = it) }),
        choice<SeedColor>("theme.secondSeed", { app.theme.secondSeed }, { app.theme = app.theme.copy(secondSeed = it) }),
        choice<ColorStyle>("theme.style", { app.theme.style }, { app.theme = app.theme.copy(style = it) }),
        choice<AnswerStyle>("layout.answer", app::answerStyle),
        choice<FavoritesLayout>("layout.favorites", app::favoritesLayout),
        choice<InCallLayout>("layout.inCall", app::inCallLayout),

        choice<RingMode>("sound.mode", sounds::mode),
        text("sound.tone", sounds::toneId),
        text("sound.pattern", sounds::patternId),
        flag("sound.startQuiet", sounds::startQuiet),

        flag("places.tagging", places::tagging),
        choice<ConsentAction>("recording.oneParty", places::oneParty),
        choice<ConsentAction>("recording.everyone", places::everyone),
        choice<ConsentAction>("recording.unknown", places::unknown),
        Setting(
            "recording.stricterRegions",
            { places.stricter.toMap().filterValues { it }.keys.toSet() },
        ) { raw ->
            val codes = (raw as Set<*>).map { it.text() }
            ;{
                places.stricter.clear()
                codes.forEach { places.stricter[it] = true }
            }
        },

        flag("blocking.warnSpam", chosen::warnSpam),
        flag("blocking.blockSpam", chosen::blockSpam),
        flag("blocking.blockHidden", chosen::blockHidden),

        choice<UnknownCallers>("screening.unknownCallers", chosen::unknownCallers),
        choice<SpamCallers>("screening.spamCallers", chosen::spamCallers),
        text("screening.voice", chosen::voice),
        text("screening.script", chosen::script),
        flag("screening.liveTranscript", chosen::liveTranscript),
        flag("screening.saveAudio", chosen::saveScreeningAudio),

        flag("message.onMissed", chosen::messageOnMissed),
        flag("message.onDeclined", chosen::messageOnDeclined),
        choice<Greeting>("message.greeting", chosen::greeting),
        Setting("message.greetingSeconds", { chosen.greetingSeconds }) { raw ->
            val value = raw.int()
            ;{ chosen.greetingSeconds = value }
        },
        text("message.greetingText", chosen::greetingText),
        flag("message.contactsGreetingOn", chosen::contactsGreetingOn),
        choice<Greeting>("message.contactsGreeting", chosen::contactsGreeting),
        // -1 stands for "not recorded yet".
        Setting("message.contactsGreetingSeconds", { chosen.contactsGreetingSeconds ?: -1 }) { raw ->
            val value = raw.int()
            ;{ chosen.contactsGreetingSeconds = value.takeIf { it >= 0 } }
        },
        text("message.contactsGreetingText", chosen::contactsGreetingText),

        flag("recording.unknownNumbers", chosen::recordUnknown),
        flag("recording.contacts", chosen::recordContacts),
        flag("recording.transcribe", chosen::transcribe),
        flag("recording.summarize", chosen::summarize),
        choice<Retention>("recording.retention", chosen::retention),
        flag("export.includeRecordings", chosen::includeRecordings),

        flag("gestures.flipToSilence", chosen::flipToSilence),
        flag("gestures.pocketProtection", chosen::pocketProtection),
    )
}
