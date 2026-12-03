// Persisted triage labels for summarized calls and voicemails, as UI pages observe and edit them.

package dev.smartdialer.domain.labels

import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.SummaryLabel
import kotlinx.coroutines.flow.StateFlow

/** Triage labels for calls and voicemails, backed by on-device Jev-Style-2B + manual overrides. */
interface SummaryLabels {
    val callLabels: StateFlow<Map<CallId, Set<SummaryLabel>>>
    val messageLabels: StateFlow<Map<MessageId, Set<SummaryLabel>>>

    /** Manually overrides labels for [call] (enforces exclusive Spam rule). */
    fun setCallLabels(call: CallId, labels: Set<SummaryLabel>)

    /** Manually overrides labels for [message] (enforces exclusive Spam rule). */
    fun setMessageLabels(message: MessageId, labels: Set<SummaryLabel>)
}
