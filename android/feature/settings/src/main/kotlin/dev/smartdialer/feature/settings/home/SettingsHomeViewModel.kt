package dev.smartdialer.feature.settings.home

import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.domain.data.SettingsStores
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.RecordingSettings
import dev.smartdialer.model.ReplySettings
import dev.smartdialer.model.TakeMessageSettings
import dev.smartdialer.model.UnknownCallerAction
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** Which calls are recorded automatically, in a few words. */
internal enum class RecordingSummary { AllCalls, AllContacts, UnknownNumbers, SelectedContacts, NotAutomatic }

/** When messages are taken, in a few words. */
internal enum class MessageSummary { MissedAndDeclined, Missed, Declined, Off }

internal fun recordingSummary(settings: RecordingSettings): RecordingSummary = when {
    settings.unknownNumbers && settings.allContacts -> RecordingSummary.AllCalls
    settings.allContacts -> RecordingSummary.AllContacts
    settings.unknownNumbers -> RecordingSummary.UnknownNumbers
    settings.selectedPeople.isNotEmpty() -> RecordingSummary.SelectedContacts
    else -> RecordingSummary.NotAutomatic
}

internal fun messageSummary(settings: TakeMessageSettings): MessageSummary = when {
    settings.onMissed && settings.onDeclined -> MessageSummary.MissedAndDeclined
    settings.onMissed -> MessageSummary.Missed
    settings.onDeclined -> MessageSummary.Declined
    else -> MessageSummary.Off
}

/** What the settings list says under its rows. */
internal data class SettingsHomeState(
    val unknownCallers: UnknownCallerAction,
    val message: MessageSummary,
    val recording: RecordingSummary,
    /** The user's rules and the built-in one for contacts, or null until they are read. */
    val ruleCount: Int?,
    /** The text replies the user wrote; empty means the app's own. */
    val replies: List<String>,
)

internal class SettingsHomeViewModel(private val settings: SettingsStores, rules: RuleRepository) :
    SettingsViewModel() {
    private val ruleCount = rules.rules()
        // The rule that always allows contacts counts too.
        .map<_, Int?> { it.rules.size + 1 }
        .onStart { emit(null) }
        .catch { emit(null) }

    val state: StateFlow<SettingsHomeState> = combine(
        settings.screening.value,
        settings.takeMessage.value,
        settings.recording.value,
        settings.replies.value,
        ruleCount,
    ) { screening, message, recording, replies, count ->
        SettingsHomeState(
            screening.unknownCallers,
            messageSummary(message),
            recordingSummary(recording),
            count,
            replies.messages,
        )
    }.asState(
        SettingsHomeState(
            settings.screening.value.value.unknownCallers,
            messageSummary(settings.takeMessage.value.value),
            recordingSummary(settings.recording.value.value),
            null,
            settings.replies.value.value.messages,
        ),
    )

    /** Keeps [replies] without blank ones. Replies equal to [appDefaults] are not the user's own. */
    fun saveReplies(replies: List<String>, appDefaults: List<String>) {
        val kept = replies.map { it.trim() }.filter { it.isNotEmpty() }
        val own = if (kept == appDefaults) emptyList() else kept
        save { settings.replies.update { ReplySettings(own) } }
    }
}
