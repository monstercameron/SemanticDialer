package dev.smartdialer

import dev.smartdialer.ui.nav.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ScreenshotExtrasTest {
    private fun mustNotBeRead(): Nothing = error("A release build read an extra.")

    @Test
    fun `outside a debug build the extras are not read`() {
        assertNull(screenshotRequest(debug = false, page = ::mustNotBeRead, dark = ::mustNotBeRead))
    }

    @Test
    fun `the build type itself decides`() {
        // Holds for whichever variant is under test; the release APK is checked with R8's usage list.
        val asked = screenshotRequest(BuildConfig.DEBUG, page = { Page.Setup.name }, dark = { true })
        assertEquals(if (BuildConfig.DEBUG) ScreenshotRequest(Page.Setup, true) else null, asked)
    }

    @Test
    fun `an unknown page asks for none`() {
        val asked = screenshotRequest(debug = true, page = { "Nowhere" }, dark = { null })
        assertEquals(ScreenshotRequest(null, null), asked)
    }
}

/** Nothing the app stores may be copied off the phone by Android. */
class DataExtractionRulesTest {
    private fun xml(path: String) =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path)).documentElement

    private fun Element.children(name: String): List<Element> {
        val found = getElementsByTagName(name)
        return (0 until found.length).map { found.item(it) as Element }
    }

    @Test
    fun `cloud backup and moving to another phone leave everything out`() {
        val rules = xml("../core/storage/src/main/res/xml/storage_data_extraction_rules.xml")
        val domains = listOf("root", "file", "database", "sharedpref", "external")
        val all = domains + domains.filter { it != "external" }.map { "device_$it" }
        for (way in listOf("cloud-backup", "device-transfer")) {
            val section = rules.children(way).single()
            assertEquals(emptyList<Element>(), section.children("include"))
            assertEquals(all.toSet(), section.children("exclude").map { it.getAttribute("domain") }.toSet())
        }
    }

    @Test
    fun `the manifests name the rules and keep backup off`() {
        val storage = xml("../core/storage/src/main/AndroidManifest.xml").children("application").single()
        assertEquals("@xml/storage_data_extraction_rules", storage.getAttribute("android:dataExtractionRules"))
        val app = xml("src/main/AndroidManifest.xml").children("application").single()
        assertEquals("false", app.getAttribute("android:allowBackup"))
    }
}
