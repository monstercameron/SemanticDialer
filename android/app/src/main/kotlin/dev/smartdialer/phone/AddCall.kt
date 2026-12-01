// Add call, from the call screen: the keypad, from which a second call is placed. Android holds the
// first call by itself when the second goes out. Nothing here places a call.

package dev.smartdialer.phone

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.widget.Toast
import dev.smartdialer.MainActivity
import dev.smartdialer.R
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneCall

/**
 * Whether a second call may be added to [call] now: it is still there, connected or on hold, and
 * Android says another may be added ([androidAllows]).
 */
internal fun mayAddCallTo(calls: List<PhoneCall>, call: CallId, androidAllows: Boolean): Boolean {
    val asked = calls.firstOrNull { it.id == call } ?: return false
    return androidAllows && (asked.state == CallState.Active || asked.state == CallState.Holding)
}

/**
 * Opens the keypad for a call added to the one asked about. A locked phone is unlocked first, since
 * the keypad and the contacts do not show over the lock screen. [allowed] is asked again after.
 */
internal fun Activity.openKeypadToAddCall(allowed: () -> Boolean) {
    fun say(text: Int) = Toast.makeText(applicationContext, text, Toast.LENGTH_LONG).show()

    fun open() {
        if (!allowed()) {
            say(R.string.add_call_refused)
            return
        }
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_DIAL)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
    }
    if (!allowed()) {
        say(R.string.add_call_refused)
        return
    }
    val keyguard = getSystemService(KeyguardManager::class.java)
    if (keyguard?.isKeyguardLocked != true) {
        open()
        return
    }
    keyguard.requestDismissKeyguard(
        this,
        object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = open()

            override fun onDismissError() = say(R.string.add_call_unlock)
        },
    )
}
