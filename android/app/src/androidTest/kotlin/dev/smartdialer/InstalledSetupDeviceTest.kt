package dev.smartdialer

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.UiDevice
import dev.smartdialer.phone.DialerInCallService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the installed package offers Android, as Android reads it (critic finding C-016, clean
 * setup): the launcher entry, the `tel:` and dial entries a phone app needs, the in-call service the
 * phone app role is given for, and no way onto the internet. A fresh install cannot be made from
 * inside the test process, which is the installed app, so this reads the package as installed.
 */
@RunWith(AndroidJUnit4::class)
class InstalledSetupDeviceTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = PhoneDevice.context
    private val packages = context.packageManager
    private val main = ComponentName(context, MainActivity::class.java)
    private var screen: ActivityScenario<MainActivity>? = null

    @After
    fun close() {
        screen?.close()
    }

    private fun handlers(intent: Intent) = packages.queryIntentActivities(
        intent,
        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
    ).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }

    @Test
    fun theAppIsInstalledWithALauncherEntry() {
        val launch = checkNotNull(packages.getLaunchIntentForPackage(context.packageName))

        assertEquals(main, launch.component)
    }

    @Test
    fun theAppTakesDialAndTelLinksFromOtherApps() {
        val number = Uri.fromParts("tel", "2025550175", null)
        val dial = Intent(Intent.ACTION_DIAL, number)
        val view = Intent(Intent.ACTION_VIEW, number).addCategory(Intent.CATEGORY_BROWSABLE)

        assertTrue("MainActivity does not take dial requests", main in handlers(dial))
        assertTrue("MainActivity does not take tel links from a browser", main in handlers(view))
        // A request for another kind of address is not one for the keypad.
        val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/"))
            .addCategory(Intent.CATEGORY_BROWSABLE)
        assertFalse(main in handlers(web))
    }

    @Test
    fun theInCallServiceIsOneAndroidWillGiveThePhoneRoleTo() {
        val service = ComponentName(context, DialerInCallService::class.java)

        val flags = PackageManager.ComponentInfoFlags.of(PackageManager.GET_META_DATA.toLong())
        val info = packages.getServiceInfo(service, flags)

        assertTrue(info.exported)
        assertEquals(Manifest.permission.BIND_INCALL_SERVICE, info.permission)
        assertTrue(info.metaData.getBoolean("android.telecom.IN_CALL_SERVICE_UI"))
        // The app plays the ringtone itself.
        assertTrue(info.metaData.getBoolean("android.telecom.IN_CALL_SERVICE_RINGING"))
        // A car or an external call screen is not offered.
        assertFalse(info.metaData.containsKey("android.telecom.IN_CALL_SERVICE_CAR_MODE_UI"))
        val roles = checkNotNull(context.getSystemService(RoleManager::class.java))
        assertTrue("This phone has no phone app role", roles.isRoleAvailable(RoleManager.ROLE_DIALER))
    }

    @Test
    fun theAppCanPlaceCallsButCannotReachTheInternet() {
        val asked = packages.getPackageInfo(
            context.packageName,
            PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
        ).requestedPermissions.orEmpty().toSet()

        assertTrue(Manifest.permission.CALL_PHONE in asked)
        assertFalse(Manifest.permission.INTERNET in asked)
    }

    @Test
    fun beforeItIsThePhoneAppTheFirstScreenIsHomeAndNothingIsAsked() {
        assumeFalse("The app is the phone app, which may ask for what is missing.", PhoneDevice.isDefaultDialer())

        screen = ActivityScenario.launch(MainActivity::class.java)
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodes(hasText("Search contacts")).fetchSemanticsNodes().isNotEmpty()
        }

        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        assertNotNull(device.currentPackageName)
        assertEquals("Another app is in front of Home", context.packageName, device.currentPackageName)
    }
}
