@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.recording.canToggle
import dev.smartdialer.feature.calls.recording.isRunning
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.model.CallId
import dev.smartdialer.model.LineId
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.a11y.Announcement
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ToggleControl
import dev.smartdialer.ui.fold.offHinge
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
 * Full-screen Live Captions mode for an active call: compact caller header, a spacious
 * full-height captions canvas, collapsible translation controls, and a sleek one-row call dock.
 */
@Composable
internal fun ExpandedCaptionsScreen(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    captions: CaptionsView,
    extras: CallExtras,
    onKeypad: () -> Unit,
    onShowAllControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val all by captions.words.collectAsState()
    val words = all[call.id] ?: LiveCallWords()
    val colors = MaterialTheme.colorScheme
    val them = firstName(call.title)?.let { isolate(it) } ?: stringResource(R.string.calls_transcript_caller)
    val translationView = captions.translation
    val translationActive = translationView?.state != null
    var showTranslation by rememberSaveable { mutableStateOf(false) }

    CallSurface(modifier) {
        Box(Modifier.fillMaxSize().offHinge(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CaptionsTopHeader(
                    call = call,
                    ui = captions.ui,
                    hasTranslation = translationView != null,
                    translationOpen = showTranslation || translationActive,
                    onToggleTranslation = { showTranslation = !showTranslation },
                    onShowAllControls = onShowAllControls,
                    onCloseCaptions = captions.onToggle,
                )

                if (translationView != null) {
                    if (translationActive && !showTranslation) {
                        CompactTranslationBar(
                            translation = translationView,
                            onExpand = { showTranslation = true },
                        )
                    }
                    AnimatedVisibility(
                        visible = showTranslation,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(22.dp),
                            color = colors.surfaceContainerHigh,
                            contentColor = colors.onSurface,
                        ) {
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                                TranslationControls(
                                    translation = translationView,
                                    onChosen = { showTranslation = false },
                                )
                            }
                        }
                    }
                }

                // Spacious, full-height captions canvas
                CaptionsCanvas(
                    ui = captions.ui,
                    words = words,
                    them = them,
                    translation = translationView?.state,
                    expanded = true,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )

                // Preserve legal recording notice visibility if recording is actively telling/on
                val recording = view.recording
                if (recording == RecordingUi.Telling || recording is RecordingUi.On || recording is RecordingUi.CutShort) {
                    RecordingCard(recording, CallSize(360.dp, 800.dp), extras.onRecordingRules)
                }

                // Sleek bottom call dock
                CaptionsCallDock(
                    view = view,
                    call = call,
                    actions = actions,
                    onKeypad = onKeypad,
                )
            }
        }
    }

    // Screen-reader announcements for finalized lines and translations
    val latest = words.lines.lastOrNull { it.speaker != Speaker.Me && it.id !in words.unfinished }
    Announcement(if (latest == null) "" else lineText(latest, them))
    Announcement(latestTranslation(words.lines, translationView?.state))
}

@Composable
private fun CaptionsTopHeader(
    call: CallerView,
    ui: CaptionsUi,
    hasTranslation: Boolean,
    translationOpen: Boolean,
    onToggleTranslation: () -> Unit,
    onShowAllControls: () -> Unit,
    onCloseCaptions: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val active = ui as? CaptionsUi.On
    val saved = active?.recording == true

    Row(
        Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                titleText(call.title),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (active != null) {
                    val dotColor = if (saved) colors.error else LocalCallColors.current.call
                    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                }
                val status = callStatus(call, withSim = true)
                Text(
                    status.shown,
                    Modifier.weight(1f, fill = false).semantics { contentDescription = status.spoken },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (saved) colors.errorContainer else colors.surfaceContainerHigh,
                ) {
                    Text(
                        stringResource(
                            if (saved) R.string.calls_captions_saved_badge else R.string.calls_captions_not_saved_badge,
                        ),
                        Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (saved) colors.onErrorContainer else colors.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }

        if (hasTranslation) {
            FilledTonalIconToggleButton(
                checked = translationOpen,
                onCheckedChange = { onToggleTranslation() },
                colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                    checkedContainerColor = colors.primaryContainer,
                    checkedContentColor = colors.onPrimaryContainer,
                ),
            ) {
                Icon(
                    Icons.Rounded.Translate,
                    contentDescription = stringResource(R.string.calls_translation_title),
                )
            }
        }
        FilledTonalIconButton(
            onClick = onShowAllControls,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ),
        ) {
            Icon(
                Icons.Rounded.Apps,
                contentDescription = stringResource(R.string.calls_captions_controls_description),
            )
        }
        FilledTonalIconButton(
            onClick = onCloseCaptions,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ),
        ) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.calls_captions_close_description),
            )
        }
    }
}

@Composable
private fun CaptionsCallDock(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    onKeypad: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val audio = view.audio
    val recording = view.recording
    val toggleColors = IconButtonDefaults.filledTonalIconToggleButtonColors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        checkedContainerColor = colors.secondaryContainer,
        checkedContentColor = colors.onSecondaryContainer,
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(32.dp),
        color = colors.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconToggleButton(
                checked = audio.muted,
                onCheckedChange = { actions.toggleMute() },
                modifier = Modifier.size(54.dp),
                colors = toggleColors,
            ) {
                Icon(
                    if (audio.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                    contentDescription = stringResource(R.string.calls_control_mute),
                )
            }
            FilledTonalIconToggleButton(
                checked = audio.speakerOn,
                onCheckedChange = { actions.toggleSpeaker() },
                enabled = audio.speakerTarget != null,
                modifier = Modifier.size(54.dp),
                colors = toggleColors,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = stringResource(R.string.calls_control_speaker),
                )
            }
            FilledTonalIconButton(
                onClick = onKeypad,
                modifier = Modifier.size(54.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                ),
            ) {
                Icon(
                    Icons.Rounded.Dialpad,
                    contentDescription = stringResource(R.string.calls_control_keypad),
                )
            }
            FilledTonalIconToggleButton(
                checked = recording.isRunning,
                onCheckedChange = { actions.toggleRecording(call.id) },
                enabled = recording.canToggle,
                modifier = Modifier.size(54.dp),
                colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                    checkedContainerColor = colors.errorContainer,
                    checkedContentColor = colors.onErrorContainer,
                ),
            ) {
                Icon(
                    Icons.Rounded.RadioButtonChecked,
                    contentDescription = stringResource(R.string.calls_control_record),
                )
            }
            FilledIconButton(
                onClick = { actions.end(call.id) },
                modifier = Modifier.size(width = 72.dp, height = 54.dp),
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = colors.error,
                    contentColor = colors.onError,
                ),
            ) {
                Icon(
                    Icons.Rounded.CallEnd,
                    contentDescription = stringResource(R.string.calls_end),
                )
            }
        }
    }
}

/**
 * Compact captions card used on the keypad screen, two-calls screen, or when the user temporarily
 * switches back to the full 8-button control grid while keeping captions active.
 */
@Composable
internal fun CaptionsPanel(
    captions: CaptionsView,
    call: CallerView,
    size: CallSize,
    modifier: Modifier = Modifier,
    onExpand: (() -> Unit)? = null,
) {
    val all by captions.words.collectAsState()
    val words = all[call.id] ?: LiveCallWords()
    val colors = MaterialTheme.colorScheme
    val them = firstName(call.title)?.let { isolate(it) } ?: stringResource(R.string.calls_transcript_caller)
    val translationView = captions.translation
    val translationActive = translationView?.state != null
    var showTranslation by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceBright,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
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
                    val dotColor = if (active.recording) colors.error else LocalCallColors.current.call
                    Box(Modifier.size(8.dp).background(dotColor, CircleShape))
                }
                Text(
                    stringResource(R.string.calls_captions_title),
                    Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                )
                if (translationView != null) {
                    IconButton(
                        onClick = { showTranslation = !showTranslation },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Translate,
                            contentDescription = stringResource(R.string.calls_translation_title),
                            tint = if (showTranslation || translationActive) colors.primary else colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (onExpand != null) {
                    IconButton(onClick = onExpand, modifier = Modifier.size(36.dp)) {
                        Icon(
                            Icons.Rounded.OpenInFull,
                            contentDescription = stringResource(R.string.calls_captions_expand_description),
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            if (words.lines.isEmpty()) {
                CaptionStatusContent(captions.ui, words.problem, compact = true)
            } else {
                words.problem?.let {
                    Text(problemText(it), style = MaterialTheme.typography.bodySmall, color = colors.error)
                }
                CaptionLinesList(
                    lines = words.lines.takeLast(LINES_SHOWN),
                    unfinished = words.unfinished,
                    languages = words.languages,
                    them = them,
                    translation = translationView?.state,
                    expanded = false,
                    modifier = Modifier.fillMaxWidth().heightIn(max = if (size.tight) 130.dp else 220.dp),
                )
            }

            if (translationView != null) {
                if (translationActive && !showTranslation) {
                    CompactTranslationBar(
                        translation = translationView,
                        onExpand = { showTranslation = true },
                    )
                } else if (showTranslation) {
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.4f))
                    TranslationControls(translationView, onChosen = { showTranslation = false })
                }
            }
        }
    }

    val latest = words.lines.lastOrNull { it.speaker != Speaker.Me && it.id !in words.unfinished }
    Announcement(if (latest == null) "" else lineText(latest, them))
    Announcement(latestTranslation(words.lines, translationView?.state))
}

/** The spacious rounded stage that displays live captions or the calm listening/status state. */
@Composable
private fun CaptionsCanvas(
    ui: CaptionsUi,
    words: LiveCallWords,
    them: String,
    translation: CallTranslation?,
    expanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = colors.surfaceContainerLow,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
    ) {
        if (words.lines.isEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                CaptionStatusContent(ui, words.problem, compact = false)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                words.problem?.let {
                    Surface(
                        color = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            problemText(it),
                            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                CaptionLinesList(
                    lines = words.lines.takeLast(LINES_SHOWN),
                    unfinished = words.unfinished,
                    languages = words.languages,
                    them = them,
                    translation = translation,
                    expanded = expanded,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CaptionStatusContent(ui: CaptionsUi, problem: LiveWordsProblem?, compact: Boolean) {
    val colors = MaterialTheme.colorScheme
    val isError = problem != null ||
        ui is CaptionsUi.Blocked ||
        ui == CaptionsUi.NoticeFailed ||
        ui is CaptionsUi.Paused ||
        ui == CaptionsUi.NoModel ||
        ui == CaptionsUi.Stopped
    val active = ui as? CaptionsUi.On

    if (compact) {
        Column(
            Modifier.announceChanges().semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                if (active != null) stringResource(R.string.calls_captions_listening) else statusText(ui),
                style = MaterialTheme.typography.bodyLarge,
                color = if (isError) colors.error else colors.onSurface,
            )
            problem?.let {
                Text(problemText(it), style = MaterialTheme.typography.bodyMedium, color = colors.error)
            }
        }
    } else {
        Column(
            Modifier.announceChanges().semantics(mergeDescendants = true) {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = if (isError) colors.errorContainer else colors.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.ClosedCaption,
                        contentDescription = null,
                        tint = if (isError) colors.onErrorContainer else colors.onPrimaryContainer,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Text(
                if (active != null) stringResource(R.string.calls_captions_listening) else statusText(ui),
                style = if (active != null) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium,
                color = if (isError) colors.error else colors.onSurface,
                textAlign = TextAlign.Center,
            )
            if (problem != null) {
                Text(
                    problemText(problem),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.error,
                    textAlign = TextAlign.Center,
                )
            } else if (active != null) {
                val saved = active.recording
                Text(
                    stringResource(if (saved) R.string.calls_captions_saved else R.string.calls_captions_keep_nothing),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun CaptionLinesList(
    lines: List<TranscriptLine>,
    unfinished: Set<LineId>,
    languages: Map<LineId, Language>,
    them: String,
    translation: CallTranslation?,
    expanded: Boolean,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val lastId = lines.lastOrNull()?.id
    // Smoothly follow new lines only when the user is already near the bottom (never fight manual scroll).
    LaunchedEffect(lines.size, lastId) {
        if (lines.isEmpty()) return@LaunchedEffect
        val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        val nearBottom = listState.layoutInfo.totalItemsCount == 0 || lastVisible >= lines.lastIndex - 2
        if (nearBottom) {
            listState.animateScrollToItem(lines.lastIndex)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier,
        contentPadding = if (expanded) {
            PaddingValues(horizontal = 18.dp, vertical = 14.dp)
        } else {
            PaddingValues(vertical = 4.dp)
        },
    ) {
        itemsIndexed(
            items = lines,
            key = { _, line -> line.id.value },
        ) { index, line ->
            val prev = lines.getOrNull(index - 1)
            val sameSpeaker = prev != null && !prev.isGap && !line.isGap && prev.speaker == line.speaker
            val topGap = when {
                index == 0 -> 0.dp
                sameSpeaker -> if (expanded) 8.dp else 4.dp
                else -> if (expanded) 16.dp else 10.dp
            }
            Box(Modifier.padding(top = topGap).animateContentSize()) {
                if (line.isGap) {
                    Text(
                        line.shownText,
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val isInterim = line.id in unfinished
                    val locale = languages[line.id]?.let { LocaleList(it.tag) }
                    CaptionTurn(
                        line = line,
                        them = them,
                        showSpeaker = !sameSpeaker,
                        isInterim = isInterim,
                        locale = locale,
                        translation = translation?.lines?.get(line.id),
                        translationLanguage = translation?.pair?.mine,
                        expanded = expanded,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaptionTurn(
    line: TranscriptLine,
    them: String,
    showSpeaker: Boolean,
    isInterim: Boolean,
    locale: LocaleList?,
    translation: Translation?,
    translationLanguage: Language?,
    expanded: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    val isMe = line.speaker == Speaker.Me
    val speakerLabel = when (line.speaker) {
        Speaker.Me -> stringResource(R.string.calls_transcript_you)
        Speaker.Them -> them
        Speaker.Assistant -> stringResource(R.string.calls_transcript_assistant)
    }
    val speakerColor = when (line.speaker) {
        Speaker.Me -> colors.secondary
        Speaker.Them -> colors.primary
        Speaker.Assistant -> colors.tertiary
    }
    val hasTranslation = translation != null && translationLanguage != null
    val baseStyle = if (expanded) {
        MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp)
    } else {
        MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp)
    }
    val originalSecondaryStyle = MaterialTheme.typography.bodySmall.copy(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        localeList = locale,
    )
    val textStyle = if (locale == null) baseStyle else baseStyle.copy(localeList = locale)

    val content: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (showSpeaker) {
                Text(
                    speakerLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = speakerColor,
                )
            }
            if (hasTranslation) {
                // When translating, show the user's language as primary and the original neatly muted below.
                TranslatedLine(translation, translationLanguage, expanded = expanded)
                Text(
                    line.shownText,
                    style = originalSecondaryStyle,
                    fontStyle = if (isInterim) FontStyle.Italic else FontStyle.Normal,
                    color = colors.onSurfaceVariant,
                )
            } else {
                Text(
                    line.shownText,
                    style = textStyle,
                    fontStyle = if (isInterim) FontStyle.Italic else FontStyle.Normal,
                    color = if (isInterim) colors.onSurfaceVariant else colors.onSurface,
                )
            }
        }
    }

    if (isMe) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainerHigh,
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                content()
            }
        }
    } else {
        Box(Modifier.fillMaxWidth()) {
            content()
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
