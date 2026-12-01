package dev.smartdialer.models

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

private const val TAG = "SmartDialerImport"
private const val CHANNEL = "model_imports"
private const val NOTIFICATION_ID = 10

/**
 * Runs in the foreground while a model is being copied in, which can take minutes, so that Android
 * does not stop the process. The copying itself is the model store's; this only holds the process.
 * Start and stop it through [ImportKeepAlive].
 */
class ModelImportService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel_imports), NotificationManager.IMPORTANCE_LOW),
            )
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (refused: RuntimeException) {
            // The import goes on as long as Android lets the process live.
            Log.w(TAG, "Could not run in the foreground: ${refused.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        // The import may have ended before Android started this.
        if (!ImportKeepAlive.held) stopSelf()
        return START_NOT_STICKY
    }

    // Android allows data work in the foreground only so many hours a day.
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        if (running === this) running = null
        super.onDestroy()
    }

    private fun notification(): Notification = Notification.Builder(this, CHANNEL)
        .setSmallIcon(android.R.drawable.stat_sys_download)
        .setContentTitle(getString(R.string.import_running))
        .setOngoing(true)
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .build()

    internal companion object {
        var running: ModelImportService? = null
    }
}

/** [KeepAlive] by [ModelImportService]. Main thread only, like the imports that call it. */
internal class ImportKeepAlive(private val context: Context) : KeepAlive {
    override fun begin() {
        if (holds++ > 0) return
        try {
            context.startForegroundService(Intent(context, ModelImportService::class.java))
        } catch (refused: RuntimeException) {
            // Refused from the background; the import still runs.
            Log.w(TAG, "Could not start the import service: ${refused.javaClass.simpleName}")
        }
    }

    override fun end() {
        if (--holds > 0) return
        // A service not yet in the foreground stops itself once it is; stopping it earlier would
        // end the process.
        ModelImportService.running?.stopSelf()
    }

    companion object {
        private var holds = 0
        val held: Boolean get() = holds > 0
    }
}
