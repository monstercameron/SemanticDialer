package dev.smartdialer.platform.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle

/** Draws again whenever Android asks, in whatever process it started for that. */
abstract class DialerWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        redraw(context)

    // A widget moved to or from a lock screen says so in its options.
    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) = redraw(context)

    // Stops watching for changes once no widget is left.
    override fun onDisabled(context: Context) = redraw(context)

    private fun redraw(context: Context) {
        // Null when a test calls this itself.
        val pending = goAsync()
        WidgetUpdates.inBackground(context) { pending?.finish() }
    }
}

/** Favorite contacts, one tap to call. */
class FavoritesWidgetProvider : DialerWidgetProvider()

/** Recent and missed calls, one tap to call back. */
class RecentCallsWidgetProvider : DialerWidgetProvider()
