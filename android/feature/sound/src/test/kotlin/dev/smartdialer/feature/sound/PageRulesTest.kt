package dev.smartdialer.feature.sound

import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.sound.editor.gridColumns
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PageRulesTest {
    @Test
    fun samplePagesAlwaysOpenAndRealOnesNeedTheFeature() {
        val paused = CapabilityState.Paused(PauseReason.PermissionMissing, null)

        assertEquals(true, opens(DataOrigin.Sample, CapabilityState.NotEnabled))
        assertEquals(false, opens(DataOrigin.Real, CapabilityState.NotEnabled))
        assertEquals(true, opens(DataOrigin.Real, paused))
        assertEquals(true, opens(DataOrigin.Real, CapabilityState.Available))
    }

    @Test
    fun everySoundPageIsGatedAndItsSampleIsASoundPage() {
        Page.entries.filter { it.area == Area.Sound }.forEach { page ->
            val gate = gateFor(page)
            assertEquals(Area.Sound, gate.sample.page.area)
            val vibration = page == Page.Vibration || page == Page.VibrationEditor
            assertEquals(if (vibration) FeatureId.Vibration else FeatureId.Ringtones, gate.feature)
        }
    }

    @Test
    fun aScreenReaderGetsFourColumnsOnlyWhenEightWouldBeTooNarrow() {
        assertEquals(8, gridColumns(328.dp, largeTargets = false))
        assertEquals(4, gridColumns(328.dp, largeTargets = true))
        assertEquals(8, gridColumns(600.dp, largeTargets = true))
        assertEquals(8, gridColumns(426.dp, largeTargets = true))
    }

    // Unit tests run in the module's directory.
    private val resources: List<Element> = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(File("src/main/res/values/strings.xml"))
        .documentElement
        .childElements()

    private fun Element.childElements(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private val name: (Element) -> String = { it.getAttribute("name") }

    @Test
    fun everyResourceHasTheModulePrefix() {
        assertEquals(emptyList<String>(), resources.map(name).filterNot { it.startsWith("sound_") })
    }

    @Test
    fun everyPluralHasBothForms() {
        val without = resources.filter { it.tagName == "plurals" }.filterNot { plural ->
            plural.childElements().map { it.getAttribute("quantity") }.containsAll(listOf("one", "other"))
        }
        assertEquals(emptyList<String>(), without.map(name))
    }

    @Test
    fun everyPlaceholderIsNumbered() {
        val unnumbered = Regex("%(?!%|\\d+\\$)")
        val wrong = resources.filter { unnumbered.containsMatchIn(it.textContent) }.map(name)
        assertEquals(emptyList<String>(), wrong)
    }
}
