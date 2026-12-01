package dev.smartdialer.designsystem

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class ThemeLabelTest {
    @Test
    fun everyChoiceHasItsOwnLabelResource() {
        val labels = ThemeMode.entries.map { it.labelRes } +
            ColorSource.entries.map { it.labelRes } +
            SeedColor.entries.map { it.labelRes } +
            ColorStyle.entries.map { it.labelRes }
        assertEquals(labels.size, labels.toSet().size)
    }

    @Test
    fun theEnglishResourcesMatchTheEnglishNames() {
        // Unit tests run in the module's directory.
        val strings = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
            .getElementsByTagName("string")
        val texts = (0 until strings.length).map { strings.item(it) as Element }
        val names = texts.map { it.getAttribute("name") }
        assertEquals(emptyList<String>(), names.filterNot { it.startsWith("designsystem_") })
        val english = ThemeMode.entries.map { it.label } +
            ColorSource.entries.map { it.label } +
            SeedColor.entries.map { it.label } +
            ColorStyle.entries.map { it.label }
        assertEquals(english, texts.map { it.textContent })
    }
}
