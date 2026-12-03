package dev.smartdialer.notices

import dev.smartdialer.engine.speech.models.ModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NoticesTest {
    private val libraries = parseLibraries(File("src/main/assets/$LIBRARY_LIST").readText())
    private val about = File("src/main/assets/${NoticeText.About.asset}").readText()
    private val catalog = parseCatalog(File("../gradle/libs.versions.toml").readText())

    /** The texts the app's build copies out of other files, so they are not in the repository as such. */
    private val madeByTheBuild = setOf(
        NoticeText.Mit,
        NoticeText.LiteRt,
        NoticeText.LiteRtOthers,
        NoticeText.LiteRtLm,
        NoticeText.LiteRtLmOthers,
    )

    /** Catalog libraries that only build or test the app. Nothing of them is in the released app. */
    private val notShipped = setOf(
        "androidx.compose:compose-bom",
        "androidx.compose.ui:ui-tooling",
        "androidx.compose.ui:ui-test-junit4",
        "androidx.compose.ui:ui-test-junit4-accessibility",
        "androidx.compose.ui:ui-test-manifest",
        "org.jetbrains.kotlinx:kotlinx-coroutines-test",
        "junit:junit",
        "androidx.test:runner",
        "androidx.test:rules",
        "androidx.test.ext:junit",
        "androidx.test.uiautomator:uiautomator",
        "androidx.benchmark:benchmark-macro-junit4",
        "com.pinterest.ktlint:ktlint-cli",
    )

    @Test
    fun `every library in the version catalog has a notice entry`() {
        assertEquals(
            "Run tools/generate-notices.py, or name a library that is never shipped in notShipped.",
            emptyList<Declared>(),
            withoutNotice(catalog, libraries, notShipped),
        )
    }

    @Test
    fun `a catalog library without a notice entry, or with one for another version, is found`() {
        val sample = parseCatalog(
            """
            [versions]
            a = "2.0"
            [libraries]
            # A comment.
            listed = { module = "x:listed", version.ref = "a" }
            managed = { module = "x:managed" }
            old = { module = "x:old", version.ref = "a" }
            new = { group = "x", name = "new", version = "1.0" }
            test-only = { module = "x:test", version = "1.0" }
            [plugins]
            p = { id = "x.plugin", version.ref = "a" }
            """.trimIndent(),
        )
        val listed = parseLibraries(
            listOf("x:listed:2.0", "x:managed:3.0", "x:old:1.0").joinToString("\n") { "$it\tApache-2.0\t$it POM" },
        )
        assertEquals(listOf("old", "new"), withoutNotice(sample, listed, setOf("x:test")).map { it.alias })
    }

    @Test
    fun `a library said not to be shipped is in the catalog and not on the shipped list`() {
        val declared = catalog.map { it.module }.toSet()
        val listed = libraries.map { it.module.substringBeforeLast(':') }.toSet()
        for (module in notShipped) {
            assertTrue("$module is not in the catalog", module in declared)
            assertTrue("$module is shipped", module !in listed)
        }
    }

    @Test
    fun `every shipped library has a license text in the app`() {
        for (library in libraries) {
            val group = library.module.substringBefore(':')
            val texts = when {
                library.license.split(" and ").all { "Apache" in it } -> listOf(NoticeText.Apache)
                group == "dev.rikka.shizuku" -> listOf(NoticeText.Mit)
                group == "ai.moonshine" -> listOf(NoticeText.Moonshine, NoticeText.OnnxRuntime, NoticeText.Mpl)
                group == "com.google.protobuf" -> listOf(NoticeText.LiteRtLmOthers)
                "MIT" in library.license -> listOf(NoticeText.Mit)
                else -> emptyList()
            }
            assertTrue("No license text for ${library.module}: ${library.license}", texts.isNotEmpty())
        }
    }

    @Test
    fun `the runtimes are described for the versions the catalog names`() {
        val described = mapOf(
            "shizuku-api" to "version %s)",
            "sherpa-onnx" to "sherpa-onnx (version %s)",
            "moonshine-voice" to "Moonshine Voice (version %s)",
            "litertlm-android" to "LiteRT-LM %s",
        )
        for ((alias, words) in described) {
            val version = catalog.single { it.alias == alias }.version!!
            assertTrue("Check the notices for $alias $version", words.format(version) in about)
        }
    }

    @Test
    fun `every text on the notices screen is there, and every collected license is on the screen`() {
        val collected = File("../../licenses").listFiles().orEmpty().map { it.name }.toSet()
        for (text in NoticeText.entries - madeByTheBuild) {
            val folder = if (text.file in collected) "../../licenses" else "src/main/assets/$NOTICES_FOLDER"
            val file = File(folder, text.file)
            assertTrue("${text.file} is missing or empty", file.isFile && file.length() > 0)
        }
        assertEquals(emptySet<String>(), collected - NoticeText.entries.map { it.file }.toSet())
    }

    @Test
    fun `the collected licenses hold the lines they are shown for`() {
        mapOf(
            NoticeText.Moonshine to "Copyright (c) 2025 Useful Sensors, Inc. (dba Moonshine AI)",
            NoticeText.OnnxRuntime to "Copyright (c) Microsoft Corporation",
            NoticeText.SileroVad to "Copyright (c) 2020-present Silero Team",
            NoticeText.Mpl to "Mozilla Public License Version 2.0",
            NoticeText.CcBy4 to "Creative Commons Attribution 4.0 International Public License",
            NoticeText.CcBy3 to "Attribution 3.0 Unported",
        ).forEach { (text, line) -> assertTrue(text.file, line in File("../../licenses", text.file).readText()) }
    }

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
        assertTrue("This was read from the POM files" in about)
    }

    @Test
    fun `every model the app accepts has a notice, a credit and its license texts`() {
        // By id, so that a new model or a new version of one is looked at again.
        val texts = mapOf(
            "parakeet-tdt-0.6b-v3-litertlm" to listOf(NoticeText.CcBy4),
            "parakeet-tdt-0.6b-v3-int8" to listOf(NoticeText.CcBy4, NoticeText.SileroVad),
            "kokoro-82m-gpu-litertlm" to listOf(NoticeText.Apache),
            "gemma-4-e2b-it-2e12bfd" to listOf(NoticeText.Apache),
            "jev-style-2b-decision-v4.2-q4km" to listOf(NoticeText.Apache),
        )
        assertEquals(texts.keys, ModelCatalog.builtIn.models.map { it.id.value }.toSet())
        for (model in ModelCatalog.builtIn.models) {
            assertTrue(model.name, model.license.isNotBlank() && model.attribution.isNotBlank())
            assertTrue("${model.name} is not described", "\n${model.name}\n" in about.replace("\r\n", "\n"))
        }
    }

    @Test
    fun `a long text is cut into pieces that lose nothing`() {
        val text = (1..95).joinToString("\n")
        assertEquals(3, pieces(text).size)
        assertEquals(text, pieces(text).joinToString("\n"))
    }
}

/** A library of the version catalog. [version] is null where a bill of materials picks it. */
private data class Declared(val alias: String, val module: String, val version: String?)

/** The libraries of a version catalog. A line it cannot read fails, so that none is passed over. */
private fun parseCatalog(toml: String): List<Declared> {
    val entry = Regex("""([\w-]+)\s*=\s*\{(.*)}""")
    val field = Regex("""([\w.]+)\s*=\s*"([^"]*)"""")
    val versionLine = Regex("""([\w-]+)\s*=\s*"([^"]*)"""")
    val versions = mutableMapOf<String, String>()
    val libraries = mutableListOf<Declared>()
    var section = ""
    for (line in toml.lines().map { it.trim() }) {
        when {
            line.isEmpty() || line.startsWith("#") -> Unit

            line.startsWith("[") -> section = line

            section == "[versions]" -> {
                val (name, version) = requireNotNull(versionLine.matchEntire(line)) { line }.destructured
                versions[name] = version
            }

            section == "[libraries]" -> {
                val (alias, body) = requireNotNull(entry.matchEntire(line)) { line }.destructured
                val fields = field.findAll(body).associate { it.groupValues[1] to it.groupValues[2] }
                val module = fields["module"] ?: "${fields.getValue("group")}:${fields.getValue("name")}"
                val version = fields["version.ref"]?.let(versions::getValue) ?: fields["version"]
                libraries += Declared(alias, module, version)
            }
        }
    }
    return libraries
}

/** The libraries of [catalog] that are shipped but have no line in [listed] for their version. */
private fun withoutNotice(catalog: List<Declared>, listed: List<Library>, notShipped: Set<String>): List<Declared> =
    catalog.filter { declared ->
        declared.module !in notShipped &&
            listed.none {
                it.module.substringBeforeLast(':') == declared.module &&
                    (declared.version == null || it.module.substringAfterLast(':') == declared.version)
            }
    }
