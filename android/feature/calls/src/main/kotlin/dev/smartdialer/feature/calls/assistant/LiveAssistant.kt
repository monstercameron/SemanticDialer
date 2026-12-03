package dev.smartdialer.feature.calls.assistant

import dev.smartdialer.domain.assistant.AssistantState
import dev.smartdialer.domain.assistant.Reply
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypeResult
import dev.smartdialer.domain.assistant.TypedLine
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the real call screens ask of the assistant and of type-to-speak. The app implements it. A
 * button that cannot work says why: through [state] for the assistant, and through [typingRefusal]
 * for typing. Call it on the main thread.
 */
interface LiveAssistant {
    /** The call the assistant has or was last asked to take, or null before the first. */
    val state: StateFlow<AssistantState?>

    /** The typed lines of the live calls, oldest first. */
    val typed: StateFlow<List<TypedLine>>

    /** Follow-up reply pills ordered best-first by Jev-Style-2B during live screening. */
    val suggestedReplies: StateFlow<List<Reply>>
        get() = MutableStateFlow(Reply.entries)

    /** True when Jev-Style-2B flags the live screening transcript as likely spam. */
    val liveSpamHint: StateFlow<Boolean>
        get() = MutableStateFlow(false)

    /** The Screen button on a ringing call. */
    fun screen(call: CallId)

    /** The Take message button on a ringing call. */
    fun takeMessage(call: CallId)

    /** The user takes the call from the assistant. */
    fun answer(call: CallId)

    fun hangUp(call: CallId)

    fun reportSpam(call: CallId)

    fun reply(call: CallId, reply: Reply)

    /** Speaks a custom typed TTS response into a screened call. */
    fun sayCustom(call: CallId, text: String): Boolean = false

    /** Why nothing can be typed to [call] now, or null when it can. */
    fun typingRefusal(call: CallId): TypeRefusal?

    fun type(call: CallId, text: String): TypeResult

    /** Stops a typed line that waits or is being said. */
    fun cancelTyped(line: LineId)
}
