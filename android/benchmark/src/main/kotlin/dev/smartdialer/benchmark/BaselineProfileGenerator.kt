package dev.smartdialer.benchmark

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Records the code used at start and on the main tabs, to be compiled at installation. */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {
    @get:Rule
    val profile = BaselineProfileRule()

    @Test
    fun startAndMainTabs() = profile.collect(packageName = targetAppId, includeInStartupProfile = true) {
        startAtHome()
        listOf("Keypad", "Messages", "Home").forEach { tab ->
            checkNotNull(device.findObject(By.text(tab))) { "No $tab tab." }.click()
            device.waitForIdle()
        }
    }
}
