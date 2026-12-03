// Pure, testable data bridge for Android 16+ AppFunctions so AI assistants (Muse, ChatGPT, Gemini,
// etc.) can safely read voicemails, call recordings, summaries, to-dos, and triage labels.

package dev.smartdialer.assistant

import dev.smartdialer.domain.data.CallNotesRepository
import dev.smartdialer.domain.data.MessageFilter
import dev.smartdialer.domain.data.MessageRepository
import dev.smartdialer.domain.data.NotesFilter
import dev.smartdialer.domain.data.TranscriptRepository
import dev.smartdialer.domain.labels.SummaryLabels
import dev.smartdialer.domain.voicemail.SavedVoicemailSummary
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.MessageId
import dev.smartdialer.model.MessageOrigin
import dev.smartdialer.model.Party
import dev.smartdialer.model.SummaryLabel
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.VoiceMessage
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

internal const val FN_GET_REMINDERS =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#getActionableReminders"
internal const val FN_LIST_VOICEMAILS =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#listVoicemails"
internal const val FN_GET_VOICEMAIL =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#getVoicemail"
internal const val FN_LIST_RECORDINGS =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#listRecordings"
internal const val FN_GET_CALL_NOTES =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#getCallNotes"
internal const val FN_OPEN_ITEM =
    "dev.smartdialer.assistant.SmartDialerAppFunctionService#openItem"

private const val DEFAULT_LIMIT = 20
private const val MAX_LIMIT = 50
private const val MAX_PREVIEW_TRANSCRIPT = 400
private const val MAX_TRANSCRIPT_LINES = 200

internal class SmartDialerAssistantBridge(
    private val messages: MessageRepository,
    private val notes: CallNotesRepository,
    private val transcripts: TranscriptRepository,
    private val voicemailSummaries: StateFlow<Map<MessageId, SavedVoicemailSummary>>,
    private val labels: SummaryLabels,
    private val openTarget: (kind: String, id: String?) -> Boolean,
) {
    suspend fun getActionableReminders(limit: Int?): String {
        val cap = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val recentMessages = messages.messages(MessageFilter(), cap).first()
        val recentCalls = notes.list(NotesFilter(), cap).first()
        val vmSummaryMap = voicemailSummaries.value
        val msgLabelsMap = labels.messageLabels.value
        val callLabelsMap = labels.callLabels.value

        val urgentItems = mutableListOf<Map<String, Any?>>()
        val openTodos = mutableListOf<Map<String, Any?>>()
        val followUps = mutableListOf<Map<String, Any?>>()
        val appointments = mutableListOf<Map<String, Any?>>()

        for (msg in recentMessages) {
            val itemLabels = msgLabelsMap[msg.id].orEmpty()
            if (SummaryLabel.Spam in itemLabels) continue
            val summary = vmSummaryMap[msg.id]
            val sender = partyDisplay(msg.party)
            val snippet = summary?.points?.firstOrNull() ?: msg.transcript.orEmpty().take(200)

            if (SummaryLabel.Urgent in itemLabels) {
                urgentItems += mapOf(
                    "kind" to "voicemail",
                    "id" to msg.id.value,
                    "sender" to sender,
                    "receivedAt" to msg.receivedAt.toString(),
                    "summary" to snippet,
                )
            }
            if (SummaryLabel.FollowUp in itemLabels) {
                followUps += mapOf(
                    "kind" to "voicemail",
                    "id" to msg.id.value,
                    "sender" to sender,
                    "receivedAt" to msg.receivedAt.toString(),
                    "summary" to snippet,
                )
            }
            if (SummaryLabel.Appointment in itemLabels) {
                appointments += mapOf(
                    "kind" to "voicemail",
                    "id" to msg.id.value,
                    "sender" to sender,
                    "receivedAt" to msg.receivedAt.toString(),
                    "summary" to snippet,
                )
            }
            summary?.todos?.filterNot { it.done }?.forEach { todo ->
                openTodos += mapOf(
                    "kind" to "voicemail",
                    "id" to msg.id.value,
                    "sender" to sender,
                    "receivedAt" to msg.receivedAt.toString(),
                    "todo" to todo.text,
                )
            }
        }

        for (call in recentCalls) {
            val itemLabels = callLabelsMap[call.id].orEmpty()
            if (SummaryLabel.Spam in itemLabels) continue
            val caller = call.call.name?.takeIf { it.isNotBlank() } ?: partyDisplay(call.call.party)
            val snippet = call.summary.firstOrNull() ?: call.note.take(200)

            if (SummaryLabel.Urgent in itemLabels) {
                urgentItems += mapOf(
                    "kind" to "call",
                    "id" to call.id.value,
                    "caller" to caller,
                    "startedAt" to call.call.startedAt.toString(),
                    "summary" to snippet,
                )
            }
            if (SummaryLabel.FollowUp in itemLabels) {
                followUps += mapOf(
                    "kind" to "call",
                    "id" to call.id.value,
                    "caller" to caller,
                    "startedAt" to call.call.startedAt.toString(),
                    "summary" to snippet,
                )
            }
            if (SummaryLabel.Appointment in itemLabels) {
                appointments += mapOf(
                    "kind" to "call",
                    "id" to call.id.value,
                    "caller" to caller,
                    "startedAt" to call.call.startedAt.toString(),
                    "summary" to snippet,
                )
            }
            call.nextSteps.filterNot { it.done }.forEach { step ->
                openTodos += mapOf(
                    "kind" to "call",
                    "id" to call.id.value,
                    "caller" to caller,
                    "startedAt" to call.call.startedAt.toString(),
                    "todo" to step.text,
                )
            }
        }

        return toJson(
            mapOf(
                "urgentItems" to urgentItems,
                "openTodos" to openTodos,
                "followUps" to followUps,
                "appointments" to appointments,
            ),
        )
    }

    suspend fun listVoicemails(limit: Int?, label: String?, unreadOnly: Boolean?): String {
        val cap = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val wantedLabel = parseLabel(label)
        val all = messages.messages(MessageFilter(), cap).first()
        val vmSummaryMap = voicemailSummaries.value
        val msgLabelsMap = labels.messageLabels.value

        val list = buildList {
            for (msg in all) {
                if (unreadOnly == true && !msg.unread) continue
                val itemLabels = msgLabelsMap[msg.id].orEmpty()
                if (wantedLabel != null && wantedLabel !in itemLabels) continue
                add(voicemailMap(msg, vmSummaryMap[msg.id], itemLabels, fullTranscript = false))
            }
        }
        return toJson(list)
    }

    suspend fun getVoicemail(messageId: String): String {
        val id = MessageId(messageId)
        val msg = messages.message(id).first()
            ?: return toJson(mapOf("error" to "not_found", "messageId" to messageId))
        return toJson(
            voicemailMap(
                msg = msg,
                summary = voicemailSummaries.value[id],
                itemLabels = labels.messageLabels.value[id].orEmpty(),
                fullTranscript = true,
            ),
        )
    }

    suspend fun listRecordings(limit: Int?, query: String?, label: String?): String {
        val cap = (limit ?: DEFAULT_LIMIT).coerceIn(1, MAX_LIMIT)
        val wantedLabel = parseLabel(label)
        val q = query?.trim()?.lowercase().orEmpty()
        val all = notes.list(NotesFilter(), cap).first()
        val callLabelsMap = labels.callLabels.value

        val list = buildList {
            for (call in all) {
                val itemLabels = callLabelsMap[call.id].orEmpty()
                if (wantedLabel != null && wantedLabel !in itemLabels) continue
                if (q.isNotEmpty() && !matchesCall(call, q)) continue
                add(callMap(call, itemLabels, transcriptLines = null))
            }
        }
        return toJson(list)
    }

    suspend fun getCallNotes(callId: String): String {
        val id = CallId(callId)
        val call = notes.notes(id).first()
            ?: return toJson(mapOf("error" to "not_found", "callId" to callId))
        val lines = transcripts.lines(id).first().filterNot { it.isGap }.take(MAX_TRANSCRIPT_LINES)
        return toJson(callMap(call, labels.callLabels.value[id].orEmpty(), transcriptLines = lines))
    }

    fun openItem(kind: String, id: String?): String {
        val ok = openTarget(kind.trim().lowercase(), id?.trim()?.ifEmpty { null })
        return toJson(mapOf("opened" to ok, "kind" to kind, "id" to id))
    }

    private fun voicemailMap(
        msg: VoiceMessage,
        summary: SavedVoicemailSummary?,
        itemLabels: Set<SummaryLabel>,
        fullTranscript: Boolean,
    ): Map<String, Any?> {
        val transcriptText = msg.transcript?.trim().orEmpty()
        val shownTranscript = if (fullTranscript || transcriptText.length <= MAX_PREVIEW_TRANSCRIPT) {
            transcriptText
        } else {
            transcriptText.take(MAX_PREVIEW_TRANSCRIPT) + "…"
        }
        return mapOf(
            "messageId" to msg.id.value,
            "sender" to partyDisplay(msg.party),
            "receivedAt" to msg.receivedAt.toString(),
            "durationSeconds" to msg.duration.seconds,
            "unread" to msg.unread,
            "origin" to originName(msg.origin),
            "labels" to itemLabels.map { it.name },
            "summaryPoints" to summary?.points.orEmpty(),
            "todos" to summary?.todos.orEmpty().map { mapOf("text" to it.text, "done" to it.done) },
            "transcript" to shownTranscript,
        )
    }

    private fun callMap(
        call: CallNotes,
        itemLabels: Set<SummaryLabel>,
        transcriptLines: List<TranscriptLine>?,
    ): Map<String, Any?> = buildMap {
        put("callId", call.id.value)
        put("caller", call.call.name?.takeIf { it.isNotBlank() } ?: partyDisplay(call.call.party))
        put("startedAt", call.call.startedAt.toString())
        put("durationSeconds", call.call.duration.seconds)
        put("place", call.call.place?.name)
        put("labels", itemLabels.map { it.name })
        put("summaryPoints", call.summary)
        put("todos", call.nextSteps.map { mapOf("text" to it.text, "done" to it.done) })
        put("note", call.note)
        if (transcriptLines != null) {
            put(
                "transcript",
                transcriptLines.map { line ->
                    mapOf(
                        "speaker" to line.speaker.name,
                        "atSeconds" to line.at.seconds,
                        "text" to (line.correction ?: line.text),
                    )
                },
            )
        }
    }

    private fun matchesCall(call: CallNotes, q: String): Boolean {
        if (call.call.name?.lowercase()?.contains(q) == true) return true
        if (partyDisplay(call.call.party).lowercase().contains(q)) return true
        if (call.note.lowercase().contains(q)) return true
        if (call.summary.any { it.lowercase().contains(q) }) return true
        if (call.nextSteps.any { it.text.lowercase().contains(q) }) return true
        return false
    }

    private fun partyDisplay(party: Party): String = when (party) {
        is Party.Known -> party.number.raw
        else -> "Private number"
    }

    private fun originName(origin: MessageOrigin): String = when (origin) {
        MessageOrigin.CarrierVoicemail -> "carrier_voicemail"
        MessageOrigin.TakenHere -> "taken_here"
        MessageOrigin.Screened -> "screened"
    }

    private fun toJson(value: Any?): String = when (value) {
        null -> "null"
        is Boolean, is Number -> value.toString()
        is String -> buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
            append('"')
        }
        is Map<*, *> -> value.entries.joinToString(",", "{", "}") { (k, v) ->
            "${toJson(k.toString())}:${toJson(v)}"
        }
        is Iterable<*> -> value.joinToString(",", "[", "]") { toJson(it) }
        else -> toJson(value.toString())
    }

    internal companion object {
        fun parseLabel(raw: String?): SummaryLabel? {
            val norm = raw?.trim()?.lowercase()?.replace("-", "")?.replace("_", "")?.replace(" ", "")
                ?: return null
            return when (norm) {
                "urgent" -> SummaryLabel.Urgent
                "followup" -> SummaryLabel.FollowUp
                "appointment" -> SummaryLabel.Appointment
                "finance", "billing", "money" -> SummaryLabel.Finance
                "health", "medical" -> SummaryLabel.Health
                "delivery", "package", "shipping" -> SummaryLabel.Delivery
                "personal", "family" -> SummaryLabel.Personal
                "spam" -> SummaryLabel.Spam
                "fyi" -> SummaryLabel.Fyi
                else -> null
            }
        }
    }
}
