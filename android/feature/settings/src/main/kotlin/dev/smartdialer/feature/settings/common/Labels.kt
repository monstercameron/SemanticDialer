// The words for the model's choices that several settings pages show.

package dev.smartdialer.feature.settings.common

import androidx.annotation.StringRes
import dev.smartdialer.feature.settings.R
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.SpamCallerAction
import dev.smartdialer.model.UnknownCallerAction

@get:StringRes
internal val AnswerStyle.label: Int
    get() = when (this) {
        AnswerStyle.Swipe -> R.string.settings_answer_swipe
        AnswerStyle.Tap -> R.string.settings_answer_tap
    }

@get:StringRes
internal val UnknownCallerAction.label: Int
    get() = when (this) {
        UnknownCallerAction.Screen -> R.string.settings_screening_screen
        UnknownCallerAction.Ask -> R.string.settings_screening_ask
        UnknownCallerAction.Ring -> R.string.settings_screening_ring
    }

@get:StringRes
internal val SpamCallerAction.label: Int
    get() = when (this) {
        SpamCallerAction.Screen -> R.string.settings_screening_screen
        SpamCallerAction.HangUp -> R.string.settings_screening_hang_up
        SpamCallerAction.Ring -> R.string.settings_screening_ring
    }
