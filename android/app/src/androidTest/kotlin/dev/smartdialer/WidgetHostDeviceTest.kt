package dev.smartdialer

import android.Manifest
import android.app.Instrumentation
import android.app.KeyguardManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.net.Uri
import android.os.PowerManager
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.RawContacts
import android.telecom.TelecomManager
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.platform.widget.FavoritesWidgetProvider
import dev.smartdialer.platform.widget.RecentCallsWidgetProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

// Fictional numbers (555-0100 to 555-0199); the names sort first so that they are on a small widget.
private const val ANA = "Aaa Widget Ana"
private const val ANA_NUMBER = "+12025550181"
private const val ANA_OTHER_NUMBER = "+12025550183"
private const val BO = "Aaa Widget Bo"
private const val BO_NUMBER = "+12025550182"
private const val HOST_ID = 0x5744

/**
 * The widgets as a launcher uses them (critic finding C-021). A real app widget host binds the real
 * providers and shows what they draw; the test finds a live favorite and a live recent call in what
 * it shows, and taps the entry as a home screen does, so that the tap goes through the widget's
 * pending intent to `WidgetCallActivity`, which reads the entry again before it calls. A contact and
 * a call log row of its own are added for the test and removed again.
 *
 * Calls go out the way the app places them. Where the app is the default phone app, a tap on a
 * current entry becomes a real outgoing call to a fictional number, which the test ends at once;
 * otherwise it must open the app's keypad with the number. A changed or deleted entry must call
 * nobody. `-e lockedDevice true` adds the tap on a locked phone, which puts the screen to sleep.
 */
@RunWith(AndroidJUnit4::class)
class WidgetHostDeviceTest {
    @get:Rule
    val permissions: GrantPermissionRule = GrantPermissionRule.grant(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.WRITE_CALL_LOG,
    )

    private val context = PhoneDevice.context
    private val manager = AppWidgetManager.getInstance(context)
    private val host = AppWidgetHost(context, HOST_ID)
    private val widgetIds = mutableListOf<Int>()
    private val contacts = mutableListOf<Uri>()
    private val logRows = mutableListOf<Uri>()
    private var screen: ActivityScenario<ComponentActivity>? = null
    private var monitor: Instrumentation.ActivityMonitor? = null

    @Before
    fun letTheAppBindWidgets() {
        val user = "current"
        val granted = PhoneDevice.shell("cmd appwidget grantbind --package ${context.packageName} --user $user")
        val refused = granted.contains("rror") || granted.contains("xception")
        assumeTrue("This phone does not let a test bind widgets: $granted", !refused)
        host.startListening()
        screen = ActivityScenario.launch(ComponentActivity::class.java)
        monitor = PhoneDevice.instrumentation.addMonitor(MainActivity::class.java.name, null, false)
    }

    @After
    fun putThePhoneBack() {
        monitor?.let { PhoneDevice.instrumentation.removeMonitor(it) }
        widgetIds.forEach { host.deleteAppWidgetId(it) }
        runCatching { host.stopListening() }
        screen?.close()
        PhoneDevice.shell("cmd appwidget revokebind --package ${context.packageName} --user current")
        logRows.forEach { deleteCall(it) }
        contacts.forEach { context.contentResolver.delete(forGood(it), null, null) }
        endEveryCall()
    }

    private fun forGood(uri: Uri) = uri.buildUpon()
        .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
        .build()

    // ---- The phone's contacts and call log ----------------------------------------------------

    /** A contact, a favorite unless [starred] says not. Returns the id of its raw contact. */
    private fun addContact(name: String, number: String, starred: Boolean = true): Long {
        val raw = ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
            .withValue(RawContacts.ACCOUNT_TYPE, null)
            .withValue(RawContacts.ACCOUNT_NAME, null)
            .withValue(ContactsContract.Contacts.STARRED, if (starred) 1 else 0)
            .build()
        val named = ContentProviderOperation.newInsert(Data.CONTENT_URI)
            .withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE)
            .withValue(StructuredName.DISPLAY_NAME, name)
            .build()
        val phone = ContentProviderOperation.newInsert(Data.CONTENT_URI)
            .withValueBackReference(Data.RAW_CONTACT_ID, 0)
            .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE)
            .withValue(Phone.NUMBER, number)
            .build()
        val results = context.contentResolver.applyBatch(ContactsContract.AUTHORITY, arrayListOf(raw, named, phone))
        val uri = checkNotNull(results.first().uri)
        contacts += uri
        return uri.lastPathSegment!!.toLong()
    }

    private fun changeNumber(rawContact: Long, number: String) {
        val values = ContentValues().apply { put(Phone.NUMBER, number) }
        val changed = context.contentResolver.update(
            Data.CONTENT_URI,
            values,
            "${Data.RAW_CONTACT_ID} = ? AND ${Data.MIMETYPE} = ?",
            arrayOf(rawContact.toString(), Phone.CONTENT_ITEM_TYPE),
        )
        assertEquals(1, changed)
    }

    private fun removeContact(rawContact: Long) {
        val uri = RawContacts.CONTENT_URI.buildUpon().appendPath(rawContact.toString()).build()
        assertEquals(1, context.contentResolver.delete(forGood(uri), null, null))
        contacts.removeAll { it.lastPathSegment == rawContact.toString() }
    }

    private fun addMissedCall(number: String): Uri {
        val values = ContentValues().apply {
            put(CallLog.Calls.NUMBER, number)
            put(CallLog.Calls.NUMBER_PRESENTATION, CallLog.Calls.PRESENTATION_ALLOWED)
            put(CallLog.Calls.TYPE, CallLog.Calls.MISSED_TYPE)
            put(CallLog.Calls.DATE, System.currentTimeMillis())
            put(CallLog.Calls.NEW, 0)
            put(CallLog.Calls.IS_READ, 1)
        }
        val row = checkNotNull(context.contentResolver.insert(CallLog.Calls.CONTENT_URI, values))
        logRows += row
        return row
    }

    /** Deletes one call log row; the call log refuses deleting through a row's own address. */
    private fun deleteCall(row: Uri): Int = context.contentResolver.delete(
        CallLog.Calls.CONTENT_URI,
        "${CallLog.Calls._ID}=?",
        arrayOf(ContentUris.parseId(row).toString()),
    )
    // ---- The host ---------------------------------------------------------------------------

    private fun bind(provider: Class<*>): AppWidgetHostView {
        val id = host.allocateAppWidgetId()
        widgetIds += id
        val bound = manager.bindAppWidgetIdIfAllowed(id, ComponentName(context, provider))
        assertTrue("Android would not bind the widget to this host", bound)
        val info = checkNotNull(manager.getAppWidgetInfo(id))
        val density = context.resources.displayMetrics.density
        lateinit var view: AppWidgetHostView
        screen!!.onActivity { activity ->
            view = host.createView(activity, id, info)
            activity.setContentView(
                view,
                ViewGroup.LayoutParams((WIDTH_DP * density).toInt(), (HEIGHT_DP * density).toInt()),
            )
        }
        return view
    }

    private fun texts(view: View): List<String> = when (view) {
        is TextView -> listOf(view.text.toString())
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun entries(view: View): AdapterView<*>? = when (view) {
        is AdapterView<*> -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { entries(view.getChildAt(it)) }
        else -> null
    }

    private fun waitToShow(view: View, name: String) =
        waitUntil("the widget to show \"$name\"") { onMain { texts(view).any { name in it } } }

    private fun waitToNotShow(view: View, name: String) =
        waitUntil("the widget to stop showing \"$name\"") { onMain { texts(view).none { name in it } } }

    /** A tap on the entry that shows [name], as a home screen sends it. */
    private fun tap(view: View, name: String) = onMain {
        val list = checkNotNull(entries(view)) { "The widget has no list of entries" }
        val child = (0 until list.childCount).map { list.getChildAt(it) }
            .first { entry -> texts(entry).any { name in it } }
        val position = list.firstVisiblePosition + list.indexOfChild(child)
        assertTrue("The tap was not taken", list.performItemClick(child, position, list.adapter.getItemId(position)))
    }

    // ---- What a tap led to --------------------------------------------------------------------

    private fun callTo(number: String) = LiveCalls.calls.firstOrNull { call ->
        PhoneDevice.digits(call.number) == PhoneDevice.digits(number)
    }

    private fun endEveryCall() {
        PhoneDevice.calls().forEach { runCatching { PhoneDevice.send(it.id, CallAction.End) } }
        runCatching { waitUntil("the calls to end", seconds = 10) { LiveCalls.calls.isEmpty() } }
    }

    private fun assertNobodyIsCalled(seconds: Long = 4) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (System.nanoTime() < end) {
            assertTrue("A call was placed: ${PhoneDevice.calls()}", PhoneDevice.calls().isEmpty())
            Thread.sleep(200)
        }
        val telecom = checkNotNull(context.getSystemService(TelecomManager::class.java))
        assertFalse(telecom.isInCall)
    }

    /** The tap on a current entry: a call to [number], or the app's keypad with it. */
    private fun assertCalled(number: String) {
        if (PhoneDevice.isDefaultDialer()) {
            waitUntil("the app to place a call to $number", seconds = 20) { callTo(number) != null }
        } else {
            val keypad = monitor!!.waitForActivityWithTimeout(ACTIVITY_MILLIS)
            assertNotNull("The app's keypad did not open", keypad)
            assertEquals("tel", keypad.intent.data?.scheme)
            assertEquals(PhoneDevice.digits(number), PhoneDevice.digits(keypad.intent.data?.schemeSpecificPart))
            assertTrue("A call was placed by a phone that is not the phone app", PhoneDevice.calls().isEmpty())
        }
    }

    /** The tap on an entry that changed: the app opens, to show what is there now, and nobody is called. */
    private fun assertOnlyTheAppOpened() {
        assertNotNull("The app did not open", monitor!!.waitForActivityWithTimeout(ACTIVITY_MILLIS))
        assertNobodyIsCalled()
    }

    // ---- The tests ---------------------------------------------------------------------------

    @Test
    fun aTapOnALiveFavoriteCallsThatPerson() {
        addContact(ANA, ANA_NUMBER)
        val view = bind(FavoritesWidgetProvider::class.java)
        waitToShow(view, ANA)

        tap(view, ANA)

        assertCalled(ANA_NUMBER)
    }

    @Test
    fun aTapOnALiveRecentCallCallsThatNumberBack() {
        addContact(BO, BO_NUMBER, starred = false)
        addMissedCall(BO_NUMBER)
        val view = bind(RecentCallsWidgetProvider::class.java)
        waitToShow(view, BO)

        tap(view, BO)

        assertCalled(BO_NUMBER)
    }

    @Test
    fun aFavoriteWhoseNumberChangedIsNotCalled() {
        val ana = addContact(ANA, ANA_NUMBER)
        val view = bind(FavoritesWidgetProvider::class.java)
        waitToShow(view, ANA)

        // The home screen still holds the entry that was drawn before the change.
        changeNumber(ana, ANA_OTHER_NUMBER)
        tap(view, ANA)

        assertOnlyTheAppOpened()
    }

    @Test
    fun aFavoriteWhoWasDeletedIsNotCalled() {
        val ana = addContact(ANA, ANA_NUMBER)
        val view = bind(FavoritesWidgetProvider::class.java)
        waitToShow(view, ANA)

        removeContact(ana)
        tap(view, ANA)

        assertOnlyTheAppOpened()
    }

    @Test
    fun aRecentCallThatWasDeletedIsNotCalledBack() {
        addContact(BO, BO_NUMBER, starred = false)
        val row = addMissedCall(BO_NUMBER)
        val view = bind(RecentCallsWidgetProvider::class.java)
        waitToShow(view, BO)

        assertEquals(1, deleteCall(row))
        logRows.remove(row)
        tap(view, BO)

        assertOnlyTheAppOpened()
    }

    @Test
    fun theWidgetIsDrawnAgainWhenTheFavoritesChange() {
        val view = bind(FavoritesWidgetProvider::class.java)
        waitToNotShow(view, ANA)

        val ana = addContact(ANA, ANA_NUMBER)
        waitToShow(view, ANA)

        removeContact(ana)
        waitToNotShow(view, ANA)
    }

    @Test
    fun aTapOnALockedPhoneCallsNobody() {
        assumeTrue("Run with -e lockedDevice true to put the screen to sleep.", PhoneDevice.asked("lockedDevice"))
        addContact(ANA, ANA_NUMBER)
        val view = bind(FavoritesWidgetProvider::class.java)
        waitToShow(view, ANA)
        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        val power = checkNotNull(context.getSystemService(PowerManager::class.java))
        try {
            device.sleep()
            waitUntil("the screen to turn off", seconds = 10) { !power.isInteractive }
            waitUntil("the phone to lock", seconds = 10) { keyguard.isKeyguardLocked }

            tap(view, ANA)

            assertNobodyIsCalled()
            assertNull("The app opened over a locked phone", monitor!!.lastActivity)
        } finally {
            device.wakeUp()
            PhoneDevice.shell("wm dismiss-keyguard")
        }
    }

    private companion object {
        const val WIDTH_DP = 360
        const val HEIGHT_DP = 320
        const val ACTIVITY_MILLIS = 10_000L
    }
}
