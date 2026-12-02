@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.domain.translation.CallTranslation
import dev.smartdialer.domain.translation.Language
import dev.smartdialer.domain.translation.Translation
import dev.smartdialer.feature.calls.LiveCallWords
import dev.smartdialer.feature.calls.LiveWordsProblem
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.captions.CaptionsUi
import dev.smartdialer.feature.calls.preview.firstName
import dev.smartdialer.feature.calls.recording.RecordingPause
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ToggleControl
import dev.smartdialer.ui.format.isolate
import kotlinx.coroutines.flow.StateFlow

/** How many of the latest lines the panel holds. The live transcript has all of them. */
private const val LINES_SHOWN = 40

/** Captions of the call in front: what to show, the words as they come, and the button. */
@Immutable
internal class CaptionsView(
    val ui: CaptionsUi,
    /** The words of each call. Only the panel follows them, so that a word redraws nothing else. */
    val words: StateFlow<Map<CallId, LiveCallWords>>,
    /** Translation of the words. Null where there is none. */
    val translation: TranslationView? = null,
    val onToggle: () -> Unit,
) {
    val on: Boolean get() = ui != CaptionsUi.Off
}

/** The captions switch of a call screen. */
@Composable
internal fun CaptionsButton(captions: CaptionsView) {
    ToggleControl(
        Icons.Rounded.ClosedCaption,
        stringResource(R.string.calls_captions),
        captions.on,
        captions.onToggle,
        Modifier.fillMaxWidth(),
        horizontal = true,
    )
}

/**
 * The captions of [call], which stay on the call screen while they are on: what they are doing,
 * whether anything is kept, and the latest words in large text. A screen reader hears the state when
 * it changes and each finished line of the other person.
 */
@Composable
internal fun CaptionsPanel(captions: CaptionsView, call: CallerView, size: CallSize, modifier: Modifier = Modifier) {
    val all by captions.words.collectAsState()
    val words = all[call.id] ?: LiveCallWords()
    val colors = MaterialTheme.colorScheme
    val them = firstName(call.title)?.let { isolate(it) } ?: stringResource(R.string.calls_transcript_caller)
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceBright,
        contentColor = colors.onSurface,
    ) {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val active = captions.ui as? CaptionsUi.On
                if (active != null) {
                    val dotColor = if (active.recording) {
                        colors.error
                    } else {
                        LocalCallColors.current.call
                    }
                    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                }
                Text(
                    stringResource(R.string.calls_captions_title),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
            Column(Modifier.announceChanges().semantics(mergeDescendants = true) {}) {
                Text(statusText(captions.ui), style = MaterialTheme.typography.bodyMedium)
                val saved = (captions.ui as? CaptionsUi.On)?.recording == true
                Text(
                    stringResource(if (saved) R.string.calls_captions_saved else R.string.calls_captions_keep_nothing),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                words.problem?.let {
                    Text(problemText(it), style = MaterialTheme.typography.bodyMedium, color = colors.error)
                }
            }
            val translation = captions.translation?.state
            if (words.lines.isNotEmpty()) {
                Lines(
                    lines = words.lines.takeLast(LINES_SHOWN),
                    unfinished = words.unfinished,
                    languages = words.languages,
                    them = them,
                    size = size,
                    translation = translation,
                )
            }
            // The user's own words are not read back to them, and unfinished ones would never stop.
            val latest = words.lines.lastOrNull { it.speaker != Speaker.Me && it.id !in words.unfinished }
            Announcement(if (latest == null) "" else lineText(latest, them))
            Announcement(latestTranslation(words.lines, translation))
            captions.translation?.let {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))
                TranslationControls(it)
            }
        }
    }
}

/** The latest translation there is, or the latest line that got none, for a screen reader. */
@Composable
private fun latestTranslation(lines: List<TranscriptLine>, translation: CallTranslation?): String {
    if (translation == null) return ""
    val latest = lines.asReversed().firstNotNullOfOrNull { line ->
        translation.lines[line.id]?.takeUnless { it == Translation.Pending }
    } ?: return ""
    return stringResource(R.string.calls_translation_announced, translationText(latest))
}

@Composable
private fun Lines(
    lines: List<TranscriptLine>,
    unfinished: Set<LineId>,
    languages: Map<LineId, Language>,
    them: String,
    size: CallSize,
    translation: CallTranslation?,
) {
    val scroll = rememberScrollState()
    // The newest words stay in view.
    LaunchedEffect(lines.last(), translation?.lines, scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    Column(
        Modifier.fillMaxWidth().heightIn(max = if (size.tight) 120.dp else 220.dp).verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        lines.forEach { line ->
            if (line.isGap) {
                Text(
                    line.shownText,
                    style = MaterialTheme.typography.bodyLarge,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val isInterim = line.id in unfinished
                val style = MaterialTheme.typography.headlineSmall
                // So that a screen reader says a line in the language it is in.
                val locale = languages[line.id]?.let { LocaleList(it.tag) }
                Text(
                    lineText(line, them),
                    style = if (locale == null) style else style.copy(localeList = locale),
                    fontStyle = if (isInterim) FontStyle.Italic else FontStyle.Normal,
                    color = if (isInterim) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                if (translation != null) {
                    translation.lines[line.id]?.let { TranslatedLine(it, translation.pair.mine) }
                }
            }
        }
    }
}

/** A line with who said it. A mark of missed speech stands alone. */
@Composable
private fun lineText(line: TranscriptLine, them: String): String {
    if (line.isGap) return line.shownText
    val speaker = when (line.speaker) {
        Speaker.Me -> stringResource(R.string.calls_transcript_you)
        Speaker.Them -> them
        Speaker.Assistant -> stringResource(R.string.calls_transcript_assistant)
    }
    return stringResource(R.string.calls_captions_line, speaker, line.shownText)
}

@Composable
private fun problemText(problem: LiveWordsProblem): String = stringResource(
    when (problem) {
        LiveWordsProblem.ModelMissing -> R.string.calls_captions_no_model
        LiveWordsProblem.Failed -> R.string.calls_captions_no_words
        LiveWordsProblem.LanguageModelMissing -> R.string.calls_captions_language_no_model
        LiveWordsProblem.LanguageFailed -> R.string.calls_captions_language_failed
    },
)

@Composable
private fun statusText(ui: CaptionsUi): String = when (ui) {
    CaptionsUi.Off -> ""

    CaptionsUi.Waiting -> stringResource(R.string.calls_captions_waiting)

    CaptionsUi.Telling -> stringResource(R.string.calls_captions_telling)

    is CaptionsUi.On -> stringResource(
        when {
            ui.recording -> R.string.calls_captions_on_recording
            ui.noticeGiven -> R.string.calls_captions_on_notice
            else -> R.string.calls_captions_on_no_notice
        },
    )

    is CaptionsUi.Blocked -> stringResource(R.string.calls_captions_blocked, reasonText(ui.reason))

    CaptionsUi.NoticeFailed -> stringResource(R.string.calls_captions_notice_failed)

    is CaptionsUi.Paused -> captionsPauseText(ui.why)

    CaptionsUi.NoModel -> stringResource(R.string.calls_captions_no_model)

    CaptionsUi.Stopped -> stringResource(R.string.calls_captions_stopped)
}

/** Why the other person cannot be heard now. */
@Composable
private fun captionsPauseText(why: RecordingPause): String = when (why) {
    // These say nothing of recording, and fit as they are.
    RecordingPause.ShizukuNotRunning, RecordingPause.ShizukuNotAllowed -> pauseText(why)

    RecordingPause.SavedData -> stringResource(R.string.calls_captions_pause_saved_data)

    RecordingPause.NotTested -> stringResource(R.string.calls_captions_pause_not_tested)

    RecordingPause.OutputNotTested -> stringResource(R.string.calls_captions_pause_output)

    RecordingPause.Testing -> stringResource(R.string.calls_captions_pause_testing)

    RecordingPause.CaptureFailed, RecordingPause.StorageFailed -> stringResource(R.string.calls_captions_stopped)
}
