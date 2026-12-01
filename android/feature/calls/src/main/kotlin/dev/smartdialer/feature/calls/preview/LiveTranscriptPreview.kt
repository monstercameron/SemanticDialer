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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.NoCall
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.ui.CallSize
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.model.TranscriptLine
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
    CallSurface(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val size = CallSize(maxWidth, maxHeight)
            if (size.wide) {
                // The caller on the left, the words and the typing field on the right.
                Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        TranscriptHeader(transcript)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(size.gap)) {
                        TranscriptLines(transcript, Modifier.weight(1f).fillMaxWidth())
                        if (transcript.canSpeak) SpeakBar(transcript)
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(size.padding),
                    verticalArrangement = Arrangement.spacedBy(size.gap),
                ) {
                    TranscriptHeader(transcript)
                    TranscriptLines(transcript, Modifier.weight(1f).fillMaxWidth())
                    if (transcript.canSpeak) SpeakBar(transcript)
                }
            }
        }
    }
}
