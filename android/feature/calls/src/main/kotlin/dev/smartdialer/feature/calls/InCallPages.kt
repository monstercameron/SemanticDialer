@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.automirrored.rounded.Notes
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AddIcCall
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhoneInTalk
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.SwapCalls
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.ToggleControl
import dev.smartdialer.ui.data.InCallLayout
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Goes back to the call screen if it is underneath, otherwise opens it. */
internal fun Navigator.returnToCall() {
    val entries = entries
    if (entries.getOrNull(entries.lastIndex - 1) == Page.InCall) back() else open(Page.InCall)
}

private class Control(
    val icon: ImageVector,
    val label: String,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** The main call screen. A portrait that stays during calls shows faintly behind it. */
@Composable
internal fun InCallPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val name = app.person
    val card = app.portraits.cardFor(name).takeIf { it.keepDuringCall && !isBareNumber(name) }
    val seed = SeedColor.entries.firstOrNull { card?.matchColors == true && it.argb == card.seed }
    val theme = if (seed == null) app.theme else app.theme.copy(source = ColorSource.Seed, seed = seed, secondSeed = seed)
    SmartDialerTheme(theme) {
        val surface = MaterialTheme.colorScheme.surfaceContainer
        CallSurface(modifier, color = if (card != null) surface else Color.Transparent) {
            Box(Modifier.fillMaxSize()) {
                if (card != null) {
                    PortraitView(card, Modifier.fillMaxSize())
                    val veil = if (card.type == PortraitType.Typography) 0.85f else 0.66f
                    Box(Modifier.fillMaxSize().background(surface.copy(alpha = veil)))
                }
                InCallContent(navigator, name)
            }
        }
    }
}

@Composable
private fun InCallContent(navigator: Navigator, name: String) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val recording = Recording(app, session, name)
    val record = app.calls.forName(name)
    val speakerOn = session.output == AudioOutput.Speaker

    val controls = listOf(
        Control(Icons.Rounded.Dialpad, "Keypad") { navigator.open(Page.InCallKeypad) },
        Control(if (session.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic, "Mute", session.muted) {
            session.muted = !session.muted
        },
        Control(Icons.AutoMirrored.Rounded.VolumeUp, "Speaker", speakerOn) {
            session.output = if (speakerOn) AudioOutput.Phone else AudioOutput.Speaker
        },
        Control(
            Icons.Rounded.RadioButtonChecked, "Record", recording.recording,
            enabled = recording.allowed && recording.consented,
        ) { recording.setStopped(recording.recording) },
        Control(Icons.Rounded.Pause, "Hold", session.held) { session.held = !session.held },
        Control(Icons.Rounded.AddIcCall, "Add call") { navigator.open(Page.TwoCalls) },
        Control(Icons.Rounded.Keyboard, "Type to speak") { navigator.open(Page.LiveTranscript) },
        Control(Icons.AutoMirrored.Rounded.StickyNote2, "Note", session.noteOpen) {
            session.noteOpen = !session.noteOpen
        },
    )

    CallLayout(
        caller = { size ->
            CallerLine("02:41 · SIM 1")
            CallerName(name, size)
            Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
            Avatar(name, size = size.avatar(140.dp, asking = recording.asking), shaped = true)
        },
        controls = { size ->
            ConsentCard(
                recording,
                speaksNotice = app.places.deviceSpeaksNotice,
                size = size,
                onRules = { navigator.open(Page.RecordingRules) },
            )
            if (recording.recording) {
                val latest = record?.let { call ->
                    call.lines.indexOfLast { !it.fromMe && it.atSeconds < 200 }
                        .takeIf { it >= 0 }?.let { "“${call.lineText(it)}”" }
                }
                LivePeek(latest ?: "Live transcript") { navigator.open(Page.LiveTranscript) }
            }
            ControlGrid(controls, app.inCallLayout, size)
            if (session.noteOpen) {
                // People without a sample record keep their note for this run only.
                NoteField(
                    value = record?.note ?: session.looseNotes[name].orEmpty(),
                    onValueChange = { if (record != null) record.note = it else session.looseNotes[name] = it },
                )
            }
        },
        pinned = { size ->
            EndCallButton(size) {
                recording.end()
                navigator.open(Page.AfterCall)
            }
        },
    )
}

@Composable
private fun EndCallButton(size: CallSize, onClick: () -> Unit) {
    ActionButton(
        "End call", onClick, Modifier.fillMaxWidth(),
        icon = Icons.Rounded.CallEnd, style = ActionStyle.End,
        size = if (size.tight) ActionSize.Medium else ActionSize.Large,
    )
}

@Composable
private fun LivePeek(text: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics {
            role = Role.Button
            contentDescription = "Open live transcript. $text"
        },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.AutoMirrored.Rounded.Notes, contentDescription = null)
            Text(
                text, Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
        }
    }
}

@Composable
private fun ControlGrid(controls: List<Control>, layout: InCallLayout, size: CallSize) {
    val pills = layout == InCallLayout.LargePills
    Column(verticalArrangement = Arrangement.spacedBy(if (pills || size.short) 6.dp else 12.dp)) {
        controls.chunked(if (pills) 2 else 4).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { control ->
                    ToggleControl(
                        control.icon, control.label, control.checked, control.onClick,
                        Modifier.weight(1f), horizontal = pills, enabled = control.enabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteField(value: String, onValueChange: (String) -> Unit) {
    TextField(
        value, onValueChange,
        Modifier.fillMaxWidth().semantics { contentDescription = "Call note" },
        placeholder = { Text("Type a note about this call") },
        shape = RoundedCornerShape(16.dp),
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

private val TONE_KEYS = listOf("123", "456", "789", "*0#")

/** Send tones and pick where the sound goes. */
@Composable
internal fun InCallKeypadPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val name = app.person
    val recording = Recording(app, session, name)
    CallSurface(modifier) {
        CallLayout(
            placement = CallerPlacement.Top,
            caller = { size ->
                CallerLine("02:58")
                CallerName(session.tones.takeLast(18).ifEmpty { name }, size)
            },
            controls = { size ->
                Column(verticalArrangement = Arrangement.spacedBy(if (size.short) 4.dp else 8.dp)) {
                    TONE_KEYS.forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { key ->
                                ToneKey(key.toString(), size, Modifier.weight(1f)) { session.tones += key }
                            }
                        }
                    }
                }
            },
            extra = { AudioOutputs(session) },
            pinned = { size ->
                val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(
                        "Hide", { navigator.returnToCall() }, Modifier.weight(1f),
                        icon = Icons.Rounded.ExpandMore, size = buttonSize,
                    )
                    ActionButton(
                        "End call",
                        {
                            recording.end()
                            navigator.open(Page.AfterCall)
                        },
                        Modifier.weight(1f),
                        icon = Icons.Rounded.CallEnd, style = ActionStyle.End, size = buttonSize,
                    )
                }
            },
        )
    }
}

@Composable
private fun ToneKey(key: String, size: CallSize, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        if (pressed) 16.dp else 28.dp,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "key corner",
    )
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.height(if (size.short) 48.dp else 56.dp).semantics { role = Role.Button },
        shape = RoundedCornerShape(corner),
        color = if (pressed) colors.secondaryContainer else colors.surfaceBright,
        contentColor = if (pressed) colors.onSecondaryContainer else colors.onSurface,
        interactionSource = interaction,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(key, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AudioOutputs(session: CallSession) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Column(Modifier.padding(vertical = 8.dp).selectableGroup()) {
            Text(
                "Audio output",
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            AudioOutput.entries.forEach { output ->
                val selected = session.output == output
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(selected, role = Role.RadioButton) { session.output = output }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = when (output) {
                        AudioOutput.Phone -> Icons.Rounded.PhoneInTalk
                        AudioOutput.Speaker -> Icons.AutoMirrored.Rounded.VolumeUp
                        AudioOutput.Car -> Icons.Rounded.Bluetooth
                    }
                    Icon(icon, contentDescription = null)
                    Column(Modifier.weight(1f)) {
                        Text(output.label, style = MaterialTheme.typography.bodyLarge)
                        output.detail?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (selected) Icon(Icons.Rounded.Check, contentDescription = null)
                }
            }
        }
    }
}

/** A second call while the first is held, which can be swapped or merged. */
@Composable
internal fun TwoCallsPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val second = "Ben Alvarez"
    val first = app.person.takeUnless { it == second } ?: "Ada Okafor"
    var merged by rememberSaveable { mutableStateOf(false) }
    var swapped by rememberSaveable { mutableStateOf(false) }
    val active = if (swapped) first else second
    val waiting = if (swapped) second else first
    val recording = Recording(app, session, first)

    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                when {
                    merged -> CallerLine("00:12")
                    swapped -> CallerLine("03:41")
                    else -> Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LoadingShape(size = 24.dp)
                        CallerLine("Calling…")
                    }
                }
                val title = if (merged) "Conference call" else active
                CallerName(title, size)
                Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
                Avatar(title, size = size.avatar(140.dp), shaped = true)
            },
            controls = { size ->
                SegmentedGroup(title = if (merged) "In this call" else "On hold") {
                    val listed = if (merged) listOf(first, second) else listOf(waiting)
                    listed.forEach { person ->
                        ListRow(
                            person,
                            supporting = when {
                                merged -> "Connected"
                                person == first -> "On hold · 03:41"
                                else -> "On hold"
                            },
                            leading = { Avatar(person) },
                        )
                    }
                }
                val buttonSize = if (size.short) ActionSize.Small else ActionSize.Medium
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ActionButton(
                        "Swap", { swapped = !swapped }, Modifier.weight(1f),
                        icon = Icons.Rounded.SwapCalls, size = buttonSize, enabled = !merged,
                    )
                    ActionButton(
                        if (merged) "Split" else "Merge", { merged = !merged }, Modifier.weight(1f),
                        icon = if (merged) Icons.AutoMirrored.Rounded.CallSplit else Icons.AutoMirrored.Rounded.CallMerge,
                        style = ActionStyle.Filled, size = buttonSize,
                    )
                    ActionButton(
                        "Keypad", { navigator.open(Page.InCallKeypad) }, Modifier.weight(1f),
                        icon = Icons.Rounded.Dialpad, size = buttonSize,
                    )
                }
            },
            pinned = { size ->
                EndCallButton(size) {
                    recording.end()
                    navigator.open(Page.AfterCall)
                }
            },
        )
    }
}
