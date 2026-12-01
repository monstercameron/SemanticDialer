package dev.smartdialer.ringing

import android.app.NotificationManager
import android.media.AudioManager
import android.telecom.Call
import dev.smartdialer.feature.sound.device.RingVia
import dev.smartdialer.feature.sound.ring.Ringer
import dev.smartdialer.feature.sound.ring.RingingCall
import dev.smartdialer.model.CallId
import dev.smartdialer.model.PhoneNumber
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

private val CALL = CallId("live:1")
private val OTHER = CallId("live:2")

/** The last-resort ringer's decisions, and the ringing of a call the assistant gives back. */
@OptIn(ExperimentalCoroutinesApi::class)
class AlertRingingTest {
    private val both = LastResort(vibrate = true, sound = true)
    private val nothing = LastResort()

    private fun call(suppressed: Boolean? = false, silent: Boolean = false, callback: Boolean? = false) = RingingCall(
        CALL,
        suppressedByDoNotDisturb = suppressed,
        silentRingingRequested = silent,
        emergencyCallback = callback,
    )

    /** Do Not Disturb in priority mode, as a phone reports it with the switch on [saved]. */
    private fun doNotDisturb(saved: Int?, volumeZero: Boolean = false) = PhoneSettingsNow(
        reportedMode = AudioManager.RINGER_MODE_SILENT,
        savedMode = saved,
        interruptionFilter = NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        ringVolumeZero = volumeZero,
    )

    private fun plain(mode: Int) = PhoneSettingsNow(mode, mode, NotificationManager.INTERRUPTION_FILTER_ALL)

    @Test
    fun aCallerDoNotDisturbLetsThroughRingsThoughThePhoneReportsSilent() {
        assertEquals(both, lastResort(call(), doNotDisturb(AudioManager.RINGER_MODE_NORMAL)))
        assertEquals(
            LastResort(vibrate = true),
            lastResort(call(), doNotDisturb(AudioManager.RINGER_MODE_VIBRATE)),
        )
        // The switch itself still silences.
        assertEquals(nothing, lastResort(call(), doNotDisturb(AudioManager.RINGER_MODE_SILENT)))
        // Where the switch cannot be read, the ring volume tells.
        assertEquals(both, lastResort(call(), doNotDisturb(null)))
        assertEquals(LastResort(vibrate = true), lastResort(call(), doNotDisturb(null, volumeZero = true)))
    }

    @Test
    fun doNotDisturbIsNeverSetAside() {
        val phone = doNotDisturb(AudioManager.RINGER_MODE_NORMAL)
        assertEquals(nothing, lastResort(call(suppressed = true), phone))
        // Not told whether the caller is let through.
        assertEquals(nothing, lastResort(call(suppressed = null), phone))
        assertEquals(nothing, lastResort(call(suppressed = true, callback = null), phone))
    }

    @Test
    fun aCallerLetThroughIsAnnouncedByWhatGetsThrough() {
        val phone = doNotDisturb(AudioManager.RINGER_MODE_NORMAL)
        val onVibrate = doNotDisturb(AudioManager.RINGER_MODE_VIBRATE)
        val silent = doNotDisturb(AudioManager.RINGER_MODE_SILENT)
        listOf(RingVia.Alarm, RingVia.System, RingVia.Ringtone).forEach { via ->
            assertEquals(both.copy(via = via), lastResort(call(), phone.copy(via = via)))
            assertEquals(LastResort(vibrate = true, via = via), lastResort(call(), onVibrate.copy(via = via)))
            assertEquals(nothing, lastResort(call(), silent.copy(via = via)))
            assertEquals(nothing, lastResort(call(suppressed = true), phone.copy(via = via)))
            assertEquals(nothing, lastResort(call(suppressed = null), phone.copy(via = via)))
        }
        assertEquals(nothing, lastResort(call(), phone.copy(via = RingVia.Nothing)))
    }

    @Test
    fun withoutDoNotDisturbTheReportedModeDecides() {
        assertEquals(both, lastResort(call(suppressed = null), plain(AudioManager.RINGER_MODE_NORMAL)))
        assertEquals(nothing, lastResort(call(), plain(AudioManager.RINGER_MODE_SILENT)))
    }

    @Test
    fun aRequestToRingSilentlyNeverSilencesAPossibleCallback() {
        val phone = plain(AudioManager.RINGER_MODE_NORMAL)
        assertEquals(nothing, lastResort(call(silent = true), phone))
        assertEquals(both, lastResort(call(silent = true, callback = null), phone))
        assertEquals(both, lastResort(call(silent = true, callback = true), phone))
    }

    private class Heard : Ringer {
        val asked = mutableListOf<RingingCall>()
        val stopped = mutableListOf<CallId?>()

        override fun ring(call: RingingCall) {
            asked += call
        }

        override fun silence() = Unit

        override fun stop(call: CallId?) {
            stopped += call
        }
    }

    @Test
    fun aCallGivenBackRingsTheAppsRingerWithItsNumberAndFlags() = runTest {
        val ringer = Heard()
        val ringing = CallRinging(
            ringer = { ringer },
            backup = { Heard() },
            ready = {},
            scope = CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            log = {},
        )
        val facts = RingingFacts(
            CALL,
            Call.STATE_RINGING,
            number = PhoneNumber("5550101"),
            silentRingingRequested = true,
            suppressedByDoNotDisturb = true,
            emergencyCallback = { false },
        )
        val alert = CallAlertRinger(ringing) { facts.takeIf { _ -> it == CALL } }

        alert.ring(CALL)

        val asked = ringer.asked.single()
        assertEquals(PhoneNumber("5550101"), asked.number)
        assertEquals(true, asked.suppressedByDoNotDisturb)
        assertEquals(true, asked.silentRingingRequested)
        assertEquals(false, asked.emergencyCallback)
        assertEquals(false, asked.otherCallInProgress)

        // Another call's alert ending leaves this one.
        alert.stop(OTHER)
        assertEquals(emptyList<CallId?>(), ringer.stopped)
        alert.stop(CALL)
        assertEquals(listOf<CallId?>(CALL), ringer.stopped)
        // And it can ring again.
        alert.ring(CALL)
        assertEquals(2, ringer.asked.size)
    }
}
