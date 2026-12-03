// Watches whether the phone is plugged in to external power, so heavy LLM summarization can wait
// in the queue until charging unless the user asks for a summary right away.

package dev.smartdialer.aftercall

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tracks whether the device is plugged in (AC, USB, wireless, or dock). */
internal class ChargingMonitor(context: Context) {
    private val app = context.applicationContext
    private val state = MutableStateFlow(isPluggedInNow(app))

    val pluggedIn: StateFlow<Boolean> = state.asStateFlow()

    init {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                state.value = when (intent.action) {
                    Intent.ACTION_POWER_CONNECTED -> true
                    Intent.ACTION_POWER_DISCONNECTED -> false
                    else -> isPluggedInNow(app)
                }
            }
        }
        app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    private companion object {
        fun isPluggedInNow(context: Context): Boolean {
            val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val plugged = status?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
            return plugged != 0
        }
    }
}
