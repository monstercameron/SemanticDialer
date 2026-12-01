package dev.smartdialer.phone

import android.graphics.Bitmap
import android.telecom.Call
import dev.smartdialer.platform.telecom.screening.EmergencyStanding

// Which call notifications should be up, and when the call screen has to be opened without one.
// Plain functions, so they can be tested without a phone.

/** What the notifications need to know about one call. */
internal data class CallSnapshot(
    val key: Int,
    val state: Int,
    /** The other party's number, only when it may be shown. Do Not Disturb matches callers by it. */
    val number: String?,
    val conference: Boolean = false,
    /** When the call connected, in wall-clock milliseconds, or 0 before that. */
    val connectedAt: Long = 0,
    /** `Call.Details.getCallerNumberVerificationStatus`: what the carrier said about the number. */
    val verification: Int = 0,
    /** The contact's name, once it is known and where contacts may be read. */
    val name: String? = null,
    /** Do Not Disturb keeps this call from opening the call screen; see [heldByDoNotDisturb]. */
    val held: Boolean = false,
    /** The still picture of the caller's saved portrait, once it is decoded. */
    val picture: Bitmap? = null,
    /** The caller's saved portrait asks for the whole screen while the phone is in use. */
    val fillsScreen: Boolean = false,
    /** Manual screening meets the current consent, capability and call gates. */
    val canScreen: Boolean = false,
)

/**
 * Whether Do Not Disturb keeps a ringing call from opening the call screen by itself. [suppressed]
 * is what Android says of the call, from Android 14; where it says nothing, the screen opens. A call
 * that is or may be an emergency callback is never held. While that is still being looked into, the
 * screen waits for the answer, which comes within a moment either way.
 */
internal fun heldByDoNotDisturb(suppressed: Boolean?, emergency: EmergencyStanding): Boolean =
    suppressed == true && emergency != EmergencyStanding.Possible

/** How the phone is being used at this moment. */
internal data class ScreenSituation(
    /** The real-call screen is in front. */
    val callScreenShown: Boolean,
    /** The phone is awake. */
    val interactive: Boolean,
    /** The lock screen is up. */
    val locked: Boolean,
    /** Do Not Disturb is on in some form. */
    val doNotDisturb: Boolean = false,
)

/**
 * The notification for a ringing call. A [loud] one goes to the incoming channel, and drops down as a
 * banner or opens the call screen. A quiet one waits in the shade on the current calls channel,
 * because the call screen already shows the call or the incoming channel may not interrupt.
 */
internal data class IncomingAlert(val call: CallSnapshot, val loud: Boolean)

/** What the call named in the ongoing notification is doing. */
internal enum class OngoingStatus { ChooseSim, Calling, Active, OnHold }

/** The notification for a call that has been answered or is being placed. */
internal data class OngoingAlert(val call: CallSnapshot, val status: OngoingStatus)

/** The call notifications that should be up. */
internal data class AlertPlan(val incoming: IncomingAlert? = null, val ongoing: OngoingAlert? = null)

/**
 * The notifications for [calls] (conference members left out), given what [previous] put up.
 * [canAlert] says whether notifications are on and the incoming channel may still interrupt. A banner
 * that has given way to the call screen comes back only once the user is away from that screen on an
 * unlocked, awake phone, so that the power button does not wake the phone again.
 */
internal fun planAlerts(
    calls: List<CallSnapshot>,
    screen: ScreenSituation,
    previous: AlertPlan?,
    canAlert: Boolean,
): AlertPlan {
    val incoming = calls.firstOrNull { it.state == Call.STATE_RINGING }?.let { ringing ->
        val before = previous?.incoming?.takeIf { it.call.key == ringing.key }
        val loud = when {
            // A notification sent to a channel that is off would not appear at all.
            !canAlert || screen.callScreenShown -> false

            before == null || before.loud -> true

            else -> screen.interactive && !screen.locked
        }
        IncomingAlert(ringing, loud)
    }
    val others = calls.filter { it.state != Call.STATE_RINGING && !isOver(it.state) }
    val ongoing = frontIndex(others.map { it.state })?.let { index ->
        val call = others[index]
        val status = when (call.state) {
            Call.STATE_SELECT_PHONE_ACCOUNT -> OngoingStatus.ChooseSim

            Call.STATE_ACTIVE -> OngoingStatus.Active

            Call.STATE_HOLDING -> OngoingStatus.OnHold

            // Dialing, connecting, or not yet anything else.
            else -> OngoingStatus.Calling
        }
        OngoingAlert(call, status)
    }
    return AlertPlan(incoming, ongoing)
}

/**
 * Whether the app has to open the call screen itself for a newly ringing call, or for one that was
 * [held][CallSnapshot.held] until now. A locked or sleeping phone otherwise always gets it: a
 * missing permission or the user's settings can stop the notification from opening it, without the
 * app being told. No banner shows there, and opening the screen twice shows it once. On a phone in
 * use the banner is enough, and the screen would only cover it, so it is opened only when there can
 * be no banner, or when the caller's portrait asks for the whole screen. The portrait is read
 * while the call already rings, so the screen opens when that is first known, and only once; never
 * for this reason while Do Not Disturb is on. A caller whom Do Not Disturb keeps out does not get
 * the screen opened.
 */
internal fun mustOpenScreen(
    previous: AlertPlan?,
    plan: AlertPlan,
    screen: ScreenSituation,
    canAlert: Boolean,
): Boolean {
    val ringing = plan.incoming?.call ?: return false
    if (screen.callScreenShown || ringing.held) return false
    // A call that was held until now counts as new.
    val before = previous?.incoming?.call?.takeIf { it.key == ringing.key && !it.held }
    if (before == null && (!canAlert || screen.locked || !screen.interactive)) return true
    val inUse = screen.interactive && !screen.locked && !screen.doNotDisturb
    return inUse && ringing.fillsScreen && before?.fillsScreen != true
}

/** Which notification the call service runs in the foreground with. */
internal enum class Foreground { Ongoing, Incoming }

/** The ongoing call's when there is one, else the ringing call's, else none. */
internal fun foregroundOf(plan: AlertPlan): Foreground? = when {
    plan.ongoing != null -> Foreground.Ongoing
    plan.incoming != null -> Foreground.Incoming
    else -> null
}

/** What a button in a call notification asks for. */
internal enum class NotificationAction { Decline, HangUp }

/** Whether [action] still makes sense for a call in [state]. A late Decline never ends a call. */
internal fun stillApplies(action: NotificationAction, state: Int): Boolean = when (action) {
    NotificationAction.Decline -> state == Call.STATE_RINGING
    NotificationAction.HangUp -> state != Call.STATE_RINGING && !isOver(state)
}
