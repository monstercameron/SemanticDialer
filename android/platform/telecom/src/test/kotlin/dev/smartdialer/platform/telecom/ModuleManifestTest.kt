package dev.smartdialer.platform.telecom

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ModuleManifestTest {
    // Tests run in the module's folder.
    private val manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(File("src/main/AndroidManifest.xml"))

    private fun elements(tag: String): List<Element> {
        val found = manifest.getElementsByTagName(tag)
        return (0 until found.length).map { found.item(it) as Element }
    }

    @Test
    fun asksForNothingElseAndNeverTheNetwork() {
        assertEquals(
            setOf("READ_CONTACTS", "READ_CALL_LOG", "WAKE_LOCK").map { "android.permission.$it" }.toSet(),
            elements("uses-permission").map { it.getAttribute("android:name") }.toSet(),
        )
    }

    @Test
    fun onlyTheSystemMayBindTheScreeningService() {
        val service = elements("service").single()

        assertEquals(
            "dev.smartdialer.platform.telecom.screening.SmartCallScreeningService",
            service.getAttribute("android:name"),
        )
        assertEquals("android.permission.BIND_SCREENING_SERVICE", service.getAttribute("android:permission"))
        assertEquals("true", service.getAttribute("android:exported"))
        assertEquals("android.telecom.CallScreeningService", elements("action").single().getAttribute("android:name"))
    }
}
