// Answer and Screen require a fresh press of the corresponding notification button.

package dev.smartdialer.phone

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import java.util.UUID

/** Proof, usable once, that this process put up the button that was pressed. */
internal const val EXTRA_CALL_TICKET = "dev.smartdialer.extra.CALL_TICKET"

/**
 * The tickets of one kind of button now up, one per call. They live in memory only, so no button,
 * intent or saved state from an earlier process can act on a call. Main thread only.
 */
internal class CallButtonTickets(private val fresh: () -> String = { UUID.randomUUID().toString() }) {
    private val open = HashMap<Int, String>()

    /** The ticket for the call [key]'s button, the same until it is used or the call goes. */
    fun ticketFor(key: Int): String = open.getOrPut(key, fresh)

    /** Uses the call [key]'s ticket. False when [ticket] is not it, or it has been used. */
    fun redeem(key: Int, ticket: String?): Boolean = ticket != null && open.remove(key, ticket)

    fun revoke(key: Int) {
        open.remove(key)
    }

    fun clear() = open.clear()
}

/** What the call screen was opened with, as far as a notification button depends on it. */
internal data class ScreenRequest(
    val action: String?,
    val key: Int,
    val ticket: String?,
    /** Opened again from the list of recent apps, which repeats an old intent. */
    val fromHistory: Boolean,
    /** The screen is being made again from saved state, with the intent it first had. */
    val recreated: Boolean,
)

/**
 * The call that [request] is a fresh press of Answer for, or null. The ticket is used up, so the
 * same intent can never answer twice.
 */
internal fun callToAnswer(request: ScreenRequest, tickets: CallButtonTickets): Int? =
    callFor(request, CallActivity.ACTION_ANSWER, tickets)

internal fun callToScreen(request: ScreenRequest, tickets: CallButtonTickets): Int? =
    callFor(request, CallActivity.ACTION_SCREEN, tickets)

private fun callFor(request: ScreenRequest, action: String, tickets: CallButtonTickets): Int? {
    if (request.action != action) return null
    if (request.recreated || request.fromHistory) return null
    return request.key.takeIf { tickets.redeem(it, request.ticket) }
}

/**
 * The Answer button of a notification about the call [key]. It opens the call screen directly, as
 * answering from a notification must, and can be sent once.
 */
internal fun answerIntent(context: Context, key: Int): PendingIntent =
    callButtonIntent(context, key, CallActivity.ACTION_ANSWER, LiveCalls.answers)

/** Starts manual screening of this call and opens its screen directly from the notification. */
internal fun screeningIntent(context: Context, key: Int): PendingIntent =
    callButtonIntent(context, key, CallActivity.ACTION_SCREEN, LiveCalls.screens)

private fun callButtonIntent(context: Context, key: Int, action: String, tickets: CallButtonTickets): PendingIntent {
    val ticket = tickets.ticketFor(key)
    return PendingIntent.getActivity(
        context,
        key,
        Intent(context, CallActivity::class.java)
            .setAction(action)
            // Extras are ignored when Android matches PendingIntents. Include the ticket in its identity.
            .setData(Uri.fromParts("smartdialer-call", ticket, null))
            .putExtra(EXTRA_CALL_KEY, key)
            .putExtra(EXTRA_CALL_TICKET, ticket)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT,
        pressedElsewhere(),
    )
}

/**
 * Another app can press this button for the user, as the app of a watch that copies the phone's
 * notifications does. From Android 14 the button's maker has to say that its screen may then open.
 * Not tried with any watch.
 */
private fun pressedElsewhere(): Bundle? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
    // The narrower values that replace this one do not exist on Android 14 and 15.
    @Suppress("DEPRECATION")
    return ActivityOptions.makeBasic()
        .setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        .toBundle()
}
