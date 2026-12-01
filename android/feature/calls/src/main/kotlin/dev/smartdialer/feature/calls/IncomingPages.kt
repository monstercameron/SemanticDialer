@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.calls

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.Regions
import dev.smartdialer.ui.data.RingMode
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.CancellationException

/** Ringing from a number that is not in the contacts. */
@Composable
internal fun IncomingPage(navigator: Navigator, modifier: Modifier = Modifier) {
    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                UnknownCaller(
                    size,
                    status = "Incoming call · SIM 1",
                    name = UNKNOWN_CALLER,
                    detail = "Not in your contacts · Caller verified by carrier",
                ) { CallerPlaceLine(UNKNOWN_CALLER) }
            },
            controls = {},
            pinned = { size -> PreviewAnswerControls(navigator, UNKNOWN_CALLER, size) },
        )
    }
}

/** Ringing from a person with a portrait. The portrait fills the page and the page is always dark. */
@Composable
internal fun IncomingPortraitPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val name = app.person.takeUnless(::isBareNumber) ?: SampleData.contacts.first().name
    val card = app.portraits.cardFor(name)
    // The call can take its colors from the portrait.
    val seed = SeedColor.entries.firstOrNull { card.matchColors && it.argb == card.seed }
    val dark = app.theme.copy(mode = ThemeMode.Dark)
    val theme = if (seed == null) dark else dark.copy(source = ColorSource.Seed, seed = seed, secondSeed = seed)
    SmartDialerTheme(theme) {
        val typography = card.type == PortraitType.Typography
        val scrim = MaterialTheme.colorScheme.scrim
        CallSurface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
            Box(Modifier.fillMaxSize()) {
                PortraitView(card, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            0f to scrim.copy(alpha = 0.55f),
                            0.32f to Color.Transparent,
                            0.55f to Color.Transparent,
                            1f to scrim.copy(alpha = 0.65f),
                        ),
                    ),
                )
                // The shell leaves this page full bleed: the artwork fills it, the content stays clear.
                CallLayout(
                    modifier = Modifier.safeDrawingPadding(),
                    placement = if (card.nameAtBottom && !typography) CallerPlacement.Bottom else CallerPlacement.Top,
                    caller = { size ->
                        Spacer(
                            Modifier.height(
                                if (size.short) {
                                    4.dp
                                } else if (typography) {
                                    12.dp
                                } else {
                                    32.dp
                                },
                            ),
                        )
                        if (typography) {
                            // The artwork already shows the name large, so the caption stays small.
                            OnArtwork {
                                Text(
                                    name,
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        } else {
                            OnArtwork(alpha = 0.35f) {
                                val big = if (size.short) 40.sp else 64.sp
                                Text(
                                    name.substringBefore(' '),
                                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { heading() },
                                    fontSize = big,
                                    lineHeight = big,
                                    fontWeight = when (card.letterStyle) {
                                        1 -> FontWeight.Black
                                        2 -> FontWeight.ExtraLight
                                        else -> FontWeight.ExtraBold
                                    },
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                        OnArtwork(Modifier.padding(top = 6.dp)) {
                            Text(
                                "Mobile · Incoming call",
                                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        CallerPlaceLine(name, onArtwork = true)
                    },
                    controls = {},
                    pinned = { size -> PreviewAnswerControls(navigator, name, size) },
                )
            }
        }
    }
}

/** A caller without a portrait: what is known about them, above a large shaped picture. */
@Composable
internal fun UnknownCaller(
    size: CallSize,
    status: String,
    name: String,
    detail: String?,
    avatarName: String = name,
    place: @Composable () -> Unit,
) {
    CallerLine(status)
    CallerName(name, size)
    if (detail != null) CallerLine(detail)
    place()
    Spacer(Modifier.height(if (size.short) 8.dp else 16.dp))
    Avatar(avatarName, size = size.avatar(168.dp), shaped = true)
}

/** A dark pill that keeps text readable over any artwork. */
@Composable
private fun OnArtwork(modifier: Modifier = Modifier, alpha: Float = 0.6f, content: @Composable () -> Unit) {
    Surface(
        modifier,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.scrim.copy(alpha = alpha),
        contentColor = MaterialTheme.colorScheme.onSurface,
        content = content,
    )
}

/** Shown while ringing. The caller's region is only ever a guess unless you set it. */
@Composable
private fun CallerPlaceLine(name: String, onArtwork: Boolean = false) {
    val places = LocalAppState.current.places
    val set = places.contactRegion[name]
    val guess = Regions.guessFromNumber(SampleData.numberOf(name))
    val theirs = when {
        set != null -> Regions.name(set)
        guess != null -> "Number suggests ${Regions.name(guess)}"
        else -> "Region unknown"
    }
    val here = places.here?.takeIf { places.tagging }
    val text = if (here == null) theirs else "$theirs · you’re at ${here.name}"
    CallerPlaceText(text, onArtwork)
}

/** One line about where the call is from, with a pin. */
@Composable
internal fun CallerPlaceText(text: String, onArtwork: Boolean = false) {
    val line: @Composable () -> Unit = {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocationOn, contentDescription = null, Modifier.size(16.dp))
            Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (onArtwork) {
        OnArtwork(Modifier.padding(top = 6.dp), content = line)
    } else {
        Surface(color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurfaceVariant, content = line)
    }
}

/** The ringing controls on sample data: every button leads to the page it would open. */
@Composable
private fun PreviewAnswerControls(navigator: Navigator, name: String, size: CallSize) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val answer = {
        session.start(name)
        app.person = name
        navigator.open(Page.InCall)
    }
    val decline = {
        session.end(name, recorded = false)
        navigator.open(Page.AfterCall)
    }
    AnswerControls(
        app.answerStyle,
        size,
        onAnswer = answer,
        onDecline = decline,
        onScreen = {
            session.assist(name, takeMessage = false)
            navigator.open(Page.Screening)
        },
        onTakeMessage = {
            session.assist(name, takeMessage = true)
            navigator.open(Page.Screening)
        },
        onReply = decline,
    ) { RingPreview(name) }
}

/** Screen, Take message and Reply above the answer control. [above] sits on top of them. */
@Composable
internal fun AnswerControls(
    style: AnswerStyle,
    size: CallSize,
    onAnswer: () -> Unit,
    onDecline: () -> Unit,
    onScreen: () -> Unit,
    onTakeMessage: () -> Unit,
    onReply: () -> Unit,
    above: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (size.short) 4.dp else 12.dp),
    ) {
        above()
        // Icons are left out where three buttons side by side have no room for icon and label.
        val column = if (size.wide) min((size.width - 56.dp) / 2, 420.dp) else min(size.width - 32.dp, 480.dp)
        val roomy = (column - 16.dp) / 3 >= 168.dp
        val extraSize = if (size.short) ActionSize.Small else ActionSize.Medium
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                "Screen",
                onScreen,
                Modifier.weight(1f),
                icon = Icons.Rounded.SupportAgent.takeIf { roomy },
                size = extraSize,
            )
            ActionButton(
                "Take message",
                onTakeMessage,
                Modifier.weight(1f),
                icon = Icons.Rounded.Voicemail.takeIf { roomy },
                size = extraSize,
            )
            ActionButton(
                "Reply",
                onReply,
                Modifier.weight(1f),
                icon = Icons.AutoMirrored.Rounded.Chat.takeIf { roomy },
                size = extraSize,
            )
        }
        if (style == AnswerStyle.Tap) {
            val buttonSize = if (size.short) ActionSize.Medium else ActionSize.Large
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    "Decline",
                    onDecline,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.CallEnd,
                    style = ActionStyle.End,
                    size = buttonSize,
                )
                ActionButton(
                    "Answer",
                    onAnswer,
                    Modifier.weight(1f),
                    icon = Icons.Rounded.Call,
                    style = ActionStyle.Call,
                    size = buttonSize,
                )
            }
        } else {
            SwipeToAnswer(onAnswer = onAnswer, onDecline = onDecline, short = size.short)
        }
    }
}

/** Ringing is previewed only on request, and this stage has no audio. */
@Composable
private fun RingPreview(name: String) {
    val sounds = LocalAppState.current.sounds
    var playing by rememberSaveable(name) { mutableStateOf(false) }
    Button(
        onClick = { playing = !playing },
        shapes = ButtonDefaults.shapes(),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.surfaceBright.copy(alpha = 0.9f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        val icon = when {
            playing -> Icons.Rounded.Stop
            sounds.modeFor(name) == RingMode.Silent -> Icons.Rounded.NotificationsOff
            else -> Icons.Rounded.PlayArrow
        }
        Icon(icon, contentDescription = null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(
            if (playing) "Stop preview (no sound yet)" else sounds.summaryFor(name),
            style = MaterialTheme.typography.labelMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Drag the handle right to answer or left to decline. Screen readers get both as actions. */
@Composable
private fun SwipeToAnswer(onAnswer: () -> Unit, onDecline: () -> Unit, short: Boolean) {
    val colors = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val answer by rememberUpdatedState(onAnswer)
    val decline by rememberUpdatedState(onDecline)
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    Surface(
        Modifier.fillMaxWidth().height(if (short) 72.dp else 96.dp),
        shape = RoundedCornerShape(48.dp),
        color = colors.surfaceBright,
        contentColor = colors.onSurface,
    ) {
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            val knobWidth = 96.dp
            val limit = with(LocalDensity.current) { min(118.dp, (maxWidth - knobWidth) / 2 - 8.dp).toPx() }
            var offset by remember { mutableFloatStateOf(0f) }
            val interaction = remember { MutableInteractionSource() }
            val dragged by interaction.collectIsDraggedAsState()
            val corner by animateDpAsState(
                if (dragged) 28.dp else 40.dp,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "knob corner",
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SwipeHint("Decline", Icons.Rounded.CallEnd, colors.error, iconFirst = true)
                SwipeHint("Answer", Icons.Rounded.Call, colors.onSurface, iconFirst = false)
            }
            Surface(
                Modifier
                    .size(knobWidth, if (short) 60.dp else 80.dp)
                    .graphicsLayer { translationX = offset * direction }
                    .draggable(
                        state = rememberDraggableState { delta ->
                            offset = (offset + delta * direction).coerceIn(-limit, limit)
                        },
                        orientation = Orientation.Horizontal,
                        interactionSource = interaction,
                        onDragStopped = {
                            when {
                                offset > limit * 0.7f -> answer()
                                offset < -limit * 0.7f -> decline()
                            }
                            try {
                                animate(offset, 0f, animationSpec = spring) { value, _ -> offset = value }
                            } catch (cancelled: CancellationException) {
                                offset = 0f
                                throw cancelled
                            }
                        },
                    )
                    .onKeyEvent {
                        val enter = it.key == Key.Enter || it.key == Key.DirectionCenter
                        if (enter && it.type == KeyEventType.KeyUp) answer()
                        enter
                    }
                    .focusable()
                    .semantics {
                        contentDescription = "Swipe right to answer, left to decline"
                        role = Role.Button
                        onClick(label = "Answer") {
                            answer()
                            true
                        }
                        customActions = listOf(
                            CustomAccessibilityAction("Decline") {
                                decline()
                                true
                            },
                        )
                    },
                shape = RoundedCornerShape(corner),
                color = call.call,
                contentColor = call.onCall,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Call, contentDescription = null, Modifier.size(32.dp))
                }
            }
        }
    }
}

@Composable
private fun SwipeHint(text: String, icon: ImageVector, color: Color, iconFirst: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (iconFirst) Icon(icon, contentDescription = null, tint = color)
        Text(text, style = MaterialTheme.typography.labelLarge, color = color)
        if (!iconFirst) Icon(icon, contentDescription = null, tint = color)
    }
}
