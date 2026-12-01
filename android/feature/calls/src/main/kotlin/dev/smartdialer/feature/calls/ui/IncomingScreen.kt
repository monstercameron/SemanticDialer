package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.state.RegionHint
import dev.smartdialer.feature.calls.state.avatarName
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.R as UiR

/** A ringing call, over the portrait when there is one. */
@Composable
internal fun IncomingScreen(
    view: CallsView,
    call: CallerView,
    actions: CallActions,
    answerStyle: AnswerStyle,
    extras: CallExtras,
    modifier: Modifier = Modifier,
) {
    val notice = rememberNotice()
    val answers = Answers(
        onAnswer = { actions.answer(call.id) },
        onDecline = { actions.decline(call.id) },
        onScreen = extras.onScreen ?: notice::show,
        onTakeMessage = extras.onTakeMessage ?: notice::show,
        onReply = extras.onReply ?: notice::show,
    )
    val controls: @Composable (CallSize) -> Unit = { size ->
        TouchGuard(extras.incoming.touchBlocked) {
            AnswerControls(answerStyle, size, answers, touchBlocked = extras.incoming.touchBlocked) {
                if (extras.incoming.touchBlocked) CoveredLine(onArtwork = extras.incoming.artwork != null)
                extras.incoming.above?.invoke()
                // Only where a button can need it.
                val unfinished = extras.onScreen == null || extras.onTakeMessage == null || extras.onReply == null
                if (unfinished) NoticeLine(notice)
            }
        }
    }
    val textCall = stringResource(R.string.calls_text_incoming).takeIf { view.rtt.offeredAtRing }
    val found = listOfNotNull(textCall) + signalLines(extras.incoming.signals)
    val artwork = extras.incoming.artwork
    if (artwork != null) {
        val others = view.others.size
        val waiting = if (others > 0) {
            pluralStringResource(UiR.plurals.ui_count_other_calls, others, others)
        } else {
            null
        }
        val lines = listOfNotNull(verificationLine(view.verification)) + found + listOfNotNull(waiting)
        PortraitIncoming(
            artwork,
            regionLine(view.region, extras),
            controls,
            modifier,
            lines,
            status = callStatus(call, withSim = true).shown,
        )
        return
    }
    CallSurface(modifier) {
        CallLayout(
            caller = { size ->
                StatusLine(callStatus(call, withSim = true))
                CallerName(titleText(call.title), size)
                (extras.incoming.detail ?: verificationLine(view.verification))?.let { CallerLine(it) }
                found.forEach { CallerLine(it) }
                regionLine(view.region, extras)?.let { PlaceLine(it) }
                Spacer(Modifier.height(if (size.short) 8.dp else 16.dp))
                val picture = extras.picture
                if (picture != null) {
                    SmallPortrait(picture, size.avatar(168.dp))
                } else {
                    Avatar(call.title.avatarName, size = size.avatar(168.dp), shaped = true, spam = call.spam)
                }
                val others = view.others.size
                if (others > 0) {
                    CallerLine(
                        pluralStringResource(UiR.plurals.ui_count_other_calls, others, others),
                        Modifier.padding(top = size.gap),
                    )
                }
            },
            controls = {},
            pinned = { controls(it) },
        )
    }
}

/** Only what the carrier reported. Nothing is said when it did not check. */
@Composable
private fun verificationLine(verification: CallerVerification): String? = when (verification) {
    CallerVerification.Passed -> stringResource(R.string.calls_incoming_verified)
    CallerVerification.Failed -> stringResource(R.string.calls_incoming_verification_failed)
    CallerVerification.NotChecked -> null
}

@Composable
private fun regionLine(region: RegionHint, extras: CallExtras): String? = extras.incoming.region ?: when (region) {
    RegionHint.None -> null

    RegionHint.Unknown -> stringResource(R.string.calls_incoming_region_unknown)

    is RegionHint.Set -> isolate(regionName(region.region))

    is RegionHint.Guess ->
        stringResource(R.string.calls_incoming_region_guess, isolate(regionName(region.region)))
}

/** One line about where the call is from, with a pin. */
@Composable
internal fun PlaceLine(text: String, modifier: Modifier = Modifier) {
    Surface(modifier, color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurfaceVariant) {
        PlaceRow(text)
    }
}

@Composable
internal fun PlaceRow(text: String) {
    Row(
        Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.LocationOn, contentDescription = null, Modifier.size(16.dp))
        Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall)
    }
}
