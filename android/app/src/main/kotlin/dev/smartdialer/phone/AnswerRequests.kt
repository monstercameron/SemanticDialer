// The only way a notification can answer a call: a fresh press of its Answer button, which this
// process put up. Opening the call screen any other way, or showing it again, never answers.

package dev.smartdialer.phone

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import java.util.UUID

/** Proof, usable once, that this process put up the Answer button that was pressed. */
internal const val EXTRA_ANSWER_TICKET = "dev.smartdialer.extra.ANSWER_TICKET"

/**
 * The tickets of the Answer buttons now up, one for each call. They live in memory only, so no
 * button, intent or saved state from an earlier process can answer anything. Main thread only.
 */
internal class AnswerTickets(private val fresh: () -> String = { UUID.randomUUID().toString() }) {
    private val open = HashMap<Int, String>()

    /** The ticket for the call [key]'s Answer button, the same until it is used or the call goes. */
    fun ticketFor(key: Int): String = open.getOrPut(key, fresh)

    /** Uses the call [key]'s ticket. False when [ticket] is not it, or it has been used. */
    fun redeem(key: Int, ticket: String?): Boolean = ticket != null && open.remove(key, ticket)

    fun revoke(key: Int) {
        open.remove(key)
    }

    fun clear() = open.clear()
}

/** What the call screen was opened with, as far as answering depends on it. */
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
internal fun callToAnswer(request: ScreenRequest, tickets: AnswerTickets): Int? {
    if (request.action != CallActivity.ACTION_ANSWER) return null
    if (request.recreated || request.fromHistory) return null
    return request.key.takeIf { tickets.redeem(it, request.ticket) }
}

/**
 * The Answer button of a notification about the call [key]. It opens the call screen directly, as
 * answering from a notification must, and can be sent once.
 */
internal fun answerIntent(context: Context, key: Int): PendingIntent = PendingIntent.getActivity(
    context,
    key,
    Intent(context, CallActivity::class.java)
        .setAction(CallActivity.ACTION_ANSWER)
        .putExtra(EXTRA_CALL_KEY, key)
        .putExtra(EXTRA_ANSWER_TICKET, LiveCalls.answers.ticketFor(key))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_ONE_SHOT,
    pressedElsewhere(),
)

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
