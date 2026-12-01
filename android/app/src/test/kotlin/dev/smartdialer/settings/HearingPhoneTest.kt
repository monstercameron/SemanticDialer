package dev.smartdialer.settings

import android.provider.Settings
import android.telecom.TelecomManager
import dev.smartdialer.feature.settings.home.HearingScreen
import dev.smartdialer.feature.settings.home.Support
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HearingPhoneTest {
    @Test
    fun aRefusalOrNoAnswerIsUnknownNeverNo() {
        assertEquals(Support.Yes, supportOf { true })
        assertEquals(Support.No, supportOf { false })
        assertEquals(Support.Unknown, supportOf { null })
        assertEquals(Support.Unknown, supportOf { throw SecurityException() })
        assertEquals(Support.Unknown, supportOf { throw UnsupportedOperationException() })
    }

    @Test
    fun callSettingsStandInForMissingCallAccessibilitySettings() {
        val actions = actionsFor(HearingScreen.CallAccessibility)
        assertEquals(
            listOf(
                TelecomManager.ACTION_SHOW_CALL_ACCESSIBILITY_SETTINGS,
                TelecomManager.ACTION_SHOW_CALL_SETTINGS,
            ),
            actions,
        )
        assertEquals(listOf(Settings.ACTION_ACCESSIBILITY_SETTINGS), actionsFor(HearingScreen.Accessibility))
        val tried = mutableListOf<String>()
        val opened = openFirst(actions) {
            tried += it
            if (tried.size == 1) throw SecurityException()
        }
        assertTrue(opened)
        assertEquals(actions, tried)
    }

    @Test
    fun saysSoWhenNothingOpens() {
        assertFalse(openFirst(listOf("a", "b")) { throw SecurityException() })
    }
}
