package dev.smartdialer.feature.calls.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.LocalCallPreviewSupport
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.ui.CallExtras
import dev.smartdialer.feature.calls.ui.CallerArtwork
import dev.smartdialer.feature.calls.ui.IncomingExtras
import dev.smartdialer.feature.calls.ui.rememberElapsed
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.Party
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.regionNameOrNull
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import java.time.Duration

/** The sample records' lines up to here stand for what has been said on the call so far. */
internal val PREVIEW_LINES_UNTIL: Duration = Duration.ofSeconds(200)

/** What the sample call screens offer on top of the real ones. */
@Composable
internal fun previewExtras(
    navigator: Navigator,
    preview: PreviewViewModel,
    model: CallViewModel,
    view: CallsView,
    info: IncomingInfo?,
    artwork: Portrait?,
): CallExtras {
    val front = view.front ?: return CallExtras()
    val number = front.number
    val names by preview.support.names.collectAsState()
    val person = number?.let { names[it]?.person }

    fun assist(takeMessage: Boolean) {
        preview.assist(front.id, takeMessage)
        navigator.open(Destination.DuringCall(Page.Screening, person, front.id))
    }

    val lines by remember(person) { preview.notes.transcript(person) }.collectAsState(emptyList())
    val party = number?.let { Party.Known(it, person) } ?: Party.Hidden
    val editor = remember(preview, person, front.id) {
        preview.notes.editor(NoteTarget(call = null, person = person, party = party))
    }
    return CallExtras(
        onScreen = { assist(takeMessage = false) },
        onTakeMessage = { assist(takeMessage = true) },
        // The sample sends nothing: replying declines the call.
        onReply = { model.decline(front.id) },
        onAddCall = { navigator.open(Page.TwoCalls) },
        onTypeToSpeak = { navigator.open(Page.LiveTranscript) },
        onNote = { preview.noteOpen = !preview.noteOpen },
        noteOpen = preview.noteOpen,
        onRecordingRules = { navigator.open(Page.RecordingRules) },
        note = { NoteField(editor.text, editor::change) },
        transcriptPeek = { LivePeek(latestLine(lines)) { navigator.open(Page.LiveTranscript) } },
        incoming = incomingExtras(view, info, artwork) { RingPreview(it, person, number) },
    )
}

/** The latest thing the other end said. */
internal fun latestLine(lines: List<TranscriptLine>): String? =
    lines.lastOrNull { it.speaker == Speaker.Them && it.at < PREVIEW_LINES_UNTIL }?.shownText

/**
 * What a previewed ringing screen shows of [info], with [artwork] filling it, its files drawn
 * where the app can. [above] stands over the answer buttons.
 */
@Composable
internal fun incomingExtras(
    view: CallsView,
    info: IncomingInfo?,
    artwork: Portrait?,
    above: @Composable (RingSummary) -> Unit,
): IncomingExtras {
    if (info == null) return IncomingExtras()
    val detail = when {
        info.isContact -> null

        view.verification == CallerVerification.Passed ->
            stringResource(R.string.calls_incoming_not_in_contacts_verified)

        view.verification == CallerVerification.NotChecked ->
            stringResource(R.string.calls_incoming_not_in_contacts)

        // A failed check keeps its warning.
        else -> null
    }
    val set = regionNameOrNull(info.setRegion)
    val guessed = regionNameOrNull(info.guessedRegion)
    val theirs = set?.let { isolate(it) }
        ?: guessed?.let { stringResource(R.string.calls_incoming_region_guess, isolate(it)) }
        ?: stringResource(R.string.calls_incoming_region_unknown)
    val region = info.here?.let { stringResource(R.string.calls_incoming_region_here, theirs, isolate(it)) } ?: theirs
    val name = info.name.orEmpty()
    val saved = previewPicture(artwork, name)
    return IncomingExtras(
        detail = detail,
        region = region,
        artwork = artwork?.let { CallerArtwork(it, name, info.kind, saved?.draw) },
        above = { above(info.ring) },
    )
}

/** [portrait] ready to be drawn as the app draws it, files included, or null where it cannot. */
@Composable
internal fun previewPicture(portrait: Portrait?, name: String): CallerPicture? {
    val draw = LocalCallPreviewSupport.current.picture
    return remember(draw, portrait, name) { portrait?.let { draw?.invoke(it, name) } }
}

/** How far into the call the front call is, for stamping a typed line. */
@Composable
internal fun callTime(view: CallsView): Duration = rememberElapsed(view.front?.connectedAt) ?: Duration.ZERO
