package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Single-row compact strip shown while live translation is active and the full drawer is collapsed. */
@Composable
internal fun CompactTranslationBar(
    translation: TranslationView,
    onExpand: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = translation.state ?: return
    val colors = MaterialTheme.colorScheme
    val failed = state.status == TranslationStatus.NoModel ||
        state.status == TranslationStatus.LoadFailed ||
        state.status == TranslationStatus.Stopped
    val theirs = languageName(state.pair.theirs)
    val mine = languageName(state.pair.mine)
    val label = when (state.status) {
        TranslationStatus.Waiting -> stringResource(R.string.calls_translation_waiting)
        TranslationStatus.Loading -> stringResource(R.string.calls_translation_loading)
        TranslationStatus.Ready -> "$theirs → $mine"
        TranslationStatus.NoModel -> stringResource(R.string.calls_translation_no_model)
        TranslationStatus.LoadFailed -> stringResource(R.string.calls_translation_load_failed)
        TranslationStatus.Stopped -> stringResource(R.string.calls_translation_stopped)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = if (failed) colors.errorContainer else colors.primaryContainer.copy(alpha = 0.55f),
        contentColor = if (failed) colors.onErrorContainer else colors.onSurface,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onExpand)
                .padding(start = 14.dp, top = 6.dp, end = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                Icons.Rounded.Translate,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (failed) colors.error else colors.primary,
            )
            Text(
                label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (state.takesReplies) {
                AssistChip(
                    onClick = translation.onReply,
                    label = { Text(stringResource(R.string.calls_translation_reply), maxLines = 1) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = colors.surface,
                        labelColor = colors.onSurface,
                    ),
                )
            }
            Icon(
                Icons.Rounded.KeyboardArrowDown,
                contentDescription = stringResource(R.string.calls_translation_title),
                modifier = Modifier.size(20.dp),
                tint = colors.onSurfaceVariant,
            )
        }
    }
}

/** The translation part of the captions panel. */
@Composable
internal fun TranslationControls(
    translation: TranslationView,
    onChosen: (() -> Unit)? = null,
) {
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
                    onClick = {
                        translation.onChoose(translation.choices.getOrNull(index - 1))
                        onChosen?.invoke()
                    },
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

/**
 * Primary translated text in [language] with consistent line height between Pending and Done
 * so arriving translations never cause vertical layout flicker.
 */
@Composable
internal fun TranslatedLine(translation: Translation, language: Language, expanded: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    val style = if (expanded) {
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = 19.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Medium,
            localeList = LocaleList(language.tag),
        )
    } else {
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.Medium,
            localeList = LocaleList(language.tag),
        )
    }
    if (translation is Translation.Done) {
        Text(
            translation.text,
            style = style,
            color = colors.onSurface,
        )
    } else {
        Text(
            translationText(translation),
            style = style.copy(fontWeight = FontWeight.Normal),
            fontStyle = FontStyle.Italic,
            color = colors.onSurfaceVariant,
        )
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
