@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.everyday

import android.widget.Toast
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.Contact
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private const val MAX_DIGITS = 32

/** Heights of the dialing controls, chosen so that all of them fit the page. */
private data class DialSizes(val dialed: Dp, val key: Dp, val gap: Dp, val callGap: Dp, val call: ActionSize)

private fun dialSizes(height: Dp, wide: Boolean): DialSizes = when {
    // A phone on its side: share what is left between the four rows of keys.
    height < ShortHeight -> {
        val fixed = 40.dp + 56.dp + 6.dp + 16.dp + 6.dp * 3
        DialSizes(40.dp, ((height - fixed) / 4).coerceIn(36.dp, 48.dp), 6.dp, 6.dp, ActionSize.Medium)
    }

    // Narrow and not very tall: keep room for at least one match above the keys.
    !wide && height < 640.dp -> DialSizes(56.dp, 52.dp, 6.dp, 8.dp, ActionSize.Medium)

    else -> DialSizes(64.dp, 64.dp, 8.dp, 12.dp, ActionSize.Large)
}

@Composable
internal fun KeypadPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val store = rememberEverydayStore()
    val request = app.dialRequest
    LaunchedEffect(request) {
        if (request != null) {
            store.dialed = request.take(MAX_DIGITS)
            app.dialRequest = null
        }
    }
    val typed = store.dialed
    val matches = matchContacts(typed, SampleData.contacts).take(3)
    val open: (String, Page) -> Unit = { name, page ->
        app.person = name
        navigator.open(page)
    }
    val context = LocalContext.current
    val dialer = LocalKeypadDialer.current
    val say: (String) -> Unit = { Toast.makeText(context, it.trim(), Toast.LENGTH_LONG).show() }
    val call: () -> Unit = {
        // The number as it is now, not as it was when this was last drawn.
        val number = store.dialed
        if (number.isNotEmpty()) {
            when (val answer = dialer.call(number)) {
                DialAnswer.Placed -> store.dialed = ""

                is DialAnswer.Stayed -> answer.message?.let(say)

                is DialAnswer.Preview -> {
                    say(context.getString(R.string.keypad_preview, answer.reason.orEmpty()))
                    open(contactWithNumber(number, SampleData.contacts)?.name ?: number, Page.InCall)
                }
            }
        }
    }
    val voicemail: () -> Unit = {
        when (val answer = dialer.voicemail()) {
            DialAnswer.Placed -> Unit

            is DialAnswer.Stayed -> answer.message?.let(say)

            is DialAnswer.Preview ->
                say(context.getString(R.string.keypad_no_voicemail, answer.reason.orEmpty()))
        }
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val sizes = dialSizes(maxHeight, wide)

        val dialing: @Composable () -> Unit = {
            Dialed(typed, sizes.dialed, onDelete = { store.dialed = store.dialed.dropLast(1) })
            Keys(
                sizes,
                onType = { if (store.dialed.length < MAX_DIGITS) store.dialed += it },
                // Holding 1 means voicemail only before a number has been started.
                onVoicemail = voicemail.takeIf { typed.isEmpty() },
            )
            Box(Modifier.fillMaxWidth().padding(top = sizes.callGap), contentAlignment = Alignment.Center) {
                ActionButton(
                    text = "Call",
                    onClick = call,
                    modifier = Modifier.fillMaxWidth(0.66f),
                    icon = Icons.Rounded.Call,
                    style = ActionStyle.Call,
                    size = sizes.call,
                    enabled = typed.isNotEmpty(),
                )
            }
        }
        val padding = Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 12.dp)

        if (wide) {
            Row(padding, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Matches(typed, matches, open, Alignment.Center, Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.widthIn(max = 380.dp)) { dialing() }
                }
            }
        } else {
            Column(padding) {
                Matches(typed, matches, open, Alignment.BottomCenter, Modifier.weight(1f).fillMaxWidth())
                dialing()
            }
        }
    }
}

/** Contacts that match the typed digits. It scrolls when there is not room for all of them. */
@Composable
private fun Matches(
    typed: String,
    matches: List<Contact>,
    open: (String, Page) -> Unit,
    alignment: Alignment,
    modifier: Modifier = Modifier,
) {
    Box(modifier, contentAlignment = alignment) {
        if (typed.isEmpty()) return@Box
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SegmentedGroup {
                matches.forEach { contact ->
                    ListRow(
                        title = contact.name,
                        supporting = contact.number,
                        leading = { Avatar(contact.name) },
                        onClick = { open(contact.name, Page.Contact) },
                    )
                }
                if (matches.isEmpty()) {
                    ListRow(
                        title = "Add to contacts",
                        icon = Icons.Rounded.PersonAdd,
                        onClick = { open(typed, Page.Contact) },
                    )
                }
            }
        }
    }
}

@Composable
private fun Dialed(typed: String, height: Dp, onDelete: () -> Unit) {
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.Center) {
        Text(
            typed,
            Modifier.fillMaxWidth().padding(horizontal = 52.dp),
            style = if (height <
                56.dp
            ) {
                MaterialTheme.typography.headlineMedium
            } else {
                MaterialTheme.typography.displaySmall
            },
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
            // The last digits typed matter most.
            overflow = TextOverflow.StartEllipsis,
        )
        if (typed.isNotEmpty()) {
            IconButton(onClick = onDelete, modifier = Modifier.align(Alignment.CenterEnd)) {
                Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = "Delete digit")
            }
        }
    }
}

@Composable
private fun Keys(sizes: DialSizes, onType: (Char) -> Unit, onVoicemail: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(sizes.gap)) {
        DialKeys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    val hold = onVoicemail.takeIf { key.digit == '1' }
                    Key(key, sizes.key, onType, hold, Modifier.weight(1f))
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
    onType: (Char) -> Unit,
    onVoicemail: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 16.dp else height / 2,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "key corner",
    )
    val colors = MaterialTheme.colorScheme
    // Room for a digit and its letters at the current font size.
    val tall = with(LocalDensity.current) { height >= 36.sp.toDp() + 16.sp.toDp() }
    val plus = key.digit == '0'
    val holdLabel = when {
        plus -> stringResource(R.string.keypad_type_plus)
        onVoicemail != null -> stringResource(R.string.keypad_call_voicemail)
        else -> null
    }
    Column(
        modifier
            .height(height)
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
                    contentDescription = stringResource(R.string.keypad_voicemail),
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
