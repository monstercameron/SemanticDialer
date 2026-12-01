package dev.smartdialer

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.model.CallState
import dev.smartdialer.phone.CallActivity
import dev.smartdialer.testing.TestVideo
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern

private const val NUMBER = "+12025550164"
private const val WAIT_MILLIS = 15_000L

/**
 * A video call through the real in-call service (critic finding C-016): the call screen draws the
 * other person's picture, asks for the camera and sends nothing until it is allowed, and gives up and
 * takes up the pictures again when Android recreates the screen. The network, which gives the app a
 * video connection to draw on, is invented ([TestNetwork]).
 *
 * Needs the app to be the default phone app. Revoking the camera permission would end the test
 * process, so this takes the camera as the phone has it: with the camera denied it checks that the
 * denial is respected and survives recreation; with it allowed, that the camera is turned on, turned
 * off with the screen, and on again.
 */
@RunWith(AndroidJUnit4::class)
class VideoCallDeviceTest {
    private var network: TestNetwork? = null
    private val device get() = UiDevice.getInstance(PhoneDevice.instrumentation)

    @Before
    fun connect() {
        assumeTrue("The app is not the default phone app on this phone.", PhoneDevice.isDefaultDialer())
        assumeTrue("A call is on already.", PhoneDevice.calls().isEmpty())
        network = TestNetwork(video = true)
    }

    @After
    fun hangUp() {
        network?.close()
    }

    private fun callScreen(): CallActivity? = onMain {
        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
            .filterIsInstance<CallActivity>().firstOrNull()
    }

    private fun cameraAllowed() =
        PhoneDevice.context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun TestVideo.sentCamera() = cameras.filterNotNull().isNotEmpty()

    private fun TestVideo.drawn() = displays.count { it }

    @Test
    fun aVideoCallRespectsTheCameraChoiceAndSurvivesTheScreenBeingRecreated() {
        val allowed = cameraAllowed()
        val hasCamera = PhoneDevice.context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        assumeTrue("The camera is allowed but this phone has none.", !allowed || hasCamera)
        val allow = PhoneDevice.string("calls_video_allow_camera")

        val call = checkNotNull(network).place(NUMBER, video = true)
        waitUntil("the video connection to reach the app") { call.video != null }
        val video = checkNotNull(call.video)
        waitForState(NUMBER, CallState.Active)
        waitUntil("the call screen", seconds = 20) { callScreen() != null }
        waitUntil("the other person's picture to be given a surface") { video.drawn() > 0 }

        if (allowed) {
            waitUntil("the camera to be turned on") { video.sentCamera() }
            assertTrue("The own picture was not given a surface", video.previews.any { it })
        } else {
            assertTrue(
                "The button to allow the camera is not shown",
                device.wait(Until.hasObject(By.text(allow)), WAIT_MILLIS),
            )
            assertFalse("The camera was turned on without leave", video.sentCamera())
            // The user is asked, and says no.
            device.findObject(By.text(allow)).click()
            val deny = device.wait(Until.findObject(By.text(Pattern.compile("(?i)don.t allow.*"))), WAIT_MILLIS)
            assertNotNull("Android did not ask for the camera", deny)
            deny.click()
            assertTrue(
                "After a refusal the button to allow the camera must stay",
                device.wait(Until.hasObject(By.text(allow)), WAIT_MILLIS),
            )
            assertFalse("The camera was turned on after a refusal", video.sentCamera())
        }

        // Android builds the screen again, as when the phone is turned.
        val before = video.drawn()
        checkNotNull(callScreen()).let { screen -> onMain { screen.recreate() } }
        waitUntil("the other person's picture to be drawn on the new screen", seconds = 20) { video.drawn() > before }
        assertTrue(
            "The old screen's surface was not given up",
            video.displays.indexOfLast { !it } > video.displays.indexOfFirst { it },
        )
        assertTrue("The call must go on through the recreation", PhoneDevice.stateOf(NUMBER) == CallState.Active)

        if (allowed) {
            waitUntil("the camera to be named again") { video.cameras.lastOrNull() != null }
            assertTrue("The camera was not turned off with the old screen", null in video.cameras)
        } else {
            assertTrue(
                "The new screen must offer the camera again",
                device.wait(Until.hasObject(By.text(allow)), WAIT_MILLIS),
            )
            assertFalse("The camera was turned on by the new screen", video.sentCamera())
        }
    }
}
