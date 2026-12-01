// The visible foreground service that runs while the app uses the audio of a call: during the
// recording notice, a recording and the call audio test.

package dev.smartdialer.recording

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.util.Log
import dev.smartdialer.R
import dev.smartdialer.models.KeepAlive

private const val TAG = "SmartDialerAudio"
private const val CHANNEL = "call_audio"
private const val NOTIFICATION_ID = 30

/** Holds the process and says that call audio is in use. Start it through [CallAudioKeepAlive]. */
class CallAudioService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    getString(R.string.channel_call_audio),
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
        } catch (refused: RuntimeException) {
            // The in-call service still holds the process during a call.
            Log.w(TAG, "Could not run in the foreground: ${refused.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        // The use may have ended before Android started this.
        if (!CallAudioKeepAlive.held) stopSelf()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    private fun notification(): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_call)
        .setContentTitle(getString(R.string.call_audio_in_use))
        .setOngoing(true)
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    internal companion object {
        var running: CallAudioService? = null
    }
}

/** [KeepAlive] by [CallAudioService]. Main thread only. Recording and the test may both hold it. */
internal class CallAudioKeepAlive(private val context: Context) : KeepAlive {
    override fun begin() {
        if (holds++ > 0) return
        try {
            context.startForegroundService(Intent(context, CallAudioService::class.java))
        } catch (refused: RuntimeException) {
            Log.w(TAG, "Could not start the call audio service: ${refused.javaClass.simpleName}")
        }
    }

    override fun end() {
        if (--holds > 0) return
        // A service not yet in the foreground stops itself once it is.
        CallAudioService.running?.stopSelf()
    }

    companion object {
        private var holds = 0
        val held: Boolean get() = holds > 0
    }
}
