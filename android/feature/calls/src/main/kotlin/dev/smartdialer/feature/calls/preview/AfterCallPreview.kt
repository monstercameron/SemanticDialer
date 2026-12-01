package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.Party
import dev.smartdialer.model.StepId
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Everything the after-call page draws and does. */
internal class AfterCall(
    val title: CallTitle,
    val recorded: Boolean,
    /** What is written about the call, or null when nothing is. */
    val notes: CallNotes?,
    val note: String,
    val onNote: (String) -> Unit,
    val onAddStep: (String) -> Unit,
    val onStepDone: (StepId, Boolean) -> Unit,
    val onCallNotes: () -> Unit,
    val onRules: () -> Unit,
    val onDone: () -> Unit,
    /** The caller was marked as likely spam. */
    val spam: Boolean = false,
)

/** Who a saved call was with. */
internal fun titleOf(notes: CallNotes): CallTitle {
    val number = (notes.call.party as? Party.Known)?.number
    val name = notes.call.name
    return when {
        name != null -> CallTitle.Named(name, number)
        number != null -> CallTitle.Number(number)
        else -> CallTitle.Hidden
    }
}

/** Notes once they have been read; [notes] is null when there are none. */
private class Read(val notes: CallNotes?)

/** What is left after a call: summary, next steps and a note, or why there is nothing to show. */
@Composable
internal fun AfterCallPreview(
    navigator: Navigator,
    preview: PreviewViewModel,
    hooks: SampleHooks,
    modifier: Modifier = Modifier,
) {
    val ended = preview.ended
    val routeCall = (LocalRoute.current.destination as? Destination.AfterCall)?.call
    // Opened without a call that just ended, the page shows the one asked for, or the latest.
    val read by remember(ended, routeCall) {
        val person = ended?.person
        val flow = when {
            person != null -> preview.notes.latest(person)
            ended != null -> ended.notes?.let(preview.notes::notes) ?: flowOf(null)
            else -> preview.notes.notes(routeCall)
        }
        flow.map(::Read)
    }.collectAsState(null)
    val notes = (read ?: return).notes
    val recorded = ended?.recorded ?: true
    val shown = notes?.id?.takeIf { recorded }
    LaunchedEffect(shown) { hooks.showEndedCall(shown) }

    val party = ended?.party ?: notes?.call?.party ?: Party.Hidden
    val person = ended?.person ?: (party as? Party.Known)?.person
    val editor = remember(ended, person) {
        preview.notes.editor(NoteTarget(if (person == null) notes?.id else null, person, party))
    }
    val state = AfterCall(
        title = ended?.title ?: notes?.let(::titleOf) ?: CallTitle.Hidden,
        recorded = recorded,
        notes = notes,
        note = editor.text,
        onNote = editor::change,
        onAddStep = { text -> notes?.let { preview.notes.addStep(it.id, text) } },
        onStepDone = { step, done -> notes?.let { preview.notes.setStepDone(it.id, step, done) } },
        onCallNotes = { navigator.open(Destination.CallNotes(notes?.id)) },
        onRules = { navigator.open(Page.RecordingRules) },
        onDone = {
            preview.done()
            navigator.switchTab(Page.Home)
        },
        spam = ended?.spam == true,
    )
    AfterCallScreen(state, modifier)
}
