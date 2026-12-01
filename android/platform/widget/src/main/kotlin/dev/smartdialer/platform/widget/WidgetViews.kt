// Drawing the widgets with RemoteViews, which the home screen shows with this app's resources.
// Colors are resources, so that they follow the wallpaper and dark mode without a redraw.

package dev.smartdialer.platform.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.text.BidiFormatter
import android.text.TextDirectionHeuristics
import android.text.format.DateUtils
import android.view.View
import android.widget.RemoteViews

/** Opens the app as its icon does. */
internal fun openAppIntent(context: Context): Intent {
    val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(context.packageName)
    return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * [canCall] says whether a tap can place a call now, so that each entry says what its tap does.
 * [picture] is read for favorites only.
 */
internal class WidgetViews(
    private val context: Context,
    private val canCall: Boolean,
    private val picture: (String) -> Bitmap? = { null },
) {
    fun favorites(widgetId: Int, content: WidgetContent<FavoriteTile>): RemoteViews = frame(
        widgetId = widgetId,
        content = content,
        layout = R.layout.widget_favorites,
        list = R.id.widget_grid,
        permission = R.string.widget_favorites_permission,
        empty = R.string.widget_favorites_empty,
        item = ::tile,
        id = { it.ref.row },
    )

    fun recents(widgetId: Int, content: WidgetContent<RecentEntry>): RemoteViews = frame(
        widgetId = widgetId,
        content = content,
        layout = R.layout.widget_recents,
        list = R.id.widget_list,
        permission = R.string.widget_recents_permission,
        empty = R.string.widget_recents_empty,
        item = ::line,
        id = { it.row },
    )

    @Suppress("LongParameterList")
    private fun <T> frame(
        widgetId: Int,
        content: WidgetContent<T>,
        layout: Int,
        list: Int,
        permission: Int,
        empty: Int,
        item: (T) -> RemoteViews,
        id: (T) -> Long,
    ): RemoteViews {
        // A layout of its own, so that nothing drawn before can stay behind.
        if (content == WidgetContent.Locked) {
            return RemoteViews(context.packageName, R.layout.widget_locked)
        }
        val views = RemoteViews(context.packageName, layout)
        val open = PendingIntent.getActivity(
            context,
            0,
            openAppIntent(context),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_title, open)
        val items = (content as? WidgetContent.Items<T>)?.items
        views.setViewVisibility(list, if (items == null) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_message, if (items == null) View.VISIBLE else View.GONE)
        // Always set, so that an old list does not stay behind a message.
        val collection = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(true).setViewTypeCount(1)
        items.orEmpty().forEach { collection.addItem(id(it), item(it)) }
        views.setRemoteAdapter(list, collection.build())
        if (items == null) {
            val message = when (content) {
                WidgetContent.NeedsPermission -> permission
                WidgetContent.Empty -> empty
                else -> R.string.widget_unavailable
            }
            views.setTextViewText(R.id.widget_message, context.getString(message))
            views.setOnClickPendingIntent(R.id.widget_message, open)
        } else {
            views.setPendingIntentTemplate(list, callTemplate(widgetId))
        }
        return views
    }

    /**
     * The intent behind every entry of one widget. It has to be mutable, for each entry to say which
     * one it is; it names its activity, and that activity trusts nothing else in it.
     */
    private fun callTemplate(widgetId: Int): PendingIntent = PendingIntent.getActivity(
        context,
        widgetId,
        Intent(context, WidgetCallActivity::class.java)
            .setAction(ACTION_CALL_ENTRY)
            .setData(Uri.fromParts("widget", widgetId.toString(), null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun fillIn(entry: EntryRef) = Intent()
        .putExtra(EXTRA_SOURCE, entry.source.name)
        .putExtra(EXTRA_ROW, entry.row)
        .putExtra(EXTRA_CHECK, entry.check)

    private fun tile(tile: FavoriteTile): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_favorite_item)
        val name = if (tile.name == tile.number) shown(tile.number) else tile.name
        views.setTextViewText(R.id.widget_name, name)
        views.setTextViewText(R.id.widget_initial, tile.initial)
        val photo = tile.photo?.let(picture)
        views.setViewVisibility(R.id.widget_initial, if (photo == null) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_photo, if (photo == null) View.GONE else View.VISIBLE)
        if (photo != null) views.setImageViewBitmap(R.id.widget_photo, photo)
        val description = if (tapAction(tile.number, canCall) == TapAction.Call) {
            R.string.widget_call_person
        } else {
            R.string.widget_keypad_person
        }
        views.setContentDescription(R.id.widget_item, context.getString(description, name))
        views.setOnClickFillInIntent(R.id.widget_item, fillIn(tile.ref))
        return views
    }

    private fun line(entry: RecentEntry): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_recent_item)
        val caller = entry.name
            ?: entry.number?.let(::shown)
            ?: context.getString(R.string.widget_hidden_number)
        val title = if (entry.count > 1) context.getString(R.string.widget_counted, caller, entry.count) else caller
        val kind = context.getString(
            when (entry.kind) {
                RecentKind.Incoming -> R.string.widget_kind_incoming
                RecentKind.Outgoing -> R.string.widget_kind_outgoing
                RecentKind.Missed -> R.string.widget_kind_missed
                RecentKind.Rejected -> R.string.widget_kind_rejected
                RecentKind.Blocked -> R.string.widget_kind_blocked
            },
        )
        // The date is always written, so that a line drawn yesterday does not read as today.
        val time = DateUtils.formatDateTime(
            context,
            entry.time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH,
        )
        val detail = context.getString(R.string.widget_detail, kind, time)
        views.setTextViewText(R.id.widget_name, title)
        views.setTextViewText(R.id.widget_detail, detail)
        // Missed calls are told apart by their word as well as their color.
        val missed = entry.kind == RecentKind.Missed
        views.setColor(
            R.id.widget_name,
            "setTextColor",
            if (missed) R.color.widget_error else R.color.widget_on_surface,
        )
        val action = tapAction(entry.number, canCall)
        views.setViewVisibility(R.id.widget_call_icon, if (action == TapAction.Call) View.VISIBLE else View.INVISIBLE)
        val description = when (action) {
            TapAction.Call -> R.string.widget_recent_call_back
            TapAction.Keypad -> R.string.widget_recent_keypad
            TapAction.None -> R.string.widget_recent_plain
        }
        views.setContentDescription(R.id.widget_item, context.getString(description, title, detail))
        entry.ref?.let { views.setOnClickFillInIntent(R.id.widget_item, fillIn(it)) }
        return views
    }

    /** A number as this country writes it, kept left to right inside other text. */
    private fun shown(number: String): String {
        val country = context.getSystemService(TelephonyManager::class.java)?.networkCountryIso
            ?.takeIf { it.isNotEmpty() }
            ?: context.resources.configuration.locales[0].country
        val formatted = PhoneNumberUtils.formatNumber(number, country.uppercase()) ?: number
        return BidiFormatter.getInstance().unicodeWrap(formatted, TextDirectionHeuristics.LTR)
    }
}
