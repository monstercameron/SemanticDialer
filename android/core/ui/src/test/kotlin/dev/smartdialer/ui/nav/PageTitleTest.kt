package dev.smartdialer.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class PageTitleTest {
    @Test
    fun everyPageHasItsOwnTitleResource() {
        assertEquals(Page.entries.size, Page.entries.map { it.titleRes }.toSet().size)
    }

    @Test
    fun theEnglishResourcesMatchTheEnglishNames() {
        // Unit tests run in the module's directory.
        val strings = DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(File("src/main/res/values/strings.xml"))
            .getElementsByTagName("string")
        val byName = (0 until strings.length)
            .map { strings.item(it) as Element }
            .associate { it.getAttribute("name") to it.textContent }
        for (page in Page.entries) {
            val snake = page.name.replace(Regex("(?<!^)(?=[A-Z])"), "_").lowercase()
            assertEquals(page.title, byName["ui_page_${snake}_title"])
        }
    }
}
