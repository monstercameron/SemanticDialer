// What the app keeps and says about a call the assistant answered, and the Report spam button.

package dev.smartdialer.assistant

import dev.smartdialer.domain.assistant.AssistantHistory
import dev.smartdialer.domain.assistant.AssistantMode
import dev.smartdialer.domain.assistant.AssistantOutcome
import dev.smartdialer.domain.assistant.AssistantReport
import dev.smartdialer.domain.assistant.SpamReports
import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.NotesEdit
import dev.smartdialer.domain.data.RuleRepository
import dev.smartdialer.model.CallId
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.Party
import dev.smartdialer.model.SavedCall
import kotlinx.coroutines.CancellationException

/** Tells the user, in a notification, about a call the assistant dealt with. */
internal interface AssistantNotices {
    /** A message is waiting in Messages. */
    fun newMessage(report: AssistantReport, name: String?, message: MessageId)

    /** The assistant answered a call and nothing was left to read. [hasNotes]: the call has a page. */
    fun answered(report: AssistantReport, name: String?, hasNotes: Boolean)
}

/**
 * [AssistantHistory]. Android's call log holds the call itself; the app keeps its own record, with
 * why recording was allowed, and tells the user about what they did not see happen.
 *
 * @param notes the saved notes
 * @param tag what a record is tagged with, so that it is found again
 */
internal class AppAssistantHistory(
    private val notes: CallNotesRepository,
    private val name: suspend (Party) -> String?,
    private val kept: (CallId) -> KeptMessage?,
    private val tag: (AssistantMode) -> String,
    private val notices: AssistantNotices,
) : AssistantHistory {
    override suspend fun record(report: AssistantReport) {
        val message = kept(report.call)
        val who = orNull { name(report.party) }
        val recorded = (report.consent != null || report.messageKept) &&
            orNull {
                val call = SavedCall(report.party, report.answeredAt, report.duration, who)
                notes.create(report.call, call)
                notes.apply(report.call, NotesEdit.AddTag(tag(report.mode)))
            } == true
        // The user was there for these.
        if (report.outcome in SEEN_BY_THE_USER) return
        if (report.messageKept && message != null && !message.answeredByUser) {
            notices.newMessage(report, who, message.id)
        } else if (report.outcome != AssistantOutcome.SilentCaller) {
            // A silent likely spam caller is not worth a notification (DECISIONS.md: spam stays silent).
            notices.answered(report, who, recorded)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun <T> orNull(action: suspend () -> T): T? = try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        val SEEN_BY_THE_USER = setOf(
            AssistantOutcome.TakenOver,
            AssistantOutcome.HungUp,
            AssistantOutcome.SpamReported,
            AssistantOutcome.EndedByReply,
        )
    }
}

/** Report spam: the number goes on the user's blocked list. A hidden number cannot. */
internal fun spamReports(rules: RuleRepository): SpamReports = SpamReports { _, party ->
    val number = (party as? Party.Known)?.number ?: return@SpamReports
    rules.update { config ->
        if (config.blockedNumbers.any { it.normalized() == number.normalized() }) {
            config
        } else {
            config.copy(blockedNumbers = config.blockedNumbers + number)
        }
    }
}
