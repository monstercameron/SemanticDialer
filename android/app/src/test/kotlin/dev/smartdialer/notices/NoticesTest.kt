package dev.smartdialer.notices

import dev.smartdialer.engine.speech.models.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoticesTest {
    private val libraries = parseLibraries(File("src/main/assets/$LIBRARY_LIST").readText())

    @Test
    fun `every runtime the app ships is listed with a license and where it was read`() {
        val names = libraries.map { it.module.substringBeforeLast(':') }.toSet()
        listOf(
            "dev.rikka.shizuku:api",
            "dev.rikka.shizuku:provider",
            "ai.moonshine:moonshine-voice",
            "local.k2fsa:sherpa-onnx-static-link-onnxruntime",
            "com.google.ai.edge.litert:litert",
            "com.google.ai.edge.litertlm:litertlm-android",
            "org.jetbrains.kotlin:kotlin-stdlib",
            "androidx.compose.material3:material3-android",
        ).forEach { assertTrue(it, it in names) }
        assertEquals(libraries.size, libraries.map { it.module }.toSet().size)
    }

    @Test
    fun `the Shizuku license is said to come from its POM`() {
        for (library in libraries.filter { it.module.startsWith("dev.rikka.shizuku:") }) {
            assertTrue(library.license, library.license.startsWith("MIT License"))
            assertEquals("${library.module} POM", library.source)
        }
        val about = File("src/main/assets/${NoticeText.About.asset}").readText()
        assertTrue("This was read from the POM files" in about)
    }

    @Test
    fun `every model the app accepts names its license and credit`() {
        for (model in ModelCatalog.builtIn.models) {
            assertTrue(model.name, model.license.isNotBlank() && model.attribution.isNotBlank())
        }
    }

    @Test
    fun `a long text is cut into pieces that lose nothing`() {
        val text = (1..95).joinToString("\n")
        assertEquals(3, pieces(text).size)
        assertEquals(text, pieces(text).joinToString("\n"))
    }
}
