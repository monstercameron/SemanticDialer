// The call controls of the app's own screens and notifications. While the assistant has a call,
// Answer, unmute and Hang up go to the assistant.

package dev.smartdialer.assistant

import dev.smartdialer.domain.telecom.ActionResult
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.domain.telecom.TelecomGateway
import dev.smartdialer.model.CallId

/**
 * What a call control asks of the assistant first. Each function returns true when the assistant
 * has dealt with the press, and false when the phone is to be asked as usual. Main thread only.
 */
internal interface AssistantControls {
    /** Answer: the user takes the call from the assistant. */
    fun onAnswer(call: CallId): Boolean

    /** Hang up on a call that is under way. */
    fun onHangUp(call: CallId): Boolean

    /** Decline on a ringing call, which may take a message instead. */
    fun onDecline(call: CallId): Boolean

    /** The microphone was asked to be turned on. */
    fun onUnmute(): Boolean
}

/**
 * [phone] as the user's own controls see it. The assistant itself is given [phone], never this.
 * Whatever goes wrong with the assistant, the press reaches the phone.
 */
internal class AssistantGateway(private val phone: TelecomGateway, private val controls: () -> AssistantControls?) :
    TelecomGateway by phone {
    override fun send(id: CallId, action: CallAction): ActionResult {
        val handled = when (action) {
            CallAction.Answer -> asked { it.onAnswer(id) }
            CallAction.Reject -> asked { it.onDecline(id) }
            CallAction.End -> asked { it.onHangUp(id) }
            else -> false
        }
        return if (handled) ActionResult.Requested else phone.send(id, action)
    }

    override fun setMuted(muted: Boolean): ActionResult =
        if (!muted && asked { it.onUnmute() }) ActionResult.Requested else phone.setMuted(muted)

    @Suppress("TooGenericExceptionCaught")
    private fun asked(request: (AssistantControls) -> Boolean): Boolean = try {
        controls()?.let(request) == true
    } catch (_: RuntimeException) {
        false
    }
}
