package dev.smartdialer.platform.widget

import android.content.ComponentName
import android.content.pm.PackageManager
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Draws the widgets from made-up entries. It reads nothing of the phone's and calls nobody. */
@RunWith(AndroidJUnit4::class)
class WidgetDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val views = WidgetViews(context, canCall = true)
    private val tile = favoriteTiles(listOf(FavoriteNumber(1, 1, "Ana", "5550100"))).single()
    private val line = RecentEntry(2, "Bo", "5550101", RecentKind.Missed, 0, 2)

    @Test
    fun noOtherAppCanReachTheComponents() {
        val packages = context.packageManager
        val none = PackageManager.ComponentInfoFlags.of(0)
        fun name(type: Class<*>) = ComponentName(context, type)

        assertFalse(packages.getActivityInfo(name(WidgetCallActivity::class.java), none).exported)
        assertFalse(packages.getServiceInfo(name(WidgetRefreshJob::class.java), none).exported)
        listOf(
            FavoritesWidgetProvider::class.java,
            RecentCallsWidgetProvider::class.java,
            WidgetSettingsReceiver::class.java,
        ).forEach { assertFalse(packages.getReceiverInfo(name(it), none).exported) }
    }

    @Test
    fun everyStateOfBothWidgetsCanBeDrawn() {
        fun <T> states(item: T) = listOf(
            WidgetContent.Items(listOf(item)),
            WidgetContent.Empty,
            WidgetContent.NeedsPermission,
            WidgetContent.Unavailable,
            WidgetContent.Locked,
        )
        states(tile).forEach { draw(views.favorites(1, it)) }
        states(line).forEach { draw(views.recents(2, it)) }
    }

    @Test
    fun aMessageReplacesTheList() {
        val drawn = draw(views.recents(2, WidgetContent.Empty))

        assertEquals(View.GONE, drawn.findViewById<View>(R.id.widget_list).visibility)
        assertEquals(
            context.getString(R.string.widget_recents_empty),
            drawn.findViewById<TextView>(R.id.widget_message).text.toString(),
        )
    }

    @Test
    fun theLockScreenCarriesOnlyItsMessage() {
        val texts = texts(draw(views.favorites(1, WidgetContent.Locked)))

        assertEquals(listOf(context.getString(R.string.widget_locked)), texts)
        assertTrue(texts.none { "Ana" in it })
    }

    private fun draw(views: RemoteViews): View {
        lateinit var drawn: View
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            drawn = views.apply(context, FrameLayout(context))
        }
        return drawn
    }

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }
}
