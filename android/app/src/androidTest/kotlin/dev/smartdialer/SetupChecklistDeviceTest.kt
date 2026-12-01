package dev.smartdialer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.smartdialer.PhoneDevice.string
import dev.smartdialer.ui.nav.Page
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

private const val HOME_SEARCH = "Search contacts"
private const val WAIT_MILLIS = 15_000L
private const val NOTIFICATIONS = Manifest.permission.POST_NOTIFICATIONS

/**
 * The Setup checklist on the installed app (critic finding C-018): each row is read from the real
 * phone app role and the real permissions, and read again after the user was asked and said no, and
 * after a visit to Android's settings.
 *
 * Revoking a permission from a test ends the test process, so a permission can be seen going from
 * missing to allowed here but not the other way. [aDenialAndAReturnFromSettingsAreReadAgain] therefore
 * runs only when asked (`-e setupJourney true`) and only while notifications are not allowed, and it
 * leaves them allowed: it uses `pm grant` in Android's settings screen for the app.
 */
@RunWith(AndroidJUnit4::class)
class SetupChecklistDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private var screen: ActivityScenario<MainActivity>? = null
    private val device get() = UiDevice.getInstance(PhoneDevice.instrumentation)

    @After
    fun close() {
        screen?.close()
    }

    private fun granted(permission: String) =
        PhoneDevice.context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun openSetup() {
        screen = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(timeoutMillis = WAIT_MILLIS) {
            compose.onAllNodes(hasText(HOME_SEARCH)).fetchSemanticsNodes().isNotEmpty()
        }
        screen!!.onActivity { activity ->
            ViewModelProvider(activity)[ShellViewModel::class.java].navigator.open(Page.Setup)
        }
        val title = string("settings_setup_title")
        compose.waitUntil(timeoutMillis = WAIT_MILLIS) {
            compose.onAllNodes(hasText(title)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /** What the row called [title] says, in one line. Empty when there is no such row. */
    private fun row(title: String): String {
        val nodes = compose.onAllNodes(hasText(title)).fetchSemanticsNodes()
        return nodes.firstOrNull { SemanticsProperties.Text in it.config }
            ?.config?.get(SemanticsProperties.Text)?.joinToString(" ") { it.text }.orEmpty()
    }

    private val phoneApp get() = row(string("settings_setup_phone_app"))
    private val contacts get() = row(string("settings_setup_contacts"))
    private val notifications get() = row(string("settings_setup_notifications"))

    private fun waitForTheChecklist() = compose.waitUntil(timeoutMillis = WAIT_MILLIS) {
        val unknown = string("settings_setup_checking")
        listOf(phoneApp, contacts, notifications).none { it.isEmpty() || unknown in it }
    }

    @Test
    fun theChecklistShowsWhatThePhoneReallyHolds() {
        openSetup()
        waitForTheChecklist()

        val allowed = string("settings_setup_allowed")
        val refused = string("settings_setup_not_allowed")
        val calls = granted(Manifest.permission.CALL_PHONE) && granted(Manifest.permission.READ_PHONE_STATE)
        val phone = phoneApp
        val wanted = when {
            !PhoneDevice.roleHeld() -> string("settings_setup_not_phone_app")
            calls -> string("settings_setup_done")
            else -> refused
        }
        assertTrue("The phone app row should say \"$wanted\", and says: $phone", wanted in phone)
        val readsData = granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.READ_CALL_LOG)
        val wantedData = if (readsData) allowed else refused
        assertTrue("The contacts row should say \"$wantedData\", and says: $contacts", wantedData in contacts)
        val wantedNotices = if (granted(NOTIFICATIONS)) allowed else refused
        val notices = notifications
        assertTrue("The notifications row should say \"$wantedNotices\", and says: $notices", wantedNotices in notices)
    }

    @Test
    fun aDenialAndAReturnFromSettingsAreReadAgain() {
        assumeTrue("Run with -e setupJourney true; it leaves notifications allowed.", PhoneDevice.asked("setupJourney"))
        assumeTrue("Notifications are allowed already, which a test cannot undo.", !granted(NOTIFICATIONS))
        val refused = string("settings_setup_not_allowed")
        val allowed = string("settings_setup_allowed")
        openSetup()
        waitForTheChecklist()
        assertTrue("Notifications: $notifications", refused in notifications)

        // The row asks; the user says no. The row, read again, still says so.
        compose.onAllNodes(hasText(string("settings_setup_notifications"))).onFirst().performClick()
        val deny = device.wait(Until.findObject(By.text(Pattern.compile("(?i)don.t allow.*"))), WAIT_MILLIS)
        assertNotNull("Android did not ask for notifications", deny)
        deny.click()
        assertTrue(device.wait(Until.hasObject(By.pkg(PhoneDevice.context.packageName)), WAIT_MILLIS))
        compose.waitForIdle()
        assertFalse(granted(NOTIFICATIONS))
        assertTrue("Notifications after a refusal: $notifications", refused in notifications)

        // The user goes to Android's settings for the app, allows them there, and comes back.
        val details = Uri.fromParts("package", PhoneDevice.context.packageName, null)
        PhoneDevice.context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, details).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        assertTrue(device.wait(Until.hasObject(By.pkg(Pattern.compile(".*settings.*"))), WAIT_MILLIS))
        PhoneDevice.shell("pm grant ${PhoneDevice.context.packageName} $NOTIFICATIONS")
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.pkg(PhoneDevice.context.packageName)), WAIT_MILLIS))

        compose.waitUntil(timeoutMillis = WAIT_MILLIS) { allowed in notifications }
    }
}
