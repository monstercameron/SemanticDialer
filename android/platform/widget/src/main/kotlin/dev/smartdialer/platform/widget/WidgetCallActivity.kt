package dev.smartdialer.platform.widget

import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

/**
 * Handles a tap on a widget entry, without a screen of its own. It is not exported, so no other app
 * can start it; the home screen reaches it only through the widgets' own pending intents.
 */
class WidgetCallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A screen Android builds again must not call again.
        if (savedInstanceState == null) tapped(intent)
        finish()
    }

    private fun tapped(tap: Intent) {
        val router = widgetCallRouter(this)
        val outcome = WidgetTap(
            locked = { getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false },
            numbers = WidgetData(this),
            place = { router.place(it) },
        ).handle(
            requestedEntry(
                tap.action,
                tap.getStringExtra(EXTRA_SOURCE),
                tap.getLongExtra(EXTRA_ROW, -1),
                tap.getStringExtra(EXTRA_CHECK),
            ),
        )
        when (outcome) {
            TapOutcome.Ignored, TapOutcome.Done -> Unit

            TapOutcome.Changed -> {
                say(R.string.widget_entry_changed)
                WidgetUpdates.inBackground(this)
                open(openAppIntent(this))
            }

            is TapOutcome.Keypad -> {
                say(
                    when (outcome.reason) {
                        KeypadReason.CheckFirst -> R.string.widget_check_number
                        KeypadReason.NotDefaultDialer -> R.string.widget_not_default
                        KeypadReason.NoPhonePermission -> R.string.widget_no_call_permission
                        KeypadReason.Failed -> R.string.widget_call_failed
                    },
                )
                // The app's own keypad, which never calls by itself.
                open(
                    Intent(Intent.ACTION_DIAL, telAddress(outcome.number))
                        .setPackage(packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                )
            }
        }
    }

    private fun say(message: Int) = Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()

    private fun open(screen: Intent) {
        try {
            startActivity(screen)
        } catch (missing: ActivityNotFoundException) {
            say(R.string.widget_call_failed)
        }
    }
}
