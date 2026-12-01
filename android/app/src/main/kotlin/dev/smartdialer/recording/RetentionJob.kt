// Deletes the recordings older than the user keeps them once a day, also when the app has not been
// opened and no call has come. The app also does it when it starts and after calls.

package dev.smartdialer.recording

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import dev.smartdialer.appGraph
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Duration

private const val TAG = "SmartDialerRecording"
private const val JOB_ID = 1_001
private val EVERY: Duration = Duration.ofDays(1)

/** Run by Android's job scheduler. Only the system can start it. */
class RetentionJobService : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val graph = appGraph
        running = graph.appScope.launch(graph.dispatchers.main) {
            graph.recording.deleteOldRecordings()
            jobFinished(params, false)
        }
        return true
    }

    // Stopped early, it is tried again.
    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return true
    }
}

/** Asks for the daily run, unless it is already asked for. It never fails. */
internal fun scheduleRetention(context: Context) {
    try {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        // Scheduling again would put the next run off by a day each time the app started.
        if (scheduler.getPendingJob(JOB_ID) != null) return
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, RetentionJobService::class.java))
            .setPeriodic(EVERY.toMillis())
            // Kept through a restart of the phone.
            .setPersisted(true)
            .build()
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) Log.w(TAG, "The daily cleanup was refused.")
    } catch (refused: RuntimeException) {
        Log.w(TAG, "The daily cleanup could not be asked for: ${refused.javaClass.simpleName}")
    }
}
