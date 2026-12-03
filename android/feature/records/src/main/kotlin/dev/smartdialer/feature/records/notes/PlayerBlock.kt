package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddComment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.player.CompactPlayerCard
import dev.smartdialer.feature.records.player.PLAYBACK_SPEEDS
import dev.smartdialer.feature.records.player.PlayerCard
import dev.smartdialer.feature.records.player.PlayerState
import dev.smartdialer.feature.records.player.ProblemLine
import dev.smartdialer.feature.records.player.SKIP
import java.text.NumberFormat
import java.time.Duration

/** Compact audio player docked at the bottom of narrow Call Notes so the content gets full height. */
@Composable
internal fun DockedPlayerBar(page: NotesPage, modifier: Modifier = Modifier) {
    if (!page.shown.playable) return
    val playback by page.model.playback.collectAsStateWithLifecycle()
    val start = page.shown.audioStart
    val playing = page.shown.recording
    val markers = remember(page.shown.notes.timedNotes, page.shown.recordings, playing?.id) {
        page.shown.notes.timedNotes
            .filter { playing == null || page.shown.recordingAt(it.at)?.id == playing.id }
            .map { it.at.minus(start) }
    }
    Column(modifier.fillMaxWidth()) {
        page.view.noteAt?.let { at ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                NoteForm(page, at)
            }
        }
        playback.problem?.let {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { ProblemLine(it) }
        }
        WhichRecording(page)
        CompactPlayerCard(
            playback,
            onPlayPause = page.model::playPause,
            onSeek = page.model::seekTo,
            markers = markers,
        ) {
            PlayerTools(page, playback)
        }
    }
}

/** The player, its tools and the form for a note at the current time. Empty without audio. */
@Composable
internal fun PlayerBlock(page: NotesPage) {
    if (!page.shown.playable) return
    val playback by page.model.playback.collectAsStateWithLifecycle()
    val start = page.shown.audioStart
    val playing = page.shown.recording
    val markers = remember(page.shown.notes.timedNotes, page.shown.recordings, playing?.id) {
        // Only the moments that the recording being played holds.
        page.shown.notes.timedNotes
            .filter { playing == null || page.shown.recordingAt(it.at)?.id == playing.id }
            .map { it.at.minus(start) }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        WhichRecording(page)
        PlayerCard(
            playback,
            onPlayPause = page.model::playPause,
            onSeek = page.model::seekTo,
            markers = markers,
        )
        playback.problem?.let { ProblemLine(it) }
        PlayerTools(page, playback)
        page.view.noteAt?.let { at -> NoteForm(page, at) }
    }
}

/** Says which of the call's recordings the player is on, when it has several. */
@Composable
private fun WhichRecording(page: NotesPage) {
    val shown = page.shown
    val playing = shown.recording?.takeIf { shown.recordings.size > 1 } ?: return
    val number = shown.recordings.indexOf(playing) + 1
    val count = shown.recordings.size
    val from = shown.startOf(playing)
    val to = shown.endOf(playing)

    @Composable
    fun words(time: (Duration) -> String): String = if (to == null) {
        stringResource(R.string.records_player_which_open, number, count, time(from))
    } else {
        stringResource(R.string.records_player_which, number, count, time(from), time(to))
    }
    val spoken = words(page.formats.lengths::spoken)
    Text(
        words(page.formats.lengths::clock),
        Modifier.padding(horizontal = 8.dp).semantics { contentDescription = spoken },
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun PlayerTools(page: NotesPage, playback: PlayerState) {
    val seconds = SKIP.seconds.toInt()
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(onClick = { page.model.skip(SKIP.negated()) }) {
            Icon(
                Icons.Rounded.Replay10,
                contentDescription = pluralStringResource(
                    R.plurals.records_player_back_description,
                    seconds,
                    seconds,
                ),
            )
        }
        IconButton(onClick = { page.model.skip(SKIP) }) {
            Icon(
                Icons.Rounded.Forward10,
                contentDescription = pluralStringResource(
                    R.plurals.records_player_forward_description,
                    seconds,
                    seconds,
                ),
            )
        }
        SpeedChip(page, playback.speed)
        Spacer(Modifier.weight(1f))
        // The time in the call, which is where the audio is when it began with the call.
        val now = Duration.ofSeconds(playback.position.plus(page.shown.audioStart).plusMillis(500).seconds)
        val spoken = stringResource(R.string.records_notes_note_at_description, page.formats.lengths.spoken(now))
        AssistChip(
            onClick = {
                page.view.noteAt = now
                page.view.noteDraft = ""
            },
            label = { Text(stringResource(R.string.records_notes_note_at, page.formats.lengths.clock(now))) },
            modifier = Modifier.semantics { contentDescription = spoken },
            leadingIcon = {
                Icon(Icons.Rounded.AddComment, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
            },
        )
    }
}

@Composable
private fun SpeedChip(page: NotesPage, speed: Float) {
    val locale = LocalConfiguration.current.locales[0]
    val label = stringResource(R.string.records_player_speed, NumberFormat.getInstance(locale).format(speed))
    val description = stringResource(R.string.records_player_speed_description, label)
    val change = stringResource(R.string.records_player_speed_action)
    val next = PLAYBACK_SPEEDS[(PLAYBACK_SPEEDS.indexOf(speed) + 1) % PLAYBACK_SPEEDS.size]
    AssistChip(
        onClick = { page.model.setSpeed(next) },
        label = { Text(label) },
        modifier = Modifier.semantics {
            contentDescription = description
            onClick(label = change, action = null)
        },
    )
}

@Composable
private fun NoteForm(page: NotesPage, at: Duration) {
    val view = page.view
    val focus = remember { FocusRequester() }
    LaunchedEffect(at) { focus.requestFocus() }
    val save = {
        page.editor.addTimedNote(page.call, at, view.noteDraft)
        view.noteAt = null
        view.noteDraft = ""
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        NotesField(
            view.noteDraft,
            { view.noteDraft = it },
            placeholder = stringResource(R.string.records_notes_note_at, page.formats.lengths.clock(at)),
            modifier = Modifier.weight(1f).focusRequester(focus),
            onDone = save,
        )
        Spacer(Modifier.width(6.dp))
        FilledIconButton(onClick = save, Modifier.size(48.dp)) {
            Icon(
                Icons.Rounded.Check,
                contentDescription = stringResource(R.string.records_notes_save_note_description),
            )
        }
    }
}
