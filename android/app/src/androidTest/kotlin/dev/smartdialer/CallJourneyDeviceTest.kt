package dev.smartdialer

import android.app.KeyguardManager
import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telecom.DisconnectCause
import android.telecom.PhoneAccount
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import dev.smartdialer.PhoneDevice.callOf
import dev.smartdialer.PhoneDevice.calls
import dev.smartdialer.PhoneDevice.onMain
import dev.smartdialer.PhoneDevice.send
import dev.smartdialer.PhoneDevice.waitForState
import dev.smartdialer.PhoneDevice.waitUntil
import dev.smartdialer.domain.telecom.CallAction
import dev.smartdialer.feature.sound.device.DoNotDisturbRinging
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.device.ringerModeBySwitch
import dev.smartdialer.model.CallState
import dev.smartdialer.phone.LiveCalls
import dev.smartdialer.phone.hasRingingNotificationFailure
import dev.smartdialer.testing.TestCall
import dev.smartdialer.testing.TestCallService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val FIRST = "+12025550161"
private const val SECOND = "+12025550162"
private const val LOCKED = "+12025550163"

/**
 * The installed phone path (critic finding C-016): calls reach the app's real in-call service through
 * Android's Telecom, the app's own call controller acts on them, and Telecom answers. Only the phone
 * network is invented ([TestNetwork]); nothing is dialed and no emergency number is used.
 *
 * Needs the app to be the default phone app on the test phone, else each test is skipped. They ring
 * the phone's speaker for a moment, and each puts everything back.
 *
 * Run: `adb shell am instrument -w -e class dev.smartdialer.CallJourneyDeviceTest
 * dev.smartdialer.test/androidx.test.runner.AndroidJUnitRunner`. Add `-e lockedDevice true` for the
 * test that puts the screen to sleep.
 */
@RunWith(AndroidJUnit4::class)
class CallJourneyDeviceTest {
    private var network: TestNetwork? = null

    @Before
    fun connect() {
        assumeTrue("The app is not the default phone app on this phone.", PhoneDevice.isDefaultDialer())
        assumeTrue("A call is on already.", calls().isEmpty())
        network = TestNetwork()
    }

    @After
    fun hangUp() {
        network?.close()
    }

    private fun answered(number: String): TestCall {
        val call = checkNotNull(network).ring(number)
        waitForState(number, CallState.Ringing)
        send(callOf(number).id, CallAction.Answer)
        waitForState(number, CallState.Active)
        assertTrue("Telecom did not ask the network to answer", "answer" in call.events)
        return call
    }

    @Test
    fun aSecondCallIsAnsweredHoldsTheFirstAndSwapsBackAndForth() {
        val first = answered(FIRST)

        // A call waiting: ringing in front of one in progress. Answering it holds the first.
        val second = checkNotNull(network).ring(SECOND)
        waitForState(SECOND, CallState.Ringing)
        assertEquals("The call in progress must stay as it is", CallState.Active, PhoneDevice.stateOf(FIRST))
        send(callOf(SECOND).id, CallAction.Answer)
        waitForState(SECOND, CallState.Active)
        waitForState(FIRST, CallState.Holding)
        assertTrue("Telecom did not hold the first call", "hold" in first.events)

        // Swap from the call in front: the held one comes back and the other is held.
        send(callOf(SECOND).id, CallAction.Swap)
        waitForState(FIRST, CallState.Active)
        waitForState(SECOND, CallState.Holding)
        assertEquals("unhold", first.events.last())
        assertEquals("hold", second.events.last())

        // And again, from the call now in front.
        send(callOf(FIRST).id, CallAction.Swap)
        waitForState(SECOND, CallState.Active)
        waitForState(FIRST, CallState.Holding)
        assertEquals("unhold", second.events.last())

        // Hanging up the call in front leaves the other held, and it can be taken back.
        send(callOf(SECOND).id, CallAction.End)
        waitUntil("the second call to end") { PhoneDevice.stateOf(SECOND) == null }
        assertTrue("disconnect" in second.events)
        // Telecom itself may take the held call back when the front call ends, so either state
        // is right; the call must still be there, and a held one can be resumed.
        val left = PhoneDevice.stateOf(FIRST)
        assertTrue("the first call is still there ($left)", left == CallState.Holding || left == CallState.Active)
        if (left == CallState.Holding) send(callOf(FIRST).id, CallAction.Resume)
        waitForState(FIRST, CallState.Active)
    }

    @Test
    fun aConferenceIsJoinedLosesAMemberAndEndsWithItsMembers() {
        val first = answered(FIRST)
        val second = answered(SECOND)
        waitForState(FIRST, CallState.Holding)
        onMain { TestCallService.allowMerge(first, second) }
        waitUntil("the app to be told the calls can be merged") {
            callOf(SECOND).mergeableWith.contains(callOf(FIRST).id)
        }

        send(callOf(SECOND).id, CallAction.Merge(callOf(FIRST).id))

        waitUntil("the conference to show with both calls in it") {
            val conference = calls().firstOrNull { it.isConference }
            conference != null && conference.children.size == 2
        }
        val conference = calls().first { it.isConference }
        assertEquals(setOf(callOf(FIRST).id, callOf(SECOND).id), conference.children.toSet())
        assertEquals(conference.id, callOf(FIRST).parent)
        assertEquals(conference.id, callOf(SECOND).parent)
        assertEquals(1, TestCallService.conferences.size)

        // One member is taken out of the conference and stands on its own again.
        send(callOf(FIRST).id, CallAction.SeparateFromConference)
        waitUntil("the first call to leave the conference") { callOf(FIRST).parent == null }
        assertEquals(listOf(callOf(SECOND).id), calls().first { it.isConference }.children)
        assertTrue("separate" in TestCallService.conferences.single().events)

        // The other member hangs up: it is gone from the conference too.
        send(callOf(SECOND).id, CallAction.End)
        waitUntil("the second call to end") { PhoneDevice.stateOf(SECOND) == null }
        assertTrue("disconnect" in second.events)
        assertFalse(calls().any { it.children.contains(callOf(FIRST).id) })
        assertNotNull(PhoneDevice.stateOf(FIRST))
    }

    /**
     * The call rings while the screen is off and locked and the in-call service has not been
     * started: Telecom binds it for this call, and the call screen shows over the lock screen. A new
     * process cannot be had from inside the test process, so "cold" means the service was not bound.
     */
    @Test
    fun aCallRingingOnALockedPhoneBindsTheServiceAndShowsOverTheLock() {
        assumeTrue("Run with -e lockedDevice true to put the screen to sleep.", PhoneDevice.asked("lockedDevice"))
        assumeTrue("The in-call service is bound already.", LiveCalls.service == null)
        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        val keyguard = checkNotNull(PhoneDevice.context.getSystemService(KeyguardManager::class.java))
        val power = checkNotNull(PhoneDevice.context.getSystemService(PowerManager::class.java))
        try {
            device.sleep()
            waitUntil("the screen to turn off", seconds = 10) { !power.isInteractive }
            waitUntil("the phone to lock", seconds = 10) { keyguard.isKeyguardLocked }

            val call = checkNotNull(network).ring(LOCKED)

            waitUntil("Android to bind the in-call service") { LiveCalls.service != null }
            waitForState(LOCKED, CallState.Ringing)
            waitUntil("the call screen to open", seconds = 20) { LiveCalls.callScreenShown }
            assertTrue("The call screen must show over the lock, not unlock it", keyguard.isKeyguardLocked)
            assertTrue(
                "The call screen is not in front",
                device.wait(Until.hasObject(By.pkg(PhoneDevice.context.packageName).depth(0)), UI_WAIT_MILLIS),
            )

            // Answering from the lock screen's call screen reaches Telecom, and the phone stays locked.
            send(callOf(LOCKED).id, CallAction.Answer)
            waitForState(LOCKED, CallState.Active)
            assertTrue("answer" in call.events)
            assertTrue(keyguard.isKeyguardLocked)
        } finally {
            device.wakeUp()
            PhoneDevice.shell("wm dismiss-keyguard")
        }
    }

    /**
     * Opt in with `-e dndRing true` on a phone where priority DND allows [LOCKED], alarms are
     * disabled, ringing and vibration are enabled, and the app's full-screen access is denied.
     */
    @Test
    fun anAllowedCallPostsTheSoundAndVibrationAlertWithFullScreenDeniedAndThePhoneLocked() {
        assumeTrue(PhoneDevice.asked("dndRing"))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        val context = PhoneDevice.context
        val notifications = checkNotNull(context.getSystemService(NotificationManager::class.java))
        val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        val caller = Uri.fromParts(PhoneAccount.SCHEME_TEL, LOCKED, null)
        assumeTrue("Disable full-screen notification access first.", !notifications.canUseFullScreenIntent())
        assumeTrue(
            "Configure priority DND for the system-ring route.",
            DoNotDisturbRinging(context).via() == RingVia.System,
        )
        val categories = notifications.consolidatedNotificationPolicy.priorityCategories
        assumeTrue(categories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0)
        assumeTrue("Allow the test caller through DND.", notifications.matchesCallFilter(caller))
        val ringVolumeZero = audio.getStreamVolume(AudioManager.STREAM_RING) == 0
        val savedMode = Settings.Global.getInt(context.contentResolver, Settings.Global.MODE_RINGER, -1)
        val mode = ringerModeBySwitch(audio.ringerMode, savedMode, doNotDisturb = true, ringVolumeZero = ringVolumeZero)
        assumeTrue(mode == AudioManager.RINGER_MODE_NORMAL && !ringVolumeZero)
        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        try {
            device.sleep()
            waitUntil("the phone to lock") { keyguard.isKeyguardLocked }
            checkNotNull(network).ring(LOCKED)
            waitForState(LOCKED, CallState.Ringing)
            val tag = "sound_system_ring:${callOf(LOCKED).id.value}"
            waitUntil("the system ringtone and vibration notification") {
                notifications.activeNotifications.any { posted ->
                    posted.tag == tag &&
                        notifications.getNotificationChannel(posted.notification.channelId)?.let { channel ->
                            channel.sound != null && channel.shouldVibrate() &&
                                channel.audioAttributes?.usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
                        } == true
                }
            }
            assertTrue(keyguard.isKeyguardLocked)
        } finally {
            device.wakeUp()
            PhoneDevice.shell("wm dismiss-keyguard")
        }
    }

    /**
     * Opt in with `-e dndRingFallback true` after disabling the combined ringing channel in Settings.
     * Keep the regular incoming-call channel enabled so the call service can run in the foreground.
     */
    @Test
    fun aLockedAllowedCallUsesCallAudioWhenAndroidRefusesTheDedicatedRing() {
        assumeTrue(PhoneDevice.asked("dndRingFallback"))
        val context = PhoneDevice.context
        val notifications = checkNotNull(context.getSystemService(NotificationManager::class.java))
        val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
        val keyguard = checkNotNull(context.getSystemService(KeyguardManager::class.java))
        val channel = notifications.getNotificationChannel("sound_system_ring")
        assumeTrue(
            "Disable the combined ringing channel first.",
            channel?.importance == NotificationManager.IMPORTANCE_NONE,
        )
        assumeTrue("Configure the DND system-ring route.", DoNotDisturbRinging(context).via() == RingVia.System)
        val categories = notifications.consolidatedNotificationPolicy.priorityCategories
        assumeTrue("Turn off alarms in DND.", categories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0)
        val caller = Uri.fromParts(PhoneAccount.SCHEME_TEL, LOCKED, null)
        assumeTrue("Allow the test caller through DND.", notifications.matchesCallFilter(caller))
        val ringVolumeZero = audio.getStreamVolume(AudioManager.STREAM_RING) == 0
        val savedMode = Settings.Global.getInt(context.contentResolver, Settings.Global.MODE_RINGER, -1)
        val mode = ringerModeBySwitch(audio.ringerMode, savedMode, doNotDisturb = true, ringVolumeZero = ringVolumeZero)
        assumeTrue(mode == AudioManager.RINGER_MODE_NORMAL && !ringVolumeZero)
        val device = UiDevice.getInstance(PhoneDevice.instrumentation)
        try {
            device.sleep()
            waitUntil("the phone to lock") { keyguard.isKeyguardLocked }
            checkNotNull(network).ring(LOCKED)
            waitForState(LOCKED, CallState.Ringing)
            waitUntil("the fallback to play on the voice communication route") {
                audio.activePlaybackConfigurations.any {
                    it.audioAttributes.usage == AudioAttributes.USAGE_VOICE_COMMUNICATION
                }
            }
            waitUntil("Setup to record the ringing notification problem") { hasRingingNotificationFailure(context) }
            assertTrue(keyguard.isKeyguardLocked)
            val tag = "sound_system_ring:${callOf(LOCKED).id.value}"
            assertFalse(notifications.activeNotifications.any { it.tag == tag })
        } finally {
            device.wakeUp()
            PhoneDevice.shell("wm dismiss-keyguard")
        }
    }

    @Test
    fun aRingingCallThatTheCallerAbandonsIsRemovedFromTheApp() {
        val call = checkNotNull(network).ring(FIRST)
        waitForState(FIRST, CallState.Ringing)
        assertNull(calls().firstOrNull { it.isConference })

        onMain { call.end(DisconnectCause.MISSED) }

        waitUntil("the app to let go of the call") { calls().isEmpty() }
        waitUntil("the in-call service to be let go") { LiveCalls.calls.isEmpty() }
    }

    private companion object {
        const val UI_WAIT_MILLIS = 10_000L
    }
}
