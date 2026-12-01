@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.rounded.Headset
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
import androidx.compose.runtime.Immutable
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
import androidx.compose.ui.semantics.stateDescription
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

internal class Control(
    val icon: ImageVector,
    val label: String,
    val checked: Boolean = false,
    val enabled: Boolean = true,
    /** Read out by screen readers in place of on or off. */
    val state: String? = null,
    val onClick: () -> Unit,
)

/** How the in-call controls stand right now. */
@Immutable
internal data class ControlStates(
    val muted: Boolean,
    val speaker: Boolean,
    val held: Boolean,
    val holdEnabled: Boolean = true,
    val recording: Boolean = false,
    val recordEnabled: Boolean = true,
    val noteOpen: Boolean = false,
)

/**
 * The eight in-call controls, in their designed order. A control given no action is drawn as
 * designed, but calls [notYet].
 */
internal fun inCallControls(
    states: ControlStates,
    onKeypad: () -> Unit,
    onMute: () -> Unit,
    onSpeaker: () -> Unit,
    onHold: () -> Unit,
    onRecord: (() -> Unit)? = null,
    onAddCall: (() -> Unit)? = null,
    onTypeToSpeak: (() -> Unit)? = null,
    onNote: (() -> Unit)? = null,
    notYet: () -> Unit = {},
): List<Control> {
    fun optional(
        icon: ImageVector,
        label: String,
        action: (() -> Unit)?,
        checked: Boolean = false,
        enabled: Boolean = true,
    ) = Control(icon, label, checked, enabled, if (action == null) NOT_ENABLED else null, action ?: notYet)
    return listOf(
        Control(Icons.Rounded.Dialpad, "Keypad", onClick = onKeypad),
        Control(
            if (states.muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
            "Mute",
            states.muted,
            onClick = onMute,
        ),
        Control(Icons.AutoMirrored.Rounded.VolumeUp, "Speaker", states.speaker, onClick = onSpeaker),
        optional(
            Icons.Rounded.RadioButtonChecked,
            "Record",
            onRecord,
            checked = states.recording,
            enabled = states.recordEnabled,
        ),
        Control(Icons.Rounded.Pause, "Hold", states.held, states.holdEnabled, onClick = onHold),
        optional(Icons.Rounded.AddIcCall, "Add call", onAddCall),
        optional(Icons.Rounded.Keyboard, "Type to speak", onTypeToSpeak),
        optional(Icons.AutoMirrored.Rounded.StickyNote2, "Note", onNote, checked = states.noteOpen),
    )
}

/** The main call screen. A portrait that stays during calls shows faintly behind it. */
@Composable
internal fun InCallPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val name = app.person
    val card = app.portraits.cardFor(name).takeIf { it.keepDuringCall && !isBareNumber(name) }
    val seed = SeedColor.entries.firstOrNull { card?.matchColors == true && it.argb == card.seed }
    val base = app.shownTheme
    val theme = if (seed == null) base else base.copy(source = ColorSource.Seed, seed = seed, secondSeed = seed)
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
    NoticeEffect(recording)

    val controls = inCallControls(
        ControlStates(
            muted = session.muted,
            speaker = speakerOn,
            held = session.held,
            recording = recording.recording,
            recordEnabled = recording.allowed,
            noteOpen = session.noteOpen,
        ),
        onKeypad = { navigator.open(Page.InCallKeypad) },
        onMute = { session.muted = !session.muted },
        onSpeaker = { session.output = if (speakerOn) AudioOutput.Phone else AudioOutput.Speaker },
        onHold = { session.held = !session.held },
        // Also cancels the notice while it is being spoken.
        onRecord = { recording.setStopped(!recording.state.stopped) },
        onAddCall = { navigator.open(Page.TwoCalls) },
        onTypeToSpeak = { navigator.open(Page.LiveTranscript) },
        onNote = { session.noteOpen = !session.noteOpen },
    )

    OngoingCall(
        status = "02:41 · SIM 1",
        name = name,
        controls = controls,
        layout = app.inCallLayout,
        onEnd = {
            recording.end()
            navigator.open(Page.AfterCall)
        },
        asking = recording.telling,
        above = { size ->
            ConsentCard(
                recording,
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
        },
        below = {
            if (session.noteOpen) {
                // The note goes on the call record, or is kept by name when there is none.
                NoteField(
                    value = record?.note ?: app.calls.looseNotes[name].orEmpty(),
                    onValueChange = { if (record != null) record.note = it else app.calls.looseNotes[name] = it },
                )
            }
        },
    )
}

/**
 * One call in progress: who it is, the control grid and End call. [above] and [below] surround the
 * grid; [pinnedAbove] sits on top of End call and never scrolls away.
 */
@Composable
internal fun OngoingCall(
    status: String,
    name: String,
    controls: List<Control>,
    layout: InCallLayout,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    avatarName: String = name,
    asking: Boolean = false,
    above: @Composable ColumnScope.(CallSize) -> Unit = {},
    below: @Composable ColumnScope.(CallSize) -> Unit = {},
    pinnedAbove: @Composable ColumnScope.(CallSize) -> Unit = {},
) {
    CallLayout(
        modifier = modifier,
        caller = { size ->
            CallerLine(status)
            CallerName(name, size)
            Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
            Avatar(avatarName, size = size.avatar(140.dp, asking = asking), shaped = true)
        },
        controls = { size ->
            above(size)
            ControlGrid(controls, layout, size)
            below(size)
        },
        pinned = { size ->
            pinnedAbove(size)
            EndCallButton(size, onEnd)
        },
    )
}

@Composable
private fun EndCallButton(size: CallSize, onClick: () -> Unit) {
    ActionButton(
        "End call",
        onClick,
        Modifier.fillMaxWidth(),
        icon = Icons.Rounded.CallEnd,
        style = ActionStyle.End,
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
                text,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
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
                    val state = control.state
                    val described = if (state == null) Modifier else Modifier.semantics { stateDescription = state }
                    ToggleControl(
                        control.icon,
                        control.label,
                        control.checked,
                        control.onClick,
                        described.weight(1f),
                        horizontal = pills,
                        enabled = control.enabled,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoteField(value: String, onValueChange: (String) -> Unit) {
    TextField(
        value,
        onValueChange,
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

/** How many sent tones the keypad heading shows. */
internal const val TONES_SHOWN = 18

/** Send tones and pick where the sound goes. */
@Composable
internal fun InCallKeypadPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val name = app.person
    val recording = Recording(app, session, name)
    NoticeEffect(recording)
    CallSurface(modifier) {
        CallKeypad(
            status = "02:58",
            title = session.tones.takeLast(TONES_SHOWN).ifEmpty { name },
            onKey = { session.tones += it },
            routes = AudioOutput.entries.map {
                AudioRoute(it.kind, it.label, it.detail, selected = session.output == it)
            },
            onRoute = { kind -> session.output = AudioOutput.entries.first { it.kind == kind } },
            onHide = { navigator.returnToCall() },
            onEnd = {
                recording.end()
                navigator.open(Page.AfterCall)
            },
        )
    }
}

/** The in-call keypad: tone keys, the audio outputs, Hide and End call. */
@Composable
internal fun CallKeypad(
    status: String,
    title: String,
    onKey: (Char) -> Unit,
    routes: List<AudioRoute>,
    onRoute: (RouteKind) -> Unit,
    onHide: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CallLayout(
        modifier = modifier,
        placement = CallerPlacement.Top,
        caller = { size ->
            CallerLine(status)
            CallerName(title, size)
        },
        controls = { size ->
            Column(verticalArrangement = Arrangement.spacedBy(if (size.short) 4.dp else 8.dp)) {
                TONE_KEYS.forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { key ->
                            ToneKey(key.toString(), size, Modifier.weight(1f)) { onKey(key) }
                        }
                    }
                }
            }
        },
        extra = { if (routes.isNotEmpty()) AudioOutputs(routes, onRoute) },
        pinned = { size ->
            val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    "Hide",
                    onHide,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.ExpandMore,
                    size = buttonSize,
                )
                ActionButton(
                    "End call",
                    onEnd,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.CallEnd,
                    style = ActionStyle.End,
                    size = buttonSize,
                )
            }
        },
    )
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
private fun AudioOutputs(routes: List<AudioRoute>, onRoute: (RouteKind) -> Unit) {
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
            routes.forEach { route ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(route.selected, role = Role.RadioButton) { onRoute(route.kind) }
                        .heightIn(min = 48.dp)
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = when (route.kind) {
                        RouteKind.Phone -> Icons.Rounded.PhoneInTalk
                        RouteKind.Wired -> Icons.Rounded.Headset
                        RouteKind.Speaker -> Icons.AutoMirrored.Rounded.VolumeUp
                        RouteKind.Bluetooth -> Icons.Rounded.Bluetooth
                    }
                    Icon(icon, contentDescription = null)
                    Column(Modifier.weight(1f)) {
                        Text(route.label, style = MaterialTheme.typography.bodyLarge)
                        route.detail?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (route.selected) Icon(Icons.Rounded.Check, contentDescription = null)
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
        TwoCalls(
            status = when {
                merged -> "00:12"
                swapped -> "03:41"
                else -> "Calling…"
            },
            dialing = !merged && !swapped,
            title = if (merged) "Conference call" else active,
            groupTitle = if (merged) "In this call" else "On hold",
            listed = (if (merged) listOf(first, second) else listOf(waiting)).map { person ->
                val status = when {
                    merged -> "Connected"
                    person == first -> "On hold · 03:41"
                    else -> "On hold"
                }
                ListedCall(person, status)
            },
            merged = merged,
            swapEnabled = !merged,
            onSwap = { swapped = !swapped },
            onMerge = { merged = !merged },
            onKeypad = { navigator.open(Page.InCallKeypad) },
            onEnd = {
                recording.end()
                navigator.open(Page.AfterCall)
            },
        )
    }
}

/**
 * More than one call: the one in front, the others listed, then Swap, Merge (Split once [merged]),
 * Keypad and End call.
 */
@Composable
internal fun TwoCalls(
    status: String,
    dialing: Boolean,
    title: String,
    groupTitle: String,
    listed: List<ListedCall>,
    merged: Boolean,
    swapEnabled: Boolean,
    onSwap: () -> Unit,
    onMerge: () -> Unit,
    onKeypad: () -> Unit,
    onEnd: () -> Unit,
    modifier: Modifier = Modifier,
    avatarName: String = title,
    mergeEnabled: Boolean = true,
    below: @Composable ColumnScope.(CallSize) -> Unit = {},
) {
    CallLayout(
        modifier = modifier,
        caller = { size ->
            if (dialing) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LoadingShape(size = 24.dp)
                    CallerLine(status)
                }
            } else {
                CallerLine(status)
            }
            CallerName(title, size)
            Spacer(Modifier.height(if (size.tight) 4.dp else 16.dp))
            Avatar(avatarName, size = size.avatar(140.dp), shaped = true)
        },
        controls = { size ->
            CallList(groupTitle, listed)
            val buttonSize = if (size.short) ActionSize.Small else ActionSize.Medium
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    "Swap",
                    onSwap,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.SwapCalls,
                    size = buttonSize,
                    enabled = swapEnabled,
                )
                ActionButton(
                    if (merged) "Split" else "Merge",
                    onMerge,
                    Modifier.weight(1f),
                    icon = if (merged) Icons.AutoMirrored.Rounded.CallSplit else Icons.AutoMirrored.Rounded.CallMerge,
                    style = ActionStyle.Filled,
                    size = buttonSize,
                    enabled = mergeEnabled,
                )
                ActionButton(
                    "Keypad",
                    onKeypad,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Dialpad,
                    size = buttonSize,
                )
            }
            below(size)
        },
        pinned = { size -> EndCallButton(size, onEnd) },
    )
}

/** A titled list of calls. */
@Composable
internal fun CallList(title: String, calls: List<ListedCall>) {
    SegmentedGroup(title = title) {
        calls.forEach { call ->
            ListRow(call.name, supporting = call.status, leading = { Avatar(call.avatarName) })
        }
    }
}
