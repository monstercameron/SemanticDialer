package dev.smartdialer.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.feature.settings.home.HearingPhone
import dev.smartdialer.feature.settings.home.HearingScreen
import dev.smartdialer.feature.settings.home.HearingSection
import dev.smartdialer.feature.settings.home.HearingState
import dev.smartdialer.feature.settings.home.LocalHearingPhone
import dev.smartdialer.feature.settings.home.Support
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** TTY and real-time text on the Settings page, with a pretend phone: no system screen opens. */
@RunWith(AndroidJUnit4::class)
class HearingSectionTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class FakePhone(var opens: Boolean = true) : HearingPhone {
        val asked = mutableListOf<HearingScreen>()

        override suspend fun read() = HearingState(tty = Support.Yes, rtt = Support.No)

        override fun open(screen: HearingScreen): Boolean {
            asked += screen
            return opens
        }
    }

    private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(phone: FakePhone, fontScale: Float = 1f) {
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(fontScale)) {
                CompositionLocalProvider(LocalHearingPhone provides phone) {
                    SmartDialerTheme {
                        Column(Modifier.verticalScroll(rememberScrollState())) { HearingSection() }
                    }
                }
            }
        }
    }

    @Test
    fun showsWhatThePhoneReportsAndOpensTheSystemScreens() {
        val phone = FakePhone()
        show(phone)
        compose.onNodeWithText(text(R.string.settings_hearing_tty_yes)).assertExists()
        compose.onNodeWithText(text(R.string.settings_hearing_rtt_no)).assertExists()
        compose.onNodeWithText(text(R.string.settings_hearing_call_settings)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.settings_hearing_accessibility)).performScrollTo().performClick()
        assertEquals(listOf(HearingScreen.CallAccessibility, HearingScreen.Accessibility), phone.asked)
        compose.checkAccessibility()
    }

    @Test
    fun saysWhenNoScreenOpens() {
        show(FakePhone(opens = false), fontScale = 2f)
        compose.onNodeWithText(text(R.string.settings_hearing_call_settings)).performScrollTo().performClick()
        compose.onNodeWithText(text(R.string.settings_hearing_no_screen)).performScrollTo().assertIsDisplayed()
    }
}
