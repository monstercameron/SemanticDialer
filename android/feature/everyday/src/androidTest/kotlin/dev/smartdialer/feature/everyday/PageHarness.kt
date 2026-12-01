package dev.smartdialer.feature.everyday

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.test.ext.junit.rules.ActivityScenarioRule
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Route

typealias PageRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** What the app would hand to one page, made of fakes. Nothing is called or opened. */
class PageHarness(val data: FakeRepositories, val features: FakeFeatureRegistry = allAvailable()) {
    val telecom = FakeTelecom()
    val navigator = Navigator(homeOrigin = data.origin)

    /** The fixes a page asked for. */
    val fixes = mutableListOf<Fix>()

    /** Draws the page of [destination], with text [fontScale] times its usual size, in [size] if given. */
    fun show(rule: PageRule, destination: Destination, fontScale: Float = 1f, size: DpSize? = null) {
        val time = TestTimeSource(start = NOW)
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalRoute provides Route(destination, data.origin),
                LocalRepositories provides data.repositories,
                LocalTelecom provides telecom,
                LocalFeatures provides features,
                LocalTimeSource provides time,
                LocalFix provides { fix -> fixes.add(fix) },
                LocalExternalApps provides ExternalApps { true },
                LocalDensity provides Density(density.density, density.fontScale * fontScale),
            ) {
                SmartDialerTheme(ThemeSettings()) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(if (size == null) Modifier.fillMaxSize() else Modifier.requiredSize(size)) {
                            EverydayPage(destination.page, navigator)
                        }
                    }
                }
            }
        }
    }
}
