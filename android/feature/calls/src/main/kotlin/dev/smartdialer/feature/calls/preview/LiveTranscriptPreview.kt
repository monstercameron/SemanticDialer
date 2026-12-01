package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.NoCall
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.ui.CallSize
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.model.LineId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.fold.FoldPanes
import dev.smartdialer.ui.fold.FoldSplit
import dev.smartdialer.ui.fold.offHinge
import dev.smartdialer.ui.fold.rememberFoldArea
import dev.smartdialer.ui.nav.Navigator

/** Everything the live transcript page draws and does. */
internal class LiveTranscript(
    val caller: CallerView,
    val recording: RecordingUi,
    /** The words heard so far. Shown only while recording is on. */
    val heard: List<TranscriptLine>,
    /** The lines typed to be spoken into the call. */
    val typed: List<TranscriptLine>,
    val draft: String,
    val onDraft: (String) -> Unit,
    val onSpeak: () -> Unit,
    val onBack: () -> Unit,
    val onEnd: () -> Unit,
    /** Typed words can be spoken into the call. */
    val canSpeak: Boolean = true,
    /** Why no more words are coming, or null. */
    val problem: String? = null,
    /**
     * For a real call: what to say under each typed line, by its id, in place of a time. A line
     * spoken in full has no entry. Null for the sample.
     */
    val typedStates: Map<LineId, String>? = null,
    /** Why nothing can be typed now, or why the last line was not taken, or null. */
    val speakNotice: String? = null,
    /** Stops the typed lines that wait or are being said, or null when there are none. */
    val onStopTyped: (() -> Unit)? = null,
)

/** Read the call as text, and type to speak into it. Text appears only while recording is on. */
@Composable
internal fun LiveTranscriptPreview(
    navigator: Navigator,
    preview: PreviewViewModel,
    model: CallViewModel,
    modifier: Modifier = Modifier,
) {
    val view by model.view.collectAsState()
    val names by preview.support.names.collectAsState()
    val front = view.front
    if (front == null) {
        NoCall(modifier)
        return
    }
    val person = front.number?.let { names[it]?.person }
    val lines by remember(person) { preview.notes.transcript(person) }.collectAsState(emptyList())
    var draft by rememberSaveable(front.id.value) { mutableStateOf("") }
    val now = callTime(view)
    val transcript = LiveTranscript(
        caller = front,
        recording = view.recording,
        heard = lines.filter { it.at < PREVIEW_LINES_UNTIL },
        typed = preview.spoken,
        draft = draft,
        onDraft = { draft = it },
        onSpeak = { if (preview.speak(draft, now)) draft = "" },
        onBack = navigator::returnToCall,
        onEnd = { model.end(front.id) },
    )
    LiveTranscriptScreen(transcript, modifier)
}

/** The name a speaker of the transcript is shown with: a person's first name where there is one. */
internal fun firstName(title: CallTitle): String? = (title as? CallTitle.Named)?.name?.substringBefore(' ')

@Composable
internal fun LiveTranscriptScreen(transcript: LiveTranscript, modifier: Modifier = Modifier) {
    val fold = rememberFoldArea()
    CallSurface(modifier) {
        Box(Modifier.fillMaxSize().then(fold.tracking), propagateMinConstraints = true) {
            // Held like a book, the two columns go on the two sides of the hinge. Standing half
            // open, the whole page stays on one side, so that opening the keyboard never moves the
            // field being typed in to another part of the page.
            val book = fold.split?.takeIf { it.vertical }
            if (book != null) {
                FoldedTranscript(book, transcript)
            } else {
                WholeTranscript(transcript, Modifier.fillMaxSize().offHinge())
            }
        }
    }
}

/** One column, or two where the page is wide. */
@Composable
private fun WholeTranscript(transcript: LiveTranscript, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val size = CallSize(maxWidth, maxHeight)
        if (size.wide) {
            // The caller on the left, the words and the typing field on the right.
            Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    TranscriptHeader(transcript)
                }
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(size.gap)) {
                    TranscriptLines(transcript, Modifier.weight(1f).fillMaxWidth())
                    Typing(transcript)
                }
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(size.padding),
                verticalArrangement = Arrangement.spacedBy(size.gap),
            ) {
                TranscriptHeader(transcript)
                TranscriptLines(transcript, Modifier.weight(1f).fillMaxWidth())
                Typing(transcript)
            }
        }
    }
}

/** The caller on one side of the hinge, the words and the typing field on the other. */
@Composable
private fun FoldedTranscript(split: FoldSplit, transcript: LiveTranscript) {
    FoldPanes(
        split,
        Modifier.fillMaxSize(),
        first = {
            Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) { TranscriptHeader(transcript) }
        },
        second = {
            BoxWithConstraints {
                val size = CallSize(maxWidth, maxHeight)
                Column(
                    Modifier.fillMaxSize().padding(size.padding),
                    verticalArrangement = Arrangement.spacedBy(size.gap),
                ) {
                    TranscriptLines(transcript, Modifier.weight(1f).fillMaxWidth())
                    Typing(transcript)
                }
            }
        },
    )
}

/** Where words are typed, and why they cannot be. */
@Composable
private fun Typing(transcript: LiveTranscript) {
    transcript.speakNotice?.let { Banner(it, Icons.Rounded.Info, Modifier.announceChanges()) }
    transcript.onStopTyped?.let {
        ActionButton(stringResource(R.string.calls_typing_stop), it, icon = Icons.Rounded.Stop)
    }
    if (transcript.canSpeak) SpeakBar(transcript)
}
