package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.LanguagePair
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.domain.translation.TranslationStatus
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ActionButton

/** Translation of the call in front: the choices, what it is doing and the way to type a reply. */
@Immutable
internal class TranslationView(
    val choices: List<LanguagePair>,
    /** Null while it is off. */
    val state: CallTranslation?,
    val onChoose: (LanguagePair?) -> Unit,
    /** Opens the page for typing a reply. */
    val onReply: () -> Unit,
)

/** Whether a reply can be asked for. */
internal val CallTranslation.takesReplies: Boolean
    get() = status == TranslationStatus.Loading || status == TranslationStatus.Ready

/** The translation part of the captions panel. */
@Composable
internal fun TranslationControls(translation: TranslationView) {
    val state = translation.state
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            stringResource(R.string.calls_translation_title),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
        )
        val off = stringResource(R.string.calls_translation_off)
        val options = listOf(off) +
            translation.choices.map { stringResource(R.string.calls_translation_they_speak, languageName(it.theirs)) }
        // The first option, off, stands before the choices.
        val selected = translation.choices.indexOf(state?.pair) + 1
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEachIndexed { index, label ->
                val isSelected = index == selected
                FilterChip(
                    selected = isSelected,
                    onClick = { translation.onChoose(translation.choices.getOrNull(index - 1)) },
                    label = { Text(label) },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
        if (state != null) {
            TranslationState(state)
            if (state.takesReplies) {
                ActionButton(
                    stringResource(R.string.calls_translation_reply),
                    translation.onReply,
                    Modifier.fillMaxWidth(),
                    icon = Icons.Rounded.Translate,
                )
            }
        }
    }
}

/** What translation is doing, and what it cannot do. A screen reader hears it when it changes. */
@Composable
internal fun TranslationState(state: CallTranslation) {
    Column(Modifier.announceChanges().semantics(mergeDescendants = true) {}) {
        val theirs = languageName(state.pair.theirs)
        val mine = languageName(state.pair.mine)
        val failed = state.status == TranslationStatus.NoModel ||
            state.status == TranslationStatus.LoadFailed ||
            state.status == TranslationStatus.Stopped
        Text(
            when (state.status) {
                TranslationStatus.Waiting -> stringResource(R.string.calls_translation_waiting)

                TranslationStatus.Loading -> stringResource(R.string.calls_translation_loading)

                TranslationStatus.Ready -> if (state.translatesHeard) {
                    stringResource(R.string.calls_translation_on, mine, theirs)
                } else {
                    stringResource(R.string.calls_translation_on_replies, theirs)
                }

                TranslationStatus.NoModel -> stringResource(R.string.calls_translation_no_model)

                TranslationStatus.LoadFailed -> stringResource(R.string.calls_translation_load_failed)

                TranslationStatus.Stopped -> stringResource(R.string.calls_translation_stopped)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )
        if (!state.translatesHeard) {
            Text(
                stringResource(R.string.calls_translation_not_heard, theirs),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        } else if (state.pair.theirs != Language.English) {
            Text(
                stringResource(R.string.calls_translation_in_stretches, theirs),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Text(
            stringResource(R.string.calls_translation_keep_nothing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Under a heard line: its translation, in [language], or why there is none. */
@Composable
internal fun TranslatedLine(translation: Translation, language: Language) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp)
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(
                    if (translation is Translation.Done) colors.primary else colors.outlineVariant,
                    RoundedCornerShape(2.dp),
                ),
        )
        if (translation is Translation.Done) {
            Text(
                translation.text,
                // So that a screen reader says it in its own language.
                style = MaterialTheme.typography.titleLarge.copy(localeList = LocaleList(language.tag)),
                color = colors.primary,
            )
        } else {
            Text(
                translationText(translation),
                style = MaterialTheme.typography.bodyMedium,
                fontStyle = FontStyle.Italic,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

/** A translation in words: the text itself, or what became of it. */
@Composable
internal fun translationText(translation: Translation): String = when (translation) {
    Translation.Pending -> stringResource(R.string.calls_translation_pending)
    Translation.Skipped -> stringResource(R.string.calls_translation_skipped)
    Translation.Failed -> stringResource(R.string.calls_translation_failed)
    is Translation.Done -> translation.text
}

@Composable
internal fun languageName(language: Language): String = stringResource(
    when (language) {
        Language.English -> R.string.calls_translation_english
        Language.Spanish -> R.string.calls_translation_spanish
    },
)
