package dev.smartdialer.feature.settings.assistant

import androidx.lifecycle.viewModelScope
import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.feature.settings.ports.AssistantVoice
import dev.smartdialer.feature.settings.ports.VoiceList
import dev.smartdialer.model.BlockingConfig
import dev.smartdialer.model.ScreeningSettings
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.model.VoiceId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal class ScreeningViewModel(private val store: SettingsStore<ScreeningSettings>, voiceList: VoiceList) :
    SettingsViewModel() {
    val settings: StateFlow<ScreeningSettings> = store.value

    private val found = MutableStateFlow<List<AssistantVoice>>(emptyList())

    /** The voices of imported models; the phone's own voice is always there besides. */
    val voices: StateFlow<List<AssistantVoice>> = found.asStateFlow()

    init {
        viewModelScope.launch {
            found.value = try {
                voiceList.voices()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A voice model that cannot be read offers no voice; the phone's own still works.
                emptyList()
            }
        }
    }

    fun setUnknownCallers(action: UnknownCallerAction) = change { it.copy(unknownCallers = action) }

    fun setSpamCallers(action: SpamCallerAction) = change { it.copy(spamCallers = action) }

    /** Null chooses the phone's own voice. */
    fun setVoice(voice: VoiceId?) = change { it.copy(voice = voice) }

    /** Blank words, or the app's own [appWording], mean the app's wording. */
    fun setScript(text: String, appWording: String) {
        val own = text.trim().takeIf { it.isNotEmpty() && it != appWording }
        change { it.copy(script = own) }
    }

    fun setLiveTranscript(on: Boolean) = change { it.copy(liveTranscript = on) }

    fun setSaveAudio(on: Boolean) = change { it.copy(saveAudio = on) }

    private fun change(change: (ScreeningSettings) -> ScreeningSettings) = save { store.update(change) }
}

/** Where the blocking switch for likely spam decides instead of the screening choice for it. */
internal enum class SpamChoiceNote {
    /** Blocking is on, so such calls are blocked whatever else is chosen. */
    Blocked,

    /** Blocking is off, so "Hang up" does nothing and such calls ring. */
    Rings,
}

/** What to say beside the [choice] for likely spam. [blocking] is null until it has been read. */
internal fun spamChoiceNote(choice: SpamCallerAction, blocking: BlockingConfig?): SpamChoiceNote? = when {
    blocking == null -> null
    blocking.blockSpam -> SpamChoiceNote.Blocked.takeIf { choice != SpamCallerAction.HangUp }
    else -> SpamChoiceNote.Rings.takeIf { choice == SpamCallerAction.HangUp }
}

/** [text] cut at a word to fit a line of a list, with an ellipsis when anything was left out. */
internal fun shortened(text: String, length: Int = 34): String {
    if (text.codePointCount(0, text.length) <= length) return text
    val cut = text.substring(0, text.offsetByCodePoints(0, length))
    return cut.substringBeforeLast(' ').trimEnd(',', '.') + "…"
}
