// The ringing a call preview can play, over feature:sound's preview.

package dev.smartdialer.callscreen

import dev.smartdialer.feature.calls.PreviewRing
import dev.smartdialer.feature.calls.PreviewRingState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * [state], [toggle] and [stop] of a player as the preview pages take it. A preview is never heard
 * beside a real call: while [callActive] nothing starts, and what plays is stopped. [scope] runs on
 * the main thread.
 */
internal class CallPreviewRing(
    heard: StateFlow<PreviewRingState>,
    private val play: (PersonId?, PhoneNumber?) -> Unit,
    private val end: () -> Unit,
    private val callActive: StateFlow<Boolean>,
    scope: CoroutineScope,
) : PreviewRing {
    override val state: StateFlow<PreviewRingState> = heard

    init {
        scope.launch { callActive.collect { active -> if (active) end() } }
    }

    override fun toggle(person: PersonId?, number: PhoneNumber?) {
        if (!callActive.value) play(person, number)
    }

    override fun stop() = end()
}
