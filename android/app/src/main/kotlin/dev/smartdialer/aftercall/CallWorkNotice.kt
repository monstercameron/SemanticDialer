// What a call's notes say about the work on its recordings: how far it is, why it waits, and what
// the user can ask for.

package dev.smartdialer.aftercall

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.R
import dev.smartdialer.model.CallId
import dev.smartdialer.model.Recording
import dev.smartdialer.model.RecordingId
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.model.holding
import dev.smartdialer.recording.RecordingHub
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.Banner
import java.time.Instant
import kotlin.math.roundToInt

/** One thing to say about a call's recordings. */
internal sealed interface CallWorkLine {
    data class Working(val stage: WorkStage, val percent: Int?) : CallWorkLine

    /** Work that has not begun yet, such as while a call is under way. */
    data object Queued : CallWorkLine

    /** The summary is queued until the phone is plugged in; the user can override per call. */
    data object WaitingForPower : CallWorkLine

    data class Waiting(val problem: WorkProblem) : CallWorkLine

    /** A recording was cut short and holds only part of its call. */
    data object CutShort : CallWorkLine

    /** Nothing is waiting and these recordings were not written down: the user can ask for it. */
    data class NotWritten(val recordings: List<RecordingId>) : CallWorkLine
}

/**
 * The finished recordings of a call that began at [callStart] that have none of [lines] in their
 * stretch of it. A call can have several recordings, and one may lack words while others have them.
 */
internal fun unwritten(
    recordings: List<Recording>,
    lines: List<TranscriptLine>,
    callStart: Instant,
): List<RecordingId> {
    val written = lines.mapNotNull { recordings.holding(it.at, callStart)?.id }.toSet()
    // One being made now has no length yet.
    return recordings.filter { (it.complete || !it.duration.isZero) && it.id !in written }.map { it.id }
}

/** What to say about [call]. [unwritten] are its recordings that no transcript line comes from. */
internal fun callWorkLines(
    call: CallId,
    jobs: List<AfterCallJob>,
    progress: WorkProgress?,
    recordings: List<Recording>,
    unwritten: List<RecordingId>,
    pluggedIn: Boolean = true,
): List<CallWorkLine> {
    val own = jobs.filter { it.call == call }
    val running = progress?.takeIf { it.call == call }
    val problem = own.firstNotNullOfOrNull { it.problem }
    val waitingForPower = !pluggedIn &&
        own.isNotEmpty() &&
        own.all { it.stage == WorkStage.Summarize && !it.summarizeNow }
    val work = when {
        running != null -> CallWorkLine.Working(running.stage, running.fraction?.let { (it * 100).roundToInt() })
        own.isEmpty() -> unwritten.takeIf { it.isNotEmpty() }?.let(CallWorkLine::NotWritten)
        problem != null -> CallWorkLine.Waiting(problem)
        waitingForPower -> CallWorkLine.WaitingForPower
        else -> CallWorkLine.Queued
    }
    // A recording being made now is unfinished too, but has no length yet.
    val cut = CallWorkLine.CutShort.takeIf { recordings.any { !it.complete && !it.duration.isZero } }
    return listOfNotNull(cut, work)
}

@Composable
internal fun CallWorkNotice(hub: RecordingHub, call: CallId) {
    val jobs by hub.afterCall.jobs.collectAsState()
    val progress by hub.afterCall.progress.collectAsState()
    val pluggedIn by hub.pluggedIn.collectAsState()
    val recordings by remember(call) { hub.recordingsOf(call) }.collectAsState(emptyList())
    val words by remember(call) { hub.linesOf(call) }.collectAsState(null)
    val saved by remember(call) { hub.savedCallOf(call) }.collectAsState(null)
    // Nothing is called unwritten before the words and the call have been read.
    val missing = words?.let { said -> saved?.let { unwritten(recordings, said, it.startedAt) } }.orEmpty()
    val lines = callWorkLines(call, jobs, progress, recordings, missing, pluggedIn)
    if (lines.isEmpty()) return
    val place = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
    Column {
        lines.forEach { line ->
            when (line) {
                is CallWorkLine.Working -> {
                    val doing = stringResource(
                        if (line.stage == WorkStage.Transcribe) {
                            R.string.work_transcribing
                        } else {
                            R.string.work_summarizing
                        },
                    )
                    val text = line.percent?.let { stringResource(R.string.work_percent, doing, it) } ?: doing
                    Banner(text, Icons.Rounded.HourglassTop, place)
                }

                CallWorkLine.Queued -> Banner(stringResource(R.string.work_pending), Icons.Rounded.HourglassTop, place)

                CallWorkLine.WaitingForPower -> {
                    Banner(
                        stringResource(R.string.work_waiting_for_power),
                        Icons.Rounded.BatteryChargingFull,
                        place,
                    )
                    ActionButton(
                        stringResource(R.string.work_summarize_now),
                        { hub.afterCall.summarizeNow(call) },
                        place,
                        icon = Icons.Rounded.AutoAwesome,
                    )
                }

                is CallWorkLine.Waiting -> {
                    Banner(stringResource(problemText(line.problem)), Icons.Rounded.PauseCircle, place)
                    ActionButton(stringResource(R.string.work_retry), { hub.afterCall.retry(call) }, place)
                }

                CallWorkLine.CutShort -> Banner(stringResource(R.string.work_cut_short), Icons.Rounded.Info, place)

                is CallWorkLine.NotWritten -> ActionButton(
                    stringResource(R.string.work_write_now),
                    { line.recordings.forEach { hub.afterCall.ask(it, call) } },
                    place,
                )
            }
        }
    }
}
