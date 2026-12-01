package dev.smartdialer.platform.widget

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class WidgetManifestTest {
    // Tests run in the module's folder.
    private fun elements(file: String, tag: String): List<Element> {
        val found = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/$file"))
            .getElementsByTagName(tag)
        return (0 until found.length).map { found.item(it) as Element }
    }

    private fun manifest(tag: String) = elements("AndroidManifest.xml", tag)

    private val components = listOf("activity", "activity-alias", "service", "receiver", "provider")
        .flatMap(::manifest)

    @Test
    fun nothingIsExported() {
        assertEquals(6, components.size)
        components.forEach {
            assertEquals(it.getAttribute("android:name"), "false", it.getAttribute("android:exported"))
        }
    }

    @Test
    fun theActivityThatCanCallTakesNoIntentFilter() {
        val activity = manifest("activity").single()

        assertEquals("dev.smartdialer.platform.widget.WidgetCallActivity", activity.getAttribute("android:name"))
        assertEquals(0, activity.getElementsByTagName("intent-filter").length)
    }

    @Test
    fun onlyAndroidMayBindTheJob() {
        assertEquals(
            "android.permission.BIND_JOB_SERVICE",
            manifest("service").single().getAttribute("android:permission"),
        )
    }

    @Test
    fun asksForNothingElseAndNeverTheNetwork() {
        assertEquals(
            setOf("READ_CONTACTS", "READ_CALL_LOG", "CALL_PHONE").map { "android.permission.$it" }.toSet(),
            manifest("uses-permission").map { it.getAttribute("android:name") }.toSet(),
        )
    }

    @Test
    fun theWidgetsAreNeitherPolledNorOfferedOnLockScreens() {
        listOf("favorites", "recents").forEach { kind ->
            val info = elements("res/xml/widget_${kind}_info.xml", "appwidget-provider").single()

            assertEquals("0", info.getAttribute("android:updatePeriodMillis"))
            assertEquals("home_screen|not_keyguard", info.getAttribute("android:widgetCategory"))
            assertEquals("horizontal|vertical", info.getAttribute("android:resizeMode"))
            assertEquals("@layout/widget_locked", info.getAttribute("android:initialKeyguardLayout"))
        }
    }

    @Test
    fun spanishHasEveryText() {
        fun names(folder: String) = elements("res/$folder/strings.xml", "string").map { it.getAttribute("name") }

        assertEquals(names("values"), names("values-es"))
    }
}
