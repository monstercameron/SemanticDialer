// Persisted triage labels for summarized calls and voicemails, as UI pages observe and edit them.

package dev.smartdialer.domain.labels

import dev.smartdialer.model.CallId
import dev.smartdialer.model.CustomLabel
import dev.smartdialer.model.MAX_CUSTOM_LABELS
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Triage labels for calls and voicemails, backed by on-device Jev-Style-2B + Gemma + manual overrides. */
interface SummaryLabels {
    val callLabels: StateFlow<Map<CallId, Set<SummaryLabel>>>
    val messageLabels: StateFlow<Map<MessageId, Set<SummaryLabel>>>

    /** User-defined custom labels (capped at [MAX_CUSTOM_LABELS] for on-device model capacity). */
    val customLabels: StateFlow<List<CustomLabel>>
        get() = MutableStateFlow(emptyList())

    val callCustomLabels: StateFlow<Map<CallId, Set<String>>>
        get() = MutableStateFlow(emptyMap())

    val messageCustomLabels: StateFlow<Map<MessageId, Set<String>>>
        get() = MutableStateFlow(emptyMap())

    /** Manually overrides built-in labels for [call] (enforces exclusive Spam rule). */
    fun setCallLabels(call: CallId, labels: Set<SummaryLabel>)

    /** Manually overrides built-in + custom labels for [call]. */
    fun setCallLabels(call: CallId, labels: Set<SummaryLabel>, customIds: Set<String>) {
        setCallLabels(call, labels)
    }

    /** Manually overrides built-in labels for [message] (enforces exclusive Spam rule). */
    fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>)

    /** Manually overrides built-in + custom labels for [message]. */
    fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>, customIds: Set<String>) {
        setMessageLabels(message, labels)
    }

    /** Adds a custom label if under [MAX_CUSTOM_LABELS] and not blank/duplicate. Returns true if added. */
    fun addCustomLabel(name: String, description: String = ""): Boolean = false

    /** Deletes a custom label definition and strips it from existing items. */
    fun removeCustomLabel(id: String) {}
}
