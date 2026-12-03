// On-device summaries and actionable to-dos for voicemails, queued in the shared after-call FIFO
// queue and deferred until the phone is plugged in unless overridden per message.

package dev.smartdialer.domain.voicemail

import dev.smartdialer.model.MessageId
import kotlinx.coroutines.flow.Flow

/** One actionable to-do or reminder extracted from a voicemail transcript. */
data class VoicemailTodo(val text: String, val done: Boolean = false)

/** A persisted on-device summary and to-do list for one voicemail. */
data class SavedVoicemailSummary(
    val id: MessageId,
    val points: List<String>,
    val todos: List<VoicemailTodo>,
)

/** Live state of a voicemail's summary in the shared FIFO queue. */
sealed interface VoicemailSummaryState {
    /** Not queued yet and not summarized yet. */
    data object Idle : VoicemailSummaryState

    /** Queued in the shared FIFO queue, waiting until the phone is plugged in. */
    data object WaitingForPower : VoicemailSummaryState

    /** Queued and ready to run in FIFO order (plugged in or user asked to summarize now). */
    data object Queued : VoicemailSummaryState

    /** Currently being summarized on-device. */
    data object Working : VoicemailSummaryState

    /** Summarized and persisted on disk. */
    data class Ready(val points: List<String>, val todos: List<VoicemailTodo>) : VoicemailSummaryState

    /** Summarization failed or could not run (e.g. model missing). */
    data object Failed : VoicemailSummaryState
}

/** Shared FIFO voicemail summarization, as pages see it. */
interface VoicemailSummaries {
    /** Live summary state for [id]. */
    fun stateFor(id: MessageId): Flow<VoicemailSummaryState>

    /** Adds [id] to the shared FIFO summary queue (deferred until plugged in). */
    fun queue(id: MessageId)

    /** Overrides plugged-in deferral for [id] so it runs right away in the shared queue. */
    fun summarizeNow(id: MessageId)

    /** Toggles the completion state of the to-do at [index] for [id] and persists it. */
    fun toggleTodo(id: MessageId, index: Int)
}
