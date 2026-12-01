// Live call translation (F085): tells the translations what the captions of each real call are
// doing and have heard. Consent and its notice are the captions' own: nothing reaches translation
// that captions did not hear under the recording rules.

package dev.smartdialer.recording

import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.CallTranslations
import dev.smartdialer.domain.translation.CaptionGate
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.LanguagePair
import dev.smartdialer.feature.calls.LiveCallWords
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.translation.LiveTranslations
import dev.smartdialer.model.CallId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The [LiveTranslations] of real calls. [theySpeak] is told, on [scope], what captions are to write
 * the other person of a call down in: the chosen language while it can be, and otherwise English.
 * [scope] runs only the watching, never the translating.
 */
internal class LiveTranslating(
    captions: StateFlow<Map<CallId, CaptionsUi>>,
    words: StateFlow<Map<CallId, LiveCallWords>>,
    private val calls: CallTranslations,
    scope: CoroutineScope,
    theySpeak: (CallId, Language) -> Unit = { _, _ -> },
) : LiveTranslations {
    override val choices: List<LanguagePair> get() = calls.choices
    override val translations: StateFlow<Map<CallId, CallTranslation>> get() = calls.translations

    init {
        scope.launch {
            var known = emptySet<CallId>()
            combine(captions, words) { states, heard -> states to heard }.collect { (states, heard) ->
                // A call that is gone is told as one with captions off, which ends its translation.
                for (call in states.keys + known) {
                    val said = heard[call] ?: LiveCallWords()
                    calls.update(call, gateOf(states[call]), said.lines, said.unfinished, said.languages)
                }
                known = states.keys
            }
        }
        scope.launch {
            var told = emptyMap<CallId, Language>()
            calls.translations.collect { all ->
                val now = all.filterValues { it.translatesHeard }.mapValues { it.value.pair.theirs }
                for (call in told.keys + now.keys) {
                    val language = now[call] ?: Language.English
                    if (language != (told[call] ?: Language.English)) theySpeak(call, language)
                }
                told = now
            }
        }
    }

    override fun choose(call: CallId, pair: LanguagePair?) = calls.choose(call, pair)

    override fun reply(call: CallId, text: String): Boolean = calls.reply(call, text)
}

private fun gateOf(captions: CaptionsUi?): CaptionGate = when (captions) {
    null, CaptionsUi.Off -> CaptionGate.Off

    is CaptionsUi.On -> CaptionGate.Hearing

    CaptionsUi.Waiting,
    CaptionsUi.Telling,
    is CaptionsUi.Blocked,
    CaptionsUi.NoticeFailed,
    is CaptionsUi.Paused,
    CaptionsUi.NoModel,
    CaptionsUi.Stopped,
    -> CaptionGate.NotHearing
}
