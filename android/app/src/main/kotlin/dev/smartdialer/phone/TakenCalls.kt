// What has to be put right when Android takes the calls away from the app while they go on.

package dev.smartdialer.phone

/**
 * Whether the microphone has to be turned on as Android takes the calls, in [states], away: the
 * assistant turned it off and a call goes on, which the assistant can then neither speak on nor
 * give back. Without this, whoever has the call next would find it silent.
 */
internal fun mustReturnMicrophone(states: List<Int>, assistantHoldsIt: Boolean): Boolean =
    assistantHoldsIt && states.any { !isOver(it) }
