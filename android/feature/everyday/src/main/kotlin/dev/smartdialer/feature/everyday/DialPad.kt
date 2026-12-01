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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionStyle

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

/** The number typed so far, with the button that erases its last digit. */
@Composable
internal fun Dialed(typed: String, height: Dp, onDelete: () -> Unit, modifier: Modifier = Modifier) {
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
            IconButton(onClick = onDelete, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(
                    Icons.AutoMirrored.Rounded.Backspace,
                    contentDescription = stringResource(R.string.everyday_keypad_delete_description),
                )
            }
        }
    }
}

/** The twelve keys, laid out left to right in every language, as on every phone. */
@Composable
internal fun Keys(sizes: DialSizes, onType: (Char) -> Unit, onVoicemail: (() -> Unit)?) {
    val still = rememberAnimationsRemoved()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(verticalArrangement = Arrangement.spacedBy(sizes.gap)) {
            DialKeys.chunked(3).forEach { row ->
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { key ->
                        val hold = onVoicemail.takeIf { key.digit == '1' }
                        Key(key, sizes.key, still, onType, hold, Modifier.weight(1f).fillMaxHeight())
                    }
                }
            }
        }
    }
}

/** A round key that turns squarer while pressed. Holding 0 types a plus; holding 1 calls voicemail. */
@Composable
private fun Key(
    key: DialKey,
    height: Dp,
    still: Boolean,
    onType: (Char) -> Unit,
    onVoicemail: (() -> Unit)?,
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
    val plus = key.digit == '0'
    val holdLabel = when {
        plus -> stringResource(R.string.everyday_keypad_type_plus)
        onVoicemail != null -> stringResource(R.string.everyday_keypad_call_voicemail)
        else -> null
    }
    Column(
        modifier
            .heightIn(min = height)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(if (pressed) colors.secondaryContainer else colors.surfaceBright)
            .combinedClickable(
                interactionSource = interactions,
                indication = ripple(),
                role = Role.Button,
                onLongClickLabel = holdLabel,
                onLongClick = if (plus) ({ onType('+') }) else onVoicemail,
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
            } else {
                Text(
                    key.letters.ifEmpty { " " },
                    style = MaterialTheme.typography.labelSmall,
                    color = muted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun CallButton(sizes: DialSizes, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(top = sizes.callGap), contentAlignment = Alignment.Center) {
        ActionButton(
            text = stringResource(R.string.everyday_call),
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(0.66f),
            icon = Icons.Rounded.Call,
            style = ActionStyle.Call,
            size = sizes.call,
            enabled = enabled,
        )
    }
}
