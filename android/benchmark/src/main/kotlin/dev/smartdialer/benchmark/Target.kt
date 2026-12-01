package dev.smartdialer.benchmark

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until

/** The application id of the build under test. Gradle passes it in; by hand, use `-e targetAppId`. */
internal val targetAppId: String
    get() = requireNotNull(InstrumentationRegistry.getArguments().getString("targetAppId")) {
        "Pass -e targetAppId <application id> to the instrumentation."
    }

/** Starts the app from the launcher and waits until Home can be used. */
internal fun MacrobenchmarkScope.startAtHome() {
    pressHome()
    startActivityAndWait()
    // The window is blank while saved data is read, so wait for something on Home.
    check(device.wait(Until.hasObject(By.text("Search contacts")), 10_000)) { "Home did not appear." }
}
