@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.everyday

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.model.SPEED_DIAL_KEYS
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.format.isolate

/** A key and the letters printed under it. Both are the same in every language. */
internal data class DialKey(val digit: Char, val letters: String)

internal val DialKeys = listOf(
    DialKey('1', ""), DialKey('2', "ABC"), DialKey('3', "DEF"),
    DialKey('4', "GHI"), DialKey('5', "JKL"), DialKey('6', "MNO"),
    DialKey('7', "PQRS"), DialKey('8', "TUV"), DialKey('9', "WXYZ"),
    DialKey('*', ""), DialKey('0', "+"), DialKey('#', ""),
)

/** Keys at least this tall have room for their letters. */
private val lettersFrom = 52.dp

/** The number typed so far, with the button that erases its last digit (or clears on hold). */
@Composable
internal fun Dialed(
    typed: String,
    height: Dp,
    onDelete: () -> Unit,
    onClear: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    Box(modifier.fillMaxWidth().heightIn(min = height), contentAlignment = Alignment.Center) {
        val type = MaterialTheme.typography
        Text(
            typed,
            Modifier.fillMaxWidth().padding(horizontal = 52.dp),
            // A phone number reads left to right in every language.
            style = (if (height < 56.dp) type.headlineMedium else type.displaySmall)
                .copy(textDirection = TextDirection.Ltr),
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            // The last digits typed matter most.
            overflow = TextOverflow.StartEllipsis,
        )
        if (typed.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(48.dp)
                    .clip(CircleShape)
                    .combinedClickable(
                        role = Role.Button,
                        onClickLabel = stringResource(R.string.everyday_keypad_delete_description),
                        onClick = onDelete,
                        onLongClickLabel = stringResource(R.string.everyday_keypad_clear_description),
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onClear()
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = stringResource(R.string.everyday_keypad_delete_description),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** What holding the keys 1 to 9 does before a number has been started. */
internal class DialShortcuts(
    val voicemail: () -> Unit,
    val speedDial: (Int) -> Unit,
    /** Who each assigned speed dial key calls, in words. */
    val assigned: Map<Int, String> = emptyMap(),
)

/** What holding one key does, and what a screen reader calls it. */
private class Hold(val label: String, val act: () -> Unit)

@Composable
private fun holdOf(digit: Char, shortcuts: DialShortcuts?, onType: (Char) -> Unit): Hold? {
    if (digit == '0') return Hold(stringResource(R.string.everyday_keypad_type_plus)) { onType('+') }
    if (shortcuts == null) return null
    if (digit == '1') {
        return Hold(stringResource(R.string.everyday_keypad_call_voicemail), shortcuts.voicemail)
    }
    val key = digit.digitToIntOrNull()?.takeIf { it in SPEED_DIAL_KEYS } ?: return null
    val who = shortcuts.assigned[key]
    val label = if (who == null) {
        stringResource(R.string.everyday_speed_set, key)
    } else {
        stringResource(R.string.everyday_call_action, isolate(who))
    }
    return Hold(label) { shortcuts.speedDial(key) }
}

/** The twelve keys, laid out left to right in every language, as on every phone. */
@Composable
internal fun Keys(sizes: DialSizes, onType: (Char) -> Unit, shortcuts: DialShortcuts?) {
    val still = rememberAnimationsRemoved()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(sizes.gap)) {
            DialKeys.chunked(3).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        val hold = holdOf(key.digit, shortcuts, onType)
                        Key(key, sizes.key, still, onType, hold, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

/**
 * A round key that turns squarer while pressed. Holding 0 types a plus, holding 1 calls voicemail
 * and holding 2 to 9 is speed dial.
 */
@Composable
private fun Key(
    key: DialKey,
    height: Dp,
    still: Boolean,
    onType: (Char) -> Unit,
    hold: Hold?,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 16.dp else height / 2,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(still),
        label = "key corner",
    )
    val colors = MaterialTheme.colorScheme
    val tall = height >= lettersFrom
    Column(
        modifier
            .heightIn(min = height)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(if (pressed) colors.secondaryContainer else colors.surfaceBright)
            .combinedClickable(
                interactionSource = interactions,
                indication = ripple(),
                role = Role.Button,
                onLongClickLabel = hold?.label,
                onLongClick = hold?.act,
                onClick = { onType(key.digit) },
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            key.digit.toString(),
            style = if (tall) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
            color = if (pressed) colors.onSecondaryContainer else colors.onSurface,
            maxLines = 1,
        )
        // Short keys have no room for the letters.
        if (tall) {
            val muted = if (pressed) colors.onSecondaryContainer else colors.onSurfaceVariant
            if (key.digit == '1') {
                Icon(
                    Icons.Rounded.Voicemail,
                    contentDescription = stringResource(R.string.everyday_keypad_voicemail),
                    Modifier.size(14.dp),
                    tint = muted,
                )
            } else if (key.letters.isNotEmpty()) {
                Text(
                    key.letters,
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun CallButton(sizes: DialSizes, enabled: Boolean, onClick: () -> Unit, onSpeedDial: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().padding(top = sizes.callGap), contentAlignment = Alignment.Center) {
        FilledTonalIconButton(
            onClick = onSpeedDial,
            modifier = Modifier.align(Alignment.CenterStart).padding(start = 12.dp).size(56.dp),
            shape = CircleShape,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = scheme.surfaceContainerHigh,
                contentColor = scheme.onSurface,
            ),
        ) {
            Icon(
                Icons.Rounded.Bolt,
                contentDescription = stringResource(R.string.everyday_speed_title),
                modifier = Modifier.size(26.dp),
            )
        }
        ActionButton(
            text = stringResource(R.string.everyday_call),
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(0.56f),
            icon = Icons.Rounded.Call,
            style = ActionStyle.Call,
            size = sizes.call,
            enabled = enabled,
        )
    }
}
