package dev.smartdialer.feature.calls.state

import androidx.compose.runtime.Immutable
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.calls.recording.RecordingUi
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.AudioRouteKind
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.CallerVerification
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.RegionCode
import dev.smartdialer.model.RttSession
import dev.smartdialer.model.SimId
import java.time.Instant

/** Who the other end of a call is. The UI words it and formats the number. */
@Immutable
sealed interface CallTitle {
    /** Someone whose name is known. [number] is theirs when it is shown. */
    data class Named(val name: String, val number: PhoneNumber? = null) : CallTitle

    data class Number(val number: PhoneNumber) : CallTitle

    /** The number is withheld or unknown. */
    data object Hidden : CallTitle

    data object Conference : CallTitle
}

/** The name to draw a picture from. Only a person has one; everything else gets the neutral picture. */
val CallTitle.avatarName: String get() = (this as? CallTitle.Named)?.name.orEmpty()

/** One call as a screen names it. */
@Immutable
data class CallerView(
    val id: CallId,
    val title: CallTitle,
    val state: CallState,
    /** Null until the call connects. */
    val connectedAt: Instant? = null,
    /** The SIM's own label, if the phone gives one. */
    val simName: String? = null,
    /** This member of a conference can be taken out of it. */
    val canSeparate: Boolean = false,
    /** The caller is marked as likely spam. A contact never is. */
    val spam: Boolean = false,
)

/** Where a ringing caller seems to be. [Guess] and [Set] carry regions of the rules table. */
@Immutable
sealed interface RegionHint {
    /** Nothing is said. */
    data object None : RegionHint

    /** Guessed from the number. */
    data class Guess(val region: RegionCode) : RegionHint

    /** Set by the user for this person. */
    data class Set(val region: RegionCode) : RegionHint

    data object Unknown : RegionHint
}

/** One SIM that can be chosen. A null [name] is numbered by the screen. */
@Immutable
data class SimOption(val id: SimId, val name: String?)

/** One output for the call's sound. */
@Immutable
data class RouteOption(val id: AudioRouteId, val kind: AudioRouteKind, val deviceName: String?, val selected: Boolean)

/** The microphone and sound outputs. */
@Immutable
data class AudioView(
    val muted: Boolean = false,
    val speakerOn: Boolean = false,
    /** Where the Speaker button leads, or null when there is nowhere to switch to. */
    val speakerTarget: AudioRouteId? = null,
    val routes: List<RouteOption> = emptyList(),
)

/** What the front call allows right now. */
@Immutable
data class FrontControls(
    val held: Boolean = false,
    val holdEnabled: Boolean = false,
    val canSwap: Boolean = false,
    /** The merge to ask for, or null when Android allows none. */
    val merge: CallAction.Merge? = null,
    /** The ringing call can be declined with a text message. */
    val canReply: Boolean = false,
)

/** Everything the call screens draw about the live calls. */
@Immutable
data class CallsView(
    /** The call that needs attention first, or null when there is none. */
    val front: CallerView? = null,
    /** The other calls that stand on their own and are not over. */
    val others: List<CallerView> = emptyList(),
    /** Who is in the front call, when it is a conference. */
    val members: List<CallerView> = emptyList(),
    val controls: FrontControls = FrontControls(),
    val audio: AudioView = AudioView(),
    val verification: CallerVerification = CallerVerification.NotChecked,
    val region: RegionHint = RegionHint.None,
    /** The keypad keys sent during the front call. */
    val typed: String = "",
    /** Keys of the dialed string that wait for the user's go-ahead. */
    val waitingToSend: String? = null,
    /** The SIMs offered while the front call waits for one. */
    val sims: List<SimOption> = emptyList(),
    val recording: RecordingUi = RecordingUi.Unavailable,
    /** The front call's real-time text. */
    val rtt: RttSession = RttSession(),
)
