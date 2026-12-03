package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.LocalCallWork
import dev.smartdialer.feature.records.LocalSummaryLabels
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.OnPageHidden
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.PrivateCopies
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.ManageCustomLabelsDialog
import dev.smartdialer.feature.records.common.SummaryLabelEditorDialog
import dev.smartdialer.feature.records.common.SummaryLabelPills
import dev.smartdialer.feature.records.common.UndoBar
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
internal fun CallNotesScreen(
    viewModel: CallNotesViewModel,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val inFront = navigator.current == Page.CallNotes
    LaunchedEffect(viewModel, inFront) { viewModel.setFront(inFront) }
    OnPageHidden(viewModel, viewModel::hidden)
    val shown = (state.load as? Load.Ready)?.value
    val call = shown as? NotesShown.Call
    val formats = rememberFormats()
    val still = rememberAnimationsRemoved()
    val page = call?.let {
        // Each call keeps its own way of being looked at, and its own place in the lists.
        key(it.id.value) {
            val view = rememberSaveable(saver = CallNotesViewState.Saver) { CallNotesViewState() }
            NotesPage(
                shown = it,
                view = view,
                model = viewModel,
                navigator = navigator,
                options = options,
                capability = state.capability,
                formats = formats,
                name = it.who.label(formats.numbers),
                still = still,
            )
        }
    }

    // Words copied by hand from these notes are marked private too.
    PrivateCopies {
        NotesPane(viewModel, navigator, options, state, page, modifier)
    }
}

/** The top bar and, below it, the notes or why there are none. */
@Composable
private fun NotesPane(
    viewModel: CallNotesViewModel,
    navigator: Navigator,
    options: PageOptions,
    state: CallNotesState,
    page: NotesPage?,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        // In short panes the player scrolls away so the text has room. The keyboard also makes the
        // pane shorter; the layout is held while it is up so the field being typed in stays put.
        val tall = maxHeight >= 560.dp
        val keyboardUp = isKeyboardUp()
        val held = remember { booleanArrayOf(tall) }
        if (!keyboardUp) held[0] = tall
        val sticky = held[0]

        Column(Modifier.fillMaxSize()) {
            DialerTopBar(
                page?.name ?: stringResource(R.string.records_notes_title),
                // Above the list, so that a line scrolled up behind it is not taken to cover its buttons.
                modifier = Modifier.zIndex(1f),
                onBack = if (navigator.canGoBack) navigator::back else null,
            ) {
                if (page != null) NotesActions(page)
            }
            DiscardResult(viewModel)
            val summaryLabels = LocalSummaryLabels.current
            if (page != null && summaryLabels != null) {
                val labels = summaryLabels.callLabels.collectAsStateWithLifecycle().value[page.call].orEmpty()
                val customLabels = summaryLabels.customLabels.collectAsStateWithLifecycle().value
                val customIds = summaryLabels.callCustomLabels.collectAsStateWithLifecycle().value[page.call].orEmpty()
                var editingLabels by remember(page.call) { mutableStateOf(false) }
                var managingLabels by remember(page.call) { mutableStateOf(false) }
                SummaryLabelPills(
                    labels = labels,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    customLabels = customLabels,
                    customLabelIds = customIds,
                    onEdit = { editingLabels = true },
                )
                if (editingLabels) {
                    SummaryLabelEditorDialog(
                        current = labels,
                        currentCustomIds = customIds,
                        customLabels = customLabels,
                        onSave = { builtIn, custom ->
                            summaryLabels.setCallLabels(page.call, builtIn, custom)
                            editingLabels = false
                        },
                        onManageCustomLabels = {
                            editingLabels = false
                            managingLabels = true
                        },
                        onDismiss = { editingLabels = false },
                    )
                }
                if (managingLabels) {
                    ManageCustomLabelsDialog(
                        customLabels = customLabels,
                        onAdd = summaryLabels::addCustomLabel,
                        onRemove = summaryLabels::removeCustomLabel,
                        onDismiss = { managingLabels = false },
                    )
                }
            }
            val work = LocalCallWork.current
            if (page != null && wide) work?.invoke(page.call)
            val body = Modifier.weight(1f)
            when {
                page != null -> key(page.call.value) {
                    if (wide) WideNotes(page, sticky, body) else NarrowNotes(page, sticky, body)
                }

                else -> ReadableList(body) {
                    item(key = "sample") { SampleLabel(options) }
                    when (val load = state.load) {
                        Load.Failed -> item(key = "failed") { FailedRow(viewModel::retry) }

                        is Load.Ready -> item(key = "missing") {
                            (load.value as? NotesShown.Missing)?.let {
                                MissingNotes(it, state.capability, viewModel, navigator, options)
                            }
                        }

                        Load.Loading -> item(key = "loading") { LoadingRow() }
                    }
                }
            }
            if (page != null) RemovalBar(page)
        }
    }
}

/** No notes to show: why, and what can be done about it. */
@Composable
private fun MissingNotes(
    missing: NotesShown.Missing,
    capability: NotesCapability,
    viewModel: CallNotesViewModel,
    navigator: Navigator,
    options: PageOptions,
) {
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        if (capability.summaries != CapabilityState.Available) {
            FeatureNotice(FeatureId.Summaries, capability.summaries, Page.CallNotes, navigator, options)
        }
        val enabled = capability.summaries != CapabilityState.NotEnabled
        // A feature that is switched off has no notes to call missing.
        if (enabled || missing.call != null) {
            SegmentedGroup {
                ListRow(
                    stringResource(
                        if (missing.call == null) R.string.records_notes_none else R.string.records_notes_missing,
                    ),
                    icon = Icons.Rounded.Description,
                )
            }
        }
        if (enabled && missing.canStart) {
            ActionButton(
                stringResource(R.string.records_notes_start),
                onClick = viewModel::startNotes,
                modifier = Modifier.fillMaxWidth(),
                size = ActionSize.Medium,
            )
        }
        notice?.let { StatusLine(noticeText(it)) }
    }
}

@Composable
private fun RemovalBar(page: NotesPage) {
    val removed by page.editor.removed.collectAsStateWithLifecycle()
    val removal = removed?.takeIf { it.call == page.call } ?: return
    UndoBar(
        stringResource(
            when (removal) {
                is Removal.Moment -> R.string.records_yours_removed
                is Removal.Tag -> R.string.records_tag_removed
                is Removal.Step -> R.string.records_steps_removed
                is Removal.Point -> R.string.records_summary_removed
            },
        ),
        page.editor::undo,
    )
}

/** Whether the keyboard is up. It changes only then, not at each frame of the keyboard's movement. */
@Composable
private fun isKeyboardUp(): Boolean {
    val keyboard = WindowInsets.ime
    val density = LocalDensity.current
    val up by remember(keyboard, density) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    return up
}
