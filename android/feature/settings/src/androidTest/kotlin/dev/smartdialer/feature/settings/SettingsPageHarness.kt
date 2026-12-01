package dev.smartdialer.feature.settings

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.testing.SequentialIds
import dev.smartdialer.testing.capability.FakeFeatureRegistry
import dev.smartdialer.testing.data.FakeRepositories
import dev.smartdialer.testing.platform.TestTimeSource
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** One settings page with fakes for everything the app would provide. */
class SettingsPageHarness(val origin: DataOrigin = DataOrigin.Sample) {
    val data = FakeRepositories(origin)
    val features = FakeFeatureRegistry()
    val fixes = mutableListOf<Fix>()
    lateinit var navigator: Navigator
        private set

    fun show(rule: ComposeContentTestRule, page: Page) {
        navigator = Navigator(listOf(page), homeOrigin = origin)
        val time = TestTimeSource()
        rule.setContent {
            CompositionLocalProvider(
                LocalRoute provides navigator.route,
                LocalRepositories provides data.repositories,
                LocalFeatures provides features,
                LocalFix provides { fixes += it },
                LocalIds provides SequentialIds(),
                LocalTimeSource provides time,
            ) {
                SmartDialerTheme {
                    Surface(Modifier.fillMaxSize()) { SettingsPage(navigator.current, navigator) }
                }
            }
        }
    }
}

/** Google's accessibility checks (labels, contrast, touch targets) on what is shown now. */
fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, ComponentActivity>.checkAccessibility() {
    enableAccessibilityChecks()
    onRoot().tryPerformAccessibilityChecks()
}
