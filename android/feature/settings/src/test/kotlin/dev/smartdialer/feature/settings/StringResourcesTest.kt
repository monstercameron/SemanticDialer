package dev.smartdialer.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Rules from docs/i18n-and-a11y.md that this module's resources can be checked against. */
class StringResourcesTest {
    // Unit tests run in the module's directory.
    private val resources: List<Element> = DocumentBuilderFactory.newInstance()
        .newDocumentBuilder()
        .parse(File("src/main/res/values/strings.xml"))
        .documentElement
        .childElements()

    private fun Element.childElements(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private val name: (Element) -> String = { it.getAttribute("name") }

    /** Every text that is shown, with the name of the resource it belongs to. */
    private val texts: List<Pair<String, String>> = resources.flatMap { resource ->
        if (resource.tagName == "string") {
            listOf(name(resource) to resource.textContent)
        } else {
            resource.childElements().map { name(resource) to it.textContent }
        }
    }

    @Test
    fun everyNameHasTheModulePrefix() {
        assertEquals(emptyList<String>(), resources.map(name).filterNot { it.startsWith("settings_") })
    }

    @Test
    fun everyPluralHasOneAndOtherWithTheNumber() {
        val wrong = resources.filter { it.tagName == "plurals" }.filterNot { plural ->
            val forms = plural.childElements()
            forms.map { it.getAttribute("quantity") }.containsAll(listOf("one", "other")) &&
                forms.all { "%1$" in it.textContent }
        }
        assertEquals(emptyList<String>(), wrong.map(name))
    }

    @Test
    fun everyPlaceholderIsNumbered() {
        val unnumbered = Regex("%(?!\\d+\\$)")
        // A percent sign written as %% takes two characters, both of them fine.
        val wrong = texts.filter { unnumbered.containsMatchIn(it.second.replace("%%", "")) }.map { it.first }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun noTextUsesAStraightApostrophe() {
        assertEquals(emptyList<String>(), texts.filter { '\'' in it.second }.map { it.first })
    }
}
