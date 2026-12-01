// Words for the live calls: titles, statuses and timers, in the phone's language and digits.

package dev.smartdialer.feature.calls.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.smartdialer.domain.platform.TimeSource
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.model.CallState
import dev.smartdialer.ui.format.isolate
import dev.smartdialer.ui.format.rememberDurationFormat
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant

/** The clock that call timers run by. Each entry to the call screens provides it. */
internal val LocalCallClock = staticCompositionLocalOf<TimeSource> { error("No call clock provided") }

private const val TICK_MILLIS = 1_000L

/** The name, the formatted number, or why there is neither. Numbers stay left to right. */
@Composable
internal fun titleText(title: CallTitle): String = when (title) {
    is CallTitle.Named -> isolate(title.name)
    is CallTitle.Number -> rememberPhoneNumberFormat().display(title.number)
    CallTitle.Hidden -> stringResource(R.string.calls_title_hidden)
    CallTitle.Conference -> stringResource(R.string.calls_title_conference)
}

/**
 * How long a call that connected at [connectedAt] has lasted, counting up, or null before it
 * connects. It counts with the steady clock, so that changing the time of day does not move it.
 */
@Composable
internal fun rememberElapsed(connectedAt: Instant?): Duration? {
    val clock = LocalCallClock.current
    if (connectedAt == null) return null
    val start = remember(connectedAt, clock) { clock.elapsed() - Duration.between(connectedAt, clock.now()) }
    var elapsed by remember(start) { mutableStateOf(since(start, clock)) }
    LaunchedEffect(start) {
        while (true) {
            elapsed = since(start, clock)
            // Wakes just after the next whole second of the call.
            delay(TICK_MILLIS - (clock.elapsed() - start).toMillis().mod(TICK_MILLIS))
        }
    }
    return elapsed
}

private fun since(start: Duration, clock: TimeSource): Duration = (clock.elapsed() - start).coerceAtLeast(Duration.ZERO)

/** A status as shown, and as a screen reader says it: a timer is read as a length. */
internal data class Status(val shown: String, val spoken: String = shown)

/**
 * What [call] is doing. With [listed] it stands in a list under the front call, where a call in
 * progress reads "Connected" rather than its timer. [withSim] adds the SIM's name.
 */
@Composable
internal fun callStatus(call: CallerView, listed: Boolean = false, withSim: Boolean = false): Status {
    val elapsed = rememberElapsed(call.connectedAt)
    val durations = rememberDurationFormat()
    val length = elapsed?.let(durations::clock)
    val status = when (call.state) {
        CallState.Ringing -> Status(stringResource(R.string.calls_status_incoming))

        CallState.Dialing -> Status(stringResource(R.string.calls_status_calling))

        CallState.Active -> when {
            listed -> Status(stringResource(R.string.calls_status_connected))

            length == null -> Status(stringResource(R.string.calls_status_active))

            else -> Status(
                length,
                stringResource(R.string.calls_timer_description, durations.spoken(elapsed)),
            )
        }

        CallState.Holding -> if (length == null) {
            Status(stringResource(R.string.calls_status_on_hold))
        } else {
            Status(
                stringResource(R.string.calls_status_on_hold_timed, length),
                stringResource(R.string.calls_status_on_hold_timed, durations.spoken(elapsed)),
            )
        }

        CallState.ChoosingSim -> Status(stringResource(R.string.calls_status_choosing_sim))

        CallState.Disconnecting, CallState.Disconnected -> Status(stringResource(R.string.calls_status_ending))
    }
    val sim = call.simName?.takeIf { withSim } ?: return status
    return Status(
        stringResource(R.string.calls_status_with_sim, status.shown, isolate(sim)),
        stringResource(R.string.calls_status_with_sim, status.spoken, isolate(sim)),
    )
}

/** What a call is doing in words that do not tick, for announcing a change. */
@Composable
internal fun stateWords(state: CallState): String = stringResource(
    when (state) {
        CallState.Ringing -> R.string.calls_status_incoming
        CallState.Dialing -> R.string.calls_status_calling
        CallState.Active -> R.string.calls_status_active
        CallState.Holding -> R.string.calls_status_on_hold
        CallState.ChoosingSim -> R.string.calls_status_choosing_sim
        CallState.Disconnecting, CallState.Disconnected -> R.string.calls_status_ending
    },
)

/** A status line above the caller's name. A running timer is never announced by itself. */
@Composable
internal fun StatusLine(status: Status, modifier: Modifier = Modifier) {
    Text(
        status.shown,
        modifier.semantics { contentDescription = status.spoken },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}
