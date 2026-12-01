package dev.smartdialer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.LayoutDirection
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeSettings
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.fold.Hinge
import dev.smartdialer.ui.fold.LocalHinge
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The app shell with sample pages on a window with an invented hinge: nothing to read or press lies
 * on it. The pages show invented data and these tests only look.
 */
@RunWith(AndroidJUnit4::class)
class HingeShellTest {
    @get:Rule
    val compose = createComposeRule()

    /** The hinge that was injected, in window pixels. */
    private var injected: Hinge? = null

    private fun show(
        page: Page,
        size: DpSize,
        vertical: Boolean,
        direction: LayoutDirection = LayoutDirection.Ltr,
        fontScale: Float = 1f,
    ) {
        val graph = InstrumentationRegistry.getInstrumentation().targetContext.appGraph
        val navigator = Navigator(start = listOf(page))
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then
                    DeviceConfigurationOverride.LayoutDirection(direction) then
                    DeviceConfigurationOverride.FontScale(fontScale),
            ) {
                CompositionLocalProvider(
                    LocalAppState provides graph.storage.state,
                    LocalFeatures provides graph.features,
                    LocalTimeSource provides graph.time,
                    LocalFix provides {},
                ) {
                    SmartDialerTheme {
                        Folded(vertical) { AppShell(navigator, graph, ThemeSettings(), onPreview = {}) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** [content] with a crease through its middle that separates the two halves. */
    @Composable
    private fun Folded(vertical: Boolean, content: @Composable () -> Unit) {
        var hinge by remember { mutableStateOf<Hinge?>(null) }
        val tracking = Modifier.onGloballyPositioned {
            val area = IntRect(it.positionInWindow().round(), it.size)
            val middle = area.center
            val bounds = if (vertical) {
                IntRect(middle.x, area.top, middle.x, area.bottom)
            } else {
                IntRect(area.left, middle.y, area.right, middle.y)
            }
            hinge = Hinge(bounds, vertical)
            injected = hinge
        }
        Box(Modifier.fillMaxSize().then(tracking), propagateMinConstraints = true) {
            CompositionLocalProvider(LocalHinge provides hinge, content = content)
        }
    }

    private fun assertNothingOnTheHinge() {
        val hinge = checkNotNull(injected)
        val readOrPressed = SemanticsMatcher("text or control") {
            val config = it.config
            SemanticsProperties.Text in config || SemanticsProperties.ContentDescription in config ||
                SemanticsProperties.EditableText in config || SemanticsActions.OnClick in config
        }
        val nodes = compose.onAllNodes(readOrPressed, useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue(nodes.isNotEmpty())
        nodes.forEach { node ->
            val place = node.boundsInWindow
            assertTrue("${node.config} lies on the hinge at $place", !place.isOn(hinge))
        }
    }

    /** What is scrolled out of sight has no size and lies nowhere. */
    private fun Rect.isOn(hinge: Hinge): Boolean = width > 0 && height > 0 &&
        left < hinge.bounds.right && right > hinge.bounds.left &&
        top < hinge.bounds.bottom && bottom > hinge.bounds.top

    private val unfolded = DpSize(900.dp, 800.dp)

    @Test
    fun twoPanesEndAtAVerticalHinge() {
        show(Page.Settings, unfolded, vertical = true)
        assertNothingOnTheHinge()
    }

    @Test
    fun twoPanesStandAboveEachOtherAroundAHorizontalHinge() {
        show(Page.Settings, unfolded, vertical = false)
        assertNothingOnTheHinge()
    }

    @Test
    fun rightToLeftWithLargeTextTheShellKeepsOffTheHinge() {
        show(Page.Settings, unfolded, vertical = true, direction = LayoutDirection.Rtl, fontScale = 2f)
        assertNothingOnTheHinge()
    }

    @Test
    fun theBottomBarKeepsItsDestinationsOffAVerticalHinge() {
        // Short windows have the bar instead of the rail.
        show(Page.Keypad, DpSize(800.dp, 470.dp), vertical = true)
        assertNothingOnTheHinge()
    }

    /** The three destinations of the bar, each on screen and none as wide as the bar. */
    private fun assertAllDestinationsShown(windowWidth: Int) {
        val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab), true)
            .fetchSemanticsNodes()
        assertEquals("destinations in the bar", Tab.entries.size, tabs.size)
        tabs.forEach { assertTrue("a tab ${it.boundsInWindow} fills the bar", it.size.width < windowWidth / 2) }
    }

    @Test
    fun theBottomBarShowsEveryDestination() {
        show(Page.Keypad, DpSize(400.dp, 800.dp), vertical = false)
        assertAllDestinationsShown(compose.onRoot().fetchSemanticsNode().size.width)
    }

    @Test
    fun theBottomBarShowsEveryDestinationBesideAVerticalHinge() {
        show(Page.Keypad, DpSize(800.dp, 470.dp), vertical = true)
        assertAllDestinationsShown(compose.onRoot().fetchSemanticsNode().size.width)
    }

    @Test
    fun onePageStaysOnOneSideOfAHorizontalHinge() {
        show(Page.Keypad, DpSize(500.dp, 900.dp), vertical = false)
        assertNothingOnTheHinge()
    }
}
