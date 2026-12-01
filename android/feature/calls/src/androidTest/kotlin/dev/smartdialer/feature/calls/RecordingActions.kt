package dev.smartdialer.feature.calls

import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallId
import dev.smartdialer.model.SimId

/** [CallActions] that only keep what was asked. */
internal class RecordingActions : CallActions {
    val asked = mutableListOf<String>()

    private fun ask(what: String) {
        asked += what
    }

    override fun answer(call: CallId) = ask("answer ${call.value}")

    override fun decline(call: CallId) = ask("decline ${call.value}")

    override fun replyWithText(call: CallId, message: String): Boolean {
        ask("reply ${call.value} $message")
        return true
    }

    override fun end(call: CallId) = ask("end ${call.value}")

    override fun toggleMute() = ask("mute")

    override fun toggleSpeaker() = ask("speaker")

    override fun toggleHold(call: CallId) = ask("hold ${call.value}")

    override fun swap(call: CallId) = ask("swap ${call.value}")

    override fun merge(call: CallId) = ask("merge ${call.value}")

    override fun separate(member: CallId) = ask("separate ${member.value}")

    override fun sendTone(call: CallId, key: Char) = ask("tone ${call.value} $key")

    override fun setRoute(route: AudioRouteId) = ask("route ${route.value}")

    override fun chooseSim(call: CallId, sim: SimId) = ask("sim ${call.value} ${sim.value}")

    override fun continuePostDial(call: CallId, proceed: Boolean) = ask("pause ${call.value} $proceed")

    override fun toggleRecording(call: CallId) = ask("record ${call.value}")

    override fun requestText(call: CallId) = ask("text request ${call.value}")

    override fun answerTextRequest(call: CallId, accept: Boolean) = ask("text answer ${call.value} $accept")

    override fun stopText(call: CallId) = ask("text stop ${call.value}")

    override fun sendText(call: CallId, text: String): Boolean {
        ask("text type ${call.value} $text")
        return true
    }
}
