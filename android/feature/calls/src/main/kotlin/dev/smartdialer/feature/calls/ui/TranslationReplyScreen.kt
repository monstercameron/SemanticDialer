@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.assistant.LONGEST_TYPED_LINE
import dev.smartdialer.domain.assistant.TypeRefusal
import dev.smartdialer.domain.assistant.TypedStatus
import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.ReplyTranslation
import dev.smartdialer.domain.translation.SPOKEN_LANGUAGES
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.assistant.typeRefusalText
import dev.smartdialer.feature.calls.assistant.typedStatusText
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.autoFocusKeyboard
import dev.smartdialer.ui.fold.offHinge

/** Speaking a translated reply into the call, under the rules of type-to-speak. */
@Immutable
internal class ReplySpeech(
    /** Why nothing can be spoken into the call now, or null when it can. */
    val refusal: TypeRefusal?,
    /** What became of the shown reply, if it was asked to be spoken. */
    val status: TypedStatus?,
    /** Speaks the text. Null where nothing can speak into calls. */
    val onSpeak: ((String) -> Unit)?,
    val onStop: () -> Unit,
)

/**
 * Typing a reply in the user's language and reading it in the other person's. It is spoken into the
 * call only when asked, and only in a language the voice can say.
 */
@Composable
internal fun TranslationReplyScreen(
    call: CallerView,
    translation: CallTranslation,
    speech: ReplySpeech,
    /** Asks for a translation. False when it cannot be taken now. */
    onTranslate: (String) -> Boolean,
    onBack: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by rememberSaveable(call.id.value) { mutableStateOf("") }
    var refused by rememberSaveable(call.id.value) { mutableStateOf(false) }
    val tooLong = draft.trim().length > LONGEST_TYPED_LINE

    fun translate() {
        if (draft.isNotBlank() && !tooLong) refused = !onTranslate(draft)
    }
    CallSurface(modifier) {
        Box(Modifier.fillMaxSize().offHinge().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 600.dp)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CallPageHeader(
                    call,
                    stringResource(R.string.calls_translation_reply),
                    stringResource(R.string.calls_translation_back_description),
                    onBack,
                    onEnd,
                )
                TranslationState(translation)
                Text(
                    stringResource(
                        R.string.calls_translation_write,
                        languageName(translation.pair.mine),
                        languageName(translation.pair.theirs),
                    ),
                    style = MaterialTheme.typography.bodyLarge,
                )
                TextField(
                    draft,
                    {
                        draft = it
                        refused = false
                    },
                    Modifier.fillMaxWidth().autoFocusKeyboard(),
                    label = { Text(stringResource(R.string.calls_translation_field)) },
                    isError = tooLong,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { translate() }),
                )
                if (tooLong) Notice(stringResource(R.string.calls_typing_too_long))
                if (refused) Notice(stringResource(R.string.calls_translation_not_now))
                if (translation.takesReplies) {
                    ActionButton(
                        stringResource(R.string.calls_translation_action),
                        ::translate,
                        Modifier.fillMaxWidth(),
                        icon = Icons.Rounded.Translate,
                    )
                }
                translation.reply?.let { Reply(it, translation, speech) }
            }
        }
    }
}

@Composable
private fun Notice(text: String) = Banner(text, Icons.Rounded.Info, Modifier.fillMaxWidth().announceChanges())

/** The latest reply, what it says in the other language, and speaking it. */
@Composable
private fun Reply(reply: ReplyTranslation, translation: CallTranslation, speech: ReplySpeech) {
    val theirs = translation.pair.theirs
    val result = reply.result
    Column(Modifier.announceChanges(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.calls_translation_of, reply.source),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            if (result == Translation.Failed) {
                stringResource(R.string.calls_translation_reply_failed)
            } else {
                translationText(result)
            },
            style = if (result is Translation.Done) {
                MaterialTheme.typography.headlineSmall.copy(localeList = LocaleList(theirs.tag))
            } else {
                MaterialTheme.typography.bodyLarge
            },
        )
    }
    if (result !is Translation.Done) return
    val speak = speech.onSpeak
    when {
        theirs !in SPOKEN_LANGUAGES -> Notice(stringResource(R.string.calls_translation_cannot_speak))
        speak == null -> Notice(stringResource(R.string.calls_translation_no_speech))
        else -> Speaking(result.text, speech, speak)
    }
}

/** The button that speaks [text], or why it cannot be spoken, and what became of it. */
@Composable
private fun Speaking(text: String, speech: ReplySpeech, speak: (String) -> Unit) {
    speech.status?.let { Notice(typedStatusText(it) ?: stringResource(R.string.calls_translation_spoken)) }
    val refusal = speech.refusal
    if (speech.status == TypedStatus.Waiting || speech.status == TypedStatus.Speaking) {
        ActionButton(
            stringResource(R.string.calls_typing_stop),
            speech.onStop,
            Modifier.fillMaxWidth(),
            icon = Icons.Rounded.Stop,
        )
    } else if (refusal != null) {
        Notice(typeRefusalText(refusal))
    } else {
        ActionButton(
            stringResource(R.string.calls_translation_speak),
            { speak(text) },
            Modifier.fillMaxWidth(),
            icon = Icons.Rounded.RecordVoiceOver,
        )
        Text(
            stringResource(R.string.calls_translation_speak_keeps),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
