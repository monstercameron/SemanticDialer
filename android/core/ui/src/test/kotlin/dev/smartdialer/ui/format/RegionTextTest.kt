package dev.smartdialer.ui.format

import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.ui.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** A string resource and the comment just above it. */
private class Words(val text: String, val comment: String?)

class RegionTextTest {
    private val resourceNames = R.string::class.java.fields.associate { it.getInt(null) to it.name }

    // Unit tests run in the module's directory.
    private fun strings(folder: String): Map<String, Words> {
        val found = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$folder/strings_regions.xml"))
            .getElementsByTagName("string")
        return (0 until found.length).map { found.item(it) as Element }.associate { element ->
            var before: Node? = element.previousSibling
            while (before != null && before.nodeType == Node.TEXT_NODE) before = before.previousSibling
            val comment = before?.takeIf { it.nodeType == Node.COMMENT_NODE }?.textContent?.trim()
            element.getAttribute("name") to Words(element.textContent, comment)
        }
    }

    @Test
    fun everyRegionOfTheTableHasWordsAndNoOtherDoes() {
        assertEquals(RecordingRegions.all.map { it.code.value }.toSet(), regionWords.keys)
    }

    @Test
    fun theEnglishResourcesSayExactlyWhatTheTableSays() {
        val english = strings("values")
        for (region in RecordingRegions.all) {
            val words = regionWords.getValue(region.code.value)
            assertEquals(region.name, english[resourceNames[words.name]]?.text)
            assertEquals(region.code.value, region.note, english[resourceNames[words.note]]?.text)
        }
    }

    @Test
    fun everyRegionHasSpanishWordsMadeFromTheCurrentEnglish() {
        val spanish = strings("values-es")
        for (region in RecordingRegions.all) {
            val words = regionWords.getValue(region.code.value)
            assertTrue(region.code.value, !spanish[resourceNames[words.name]]?.text.isNullOrBlank())
            val note = spanish[resourceNames[words.note]]
            assertTrue(region.code.value, !note?.text.isNullOrBlank())
            assertEquals(
                "Translate the changed summary again and update its comment: ${region.code.value}",
                "en: ${region.note}",
                note?.comment,
            )
        }
    }
}
