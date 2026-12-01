@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.TranscriptBubble
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Read the call as text, and type to speak into it. Text appears only while recording is on. */
@Composable
internal fun LiveTranscriptPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val name = app.person
    val recording = Recording(app, session, name)
    NoticeEffect(recording)
    val record = app.calls.forName(name)
    var draft by rememberSaveable(name) { mutableStateOf("") }
    val typed = if (session.spokenFor == name) session.spoken.toList() else emptyList()

    val speak = {
        val text = draft.trim()
        if (text.isNotEmpty()) {
            if (session.spokenFor != name) session.spoken.clear()
            session.spokenFor = name
            session.spoken.add(text)
            draft = ""
        }
    }

    val header: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ navigator.returnToCall() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to call")
            }
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (recording.recording) {
                        Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.error, CircleShape))
                    }
                    Text(
                        when {
                            recording.recording -> "Recording · 03:20"
                            recording.telling -> "Telling them · not recording yet"
                            else -> "Not recording"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FilledIconButton(
                onClick = {
                    recording.end()
                    navigator.open(Page.AfterCall)
                },
                shapes = IconButtonDefaults.shapes(),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) { Icon(Icons.Rounded.CallEnd, contentDescription = "End call") }
        }
    }

    val transcript: @Composable (Modifier) -> Unit = { area ->
        val scroll = rememberScrollState()
        // Follow new lines as they arrive.
        LaunchedEffect(typed.size, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
        Column(area.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (recording.recording) {
                record?.lines?.forEachIndexed { index, line ->
                    if (line.atSeconds < 200) {
                        TranscriptBubble(
                            record.lineText(index),
                            line.fromMe,
                            Modifier.fillMaxWidth(),
                            label = "${record.speaker(line.fromMe)} · ${clock(line.atSeconds)}",
                        )
                    }
                }
            } else {
                Banner(
                    if (recording.telling) {
                        "The transcript starts after the recording notice."
                    } else {
                        "No transcript while recording is off."
                    },
                    Icons.Rounded.MicOff,
                )
                ActionButton(
                    "Check recording on the call screen",
                    { navigator.returnToCall() },
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                )
            }
            typed.forEachIndexed { index, text ->
                TranscriptBubble(
                    text,
                    fromMe = true,
                    Modifier.fillMaxWidth(),
                    label = if (recording.recording) "You · ${clock(200 + index * 6)}" else null,
                )
            }
        }
    }

    val speakBar: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextField(
                draft, { draft = it },
                Modifier.weight(1f).semantics { contentDescription = "Type to speak" },
                placeholder = { Text("Type to speak into the call") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { speak() }),
                shape = RoundedCornerShape(28.dp),
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            FilledIconButton(
                onClick = speak,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(56.dp),
            ) { Icon(Icons.Rounded.RecordVoiceOver, contentDescription = "Speak") }
        }
    }

    CallSurface(modifier) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val size = CallSize(maxWidth, maxHeight)
            if (size.wide) {
                // The caller on the left, the words and the typing field on the right.
                Row(Modifier.fillMaxSize().padding(size.padding), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { header() }
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(size.gap)) {
                        transcript(Modifier.weight(1f).fillMaxWidth())
                        speakBar()
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(size.padding),
                    verticalArrangement = Arrangement.spacedBy(size.gap),
                ) {
                    header()
                    transcript(Modifier.weight(1f).fillMaxWidth())
                    speakBar()
                }
            }
        }
    }
}
