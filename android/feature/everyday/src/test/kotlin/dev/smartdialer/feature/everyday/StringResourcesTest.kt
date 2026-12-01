package dev.smartdialer.feature.everyday

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Rules from docs/i18n-and-a11y.md that this module's resources and sources can be checked against. */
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

    private val sources = File("src/main/kotlin").walk().filter { it.extension == "kt" }.toList()

    @Test
    fun everyNameHasTheModulePrefix() {
        assertEquals(emptyList<String>(), resources.map(name).filterNot { it.startsWith("everyday_") })
    }

    @Test
    fun everyPlaceholderIsNumbered() {
        val unnumbered = Regex("%(?!%|\\d+\\$)")
        val wrong = resources.filter { unnumbered.containsMatchIn(it.textContent) }.map(name)
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun everyStringIsUsed() {
        val code = sources.joinToString("\n") { it.readText() }
        val unused = resources.map(name).filterNot { Regex("R\\.string\\.$it\\b").containsMatchIn(code) }
        assertEquals(emptyList<String>(), unused)
    }

    @Test
    fun noPageReadsTheOldSharedState() {
        val old = Regex("dev\\.smartdialer\\.(ui\\.data|sample|storage|androiddata)\\b")
        assertEquals(emptyList<String>(), sources.filter { old.containsMatchIn(it.readText()) }.map { it.name })
    }
}
