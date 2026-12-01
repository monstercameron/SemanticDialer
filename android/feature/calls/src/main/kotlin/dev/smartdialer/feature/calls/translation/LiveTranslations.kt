// Live call translation (F085) as the call screen sees it. What may be translated follows the
// captions, whose rules are in `core:domain`, never here.

package dev.smartdialer.feature.calls.translation

import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.LanguagePair
import dev.smartdialer.model.CallId
import kotlinx.coroutines.flow.StateFlow

/** The translation of real calls. Nothing of it is saved. */
interface LiveTranslations {
    /** The choices there are. */
    val choices: List<LanguagePair>

    /** The calls with translation turned on. */
    val translations: StateFlow<Map<CallId, CallTranslation>>

    /** Turns translation of [call] to [pair], or off. It takes effect only while captions are on. */
    fun choose(call: CallId, pair: LanguagePair?)

    /** Translates [text], typed to [call] in the user's language. False when it cannot be taken. */
    fun reply(call: CallId, text: String): Boolean
}
