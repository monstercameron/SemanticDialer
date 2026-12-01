// What counts as the user answering or declining on the call screen: only something done on this
// screen from its start to its end. The decisions are plain code, so they are tested without a phone.

package dev.smartdialer.feature.calls.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/** How far toward an end the handle must be let go to count. */
private const val SWIPE_COMMITS_AT = 0.7f

/** What letting go of the answer handle asks for. */
internal enum class SwipeOutcome { Answer, Decline, Nothing }

/**
 * What a drag that ended with the handle at [offset] of [limit] either way asks for. Nothing comes
 * of a drag that was taken away ([cancelled]), of one while touches are ignored ([enabled] false),
 * or on a page too small for the handle to travel.
 */
internal fun swipeOutcome(offset: Float, limit: Float, cancelled: Boolean, enabled: Boolean): SwipeOutcome = when {
    cancelled || !enabled || limit <= 0f -> SwipeOutcome.Nothing
    offset > limit * SWIPE_COMMITS_AT -> SwipeOutcome.Answer
    offset < -limit * SWIPE_COMMITS_AT -> SwipeOutcome.Decline
    else -> SwipeOutcome.Nothing
}

/**
 * Tells a key pressed and let go here from the end of a press that began somewhere else, such as
 * before the call screen appeared, which asks for nothing.
 */
internal class FreshKeyPress {
    private var down: Any? = null

    /** The key [key] went down; [repeat] counts the repeats of a held key. */
    fun pressed(key: Any, repeat: Int) {
        if (repeat == 0) down = key
    }

    /** True when letting go of [key] completes a press that began here and was not taken away. */
    fun released(key: Any, cancelled: Boolean): Boolean {
        val whole = down == key && !cancelled
        down = null
        return whole
    }

    /** Whatever was held no longer counts. */
    fun forget() {
        down = null
    }
}

private val PRESS_KEYS = setOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Spacebar)

internal val KeyEvent.presses: Boolean get() = key in PRESS_KEYS

/**
 * Lets the key presses that a button would act on reach it only when both ends of the press happen
 * on it. Put it before the button's own modifiers.
 */
internal fun Modifier.freshKeysOnly(press: FreshKeyPress): Modifier = onFocusChanged {
    if (!it.hasFocus) press.forget()
}.onPreviewKeyEvent { event ->
    when {
        !event.presses -> false

        event.type == KeyEventType.KeyDown -> {
            press.pressed(event.key, event.nativeKeyEvent.repeatCount)
            false
        }

        // Taken here, so that the button never hears of the end of someone else's press.
        else -> !press.released(event.key, event.nativeKeyEvent.isCanceled)
    }
}
