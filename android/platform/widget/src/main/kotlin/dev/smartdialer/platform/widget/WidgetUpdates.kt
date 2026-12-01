// Keeping the widgets current without ever asking on a timer. Android wakes the app when the
// contacts or the call log change; leaving one of the app's screens redraws them too.

package dev.smartdialer.platform.widget

import android.app.Activity
import android.app.Application
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import android.provider.CallLog
import android.provider.ContactsContract
import android.util.Log
import java.util.concurrent.Executors

/** This app's only job with a content trigger. */
private const val JOB_ID = 0x57494447

/** Changes often come in bursts, which are drawn once. */
private const val SETTLE_MILLIS = 500L
private const val LATEST_MILLIS = 3_000L

internal object WidgetUpdates {
    /** One thread, so that two redraws never overtake each other. */
    private val worker = Executors.newSingleThreadExecutor { task -> Thread(task, "widgets") }

    /**
     * Redraws every widget and then runs [done]. Nothing it meets may end the process, which may be
     * in the middle of a call.
     */
    @Suppress("TooGenericExceptionCaught")
    fun inBackground(context: Context, done: () -> Unit = {}) {
        val app = context.applicationContext
        worker.execute {
            try {
                refresh(app)
            } catch (failed: Exception) {
                Log.w(TAG, "The widgets could not be drawn: ${failed.javaClass.simpleName}")
            } finally {
                done()
            }
        }
    }

    private fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context) ?: return
        val favorites = manager.getAppWidgetIds(ComponentName(context, FavoritesWidgetProvider::class.java))
        val recents = manager.getAppWidgetIds(ComponentName(context, RecentCallsWidgetProvider::class.java))
        if (favorites.isEmpty() && recents.isEmpty()) {
            context.getSystemService(JobScheduler::class.java)?.cancel(JOB_ID)
            return
        }
        val data = WidgetData(context)
        // A first request is made before reading, so that a change made while drawing is not lost.
        // One that is already there, perhaps running now, is replaced after drawing: Android hands
        // what it saw meanwhile on to the replacement, and replacing a running job stops it.
        val watching = context.getSystemService(JobScheduler::class.java)?.getPendingJob(JOB_ID) != null
        if (!watching) watch(context, data, recents.isNotEmpty())
        try {
            draw(context, manager, data, favorites, recents)
        } finally {
            // Also after a failure, so that the next change still wakes the app.
            if (watching) watch(context, data, recents.isNotEmpty())
        }
    }

    private fun draw(
        context: Context,
        manager: AppWidgetManager,
        data: WidgetData,
        favorites: IntArray,
        recents: IntArray,
    ) {
        val views = WidgetViews(context, WidgetPhone(context).blocker() == null, data::picture)
        favorites.forEach { id ->
            val content = widgetContent(manager.onLockScreen(id), data.mayReadContacts()) {
                data.favoriteNumbers()?.let(::favoriteTiles)
            }
            manager.updateAppWidget(id, views.favorites(id, content))
        }
        recents.forEach { id ->
            val content = widgetContent(manager.onLockScreen(id), data.mayReadCalls()) {
                data.recentCalls()?.let { recentEntries(it, data::nameOf) }
            }
            manager.updateAppWidget(id, views.recents(id, content))
        }
    }

    private fun AppWidgetManager.onLockScreen(id: Int): Boolean =
        getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, 0) and
            AppWidgetProviderInfo.WIDGET_CATEGORY_KEYGUARD != 0

    /**
     * Asks Android to run [WidgetRefreshJob] at the next change. Such a request does not outlive a
     * restart, after which Android has the widgets draw again, which asks anew.
     */
    private fun watch(context: Context, data: WidgetData, calls: Boolean) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        val watched = buildList {
            if (data.mayReadContacts()) add(ContactsContract.AUTHORITY_URI)
            if (calls && data.mayReadCalls()) add(CallLog.CONTENT_URI)
        }
        if (watched.isEmpty()) {
            scheduler.cancel(JOB_ID)
            return
        }
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, WidgetRefreshJob::class.java))
            .setTriggerContentUpdateDelay(SETTLE_MILLIS)
            .setTriggerContentMaxDelay(LATEST_MILLIS)
        watched.forEach {
            job.addTriggerContentUri(
                JobInfo.TriggerContentUri(it, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS),
            )
        }
        try {
            scheduler.schedule(job.build())
        } catch (refused: RuntimeException) {
            Log.w(TAG, "Changes cannot be watched: ${refused.javaClass.simpleName}")
        }
    }
}

/**
 * Runs after the contacts or the call log changed. Drawing ends by asking for the next run, which
 * replaces this one, so reporting this one as finished then does nothing.
 */
class WidgetRefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        WidgetUpdates.inBackground(this) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = false
}

/** The language, the time zone or the clock changed. Only the system can send these. */
class WidgetSettingsReceiver : BroadcastReceiver() {
    private val actions =
        setOf(Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in actions) return
        val pending = goAsync()
        WidgetUpdates.inBackground(context) { pending.finish() }
    }
}

/**
 * Redraws the widgets when one of the app's screens is left: a permission may have been granted or
 * the default phone app changed, and Android announces neither. It provides no data.
 */
class WidgetStartup : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext as? Application ?: return true
        app.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityStopped(activity: Activity) {
                    if (activity !is WidgetCallActivity) WidgetUpdates.inBackground(app)
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        0
}
