// Fails the build on missing Spanish translations, hard-coded UI text and fixed comma joins in
// UI modules. docs/i18n-and-a11y.md section 2 has the rules. Applied by the root build file.
//   checkTranslations     checks the real sources; every check, assemble and bundle runs it
//   testTranslationRules  proves the rules catch violations, using made-up sources
//
// The code check is a search, not a compiler: it sees text written straight into the calls and
// properties that show it. Text reaching a screen through a variable is not seen.

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

object TranslationRules {
    /** On a line, or the line above, says that its text is deliberately not translated. */
    private const val MARKER = "i18n-ok"

    private class Resource(val kind: String, val texts: List<Pair<String, String>>)

    private fun Element.children(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    /** The translatable texts of one resource folder, given as the contents of its XML files. */
    private fun resources(files: List<String>): Map<String, Resource> = files.flatMap { xml ->
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.byteInputStream()).documentElement
            .children()
            .filter { it.tagName in setOf("string", "plurals", "string-array") }
            .filter { it.getAttribute("translatable") != "false" }
            .map { element ->
                val texts = if (element.tagName == "string") {
                    listOf("" to element.textContent)
                } else {
                    element.children().map { it.getAttribute("quantity") to it.textContent }
                }
                element.getAttribute("name") to Resource(element.tagName, texts)
            }
    }.toMap()

    private val placeholder = Regex("""%%|%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]""")

    private fun placeholders(resource: Resource) =
        resource.texts.flatMap { (_, text) -> placeholder.findAll(text).map { it.value } }
            .filter { it != "%%" }.toSortedSet()

    /** Why the Spanish resources of [module] do not match its English ones. */
    fun resourceProblems(module: String, english: List<String>, spanish: List<String>): List<String> {
        val wanted = resources(english)
        val found = resources(spanish)
        val missing = (wanted.keys - found.keys).map { "$module: $it has no Spanish translation." }
        val extra = (found.keys - wanted.keys).map { "$module: Spanish $it has no translatable English text." }
        val wrong = wanted.keys.intersect(found.keys).flatMap { name ->
            val from = wanted.getValue(name)
            val to = found.getValue(name)
            listOfNotNull(
                "is a ${to.kind} in Spanish and a ${from.kind} in English".takeIf { from.kind != to.kind },
                "has an empty Spanish text".takeIf { to.texts.any { it.second.isBlank() } },
                "has different placeholders in Spanish".takeIf { placeholders(from) != placeholders(to) },
                "needs the Spanish plural forms one and other".takeIf {
                    to.kind == "plurals" && !to.texts.map { it.first }.containsAll(listOf("one", "other"))
                },
                "has a different number of items in Spanish".takeIf {
                    to.kind == "string-array" && from.texts.size != to.texts.size
                },
            ).map { "$module: $name $it." }
        }
        return missing + extra + wrong
    }

    // What shows text, followed by a literal: as the first argument, after one plain argument such
    // as a context, or as the first branch of an `if`.
    private val sink = Regex(
        """(\bText\(|\bToast\.makeText\(|\b(?:ListRow|SwitchRow|SectionTitle|SegmentedGroup|DialerTopBar|""" +
            """ActionButton|Announcement|NotificationChannel)\(|\.(?:setContentTitle|setContentText|""" +
            """setSubText|setTicker|setTitle|setMessage|setDescription|setTextViewText|""" +
            """setContentDescription|newPlainText|createChooser)\(|""" +
            """\b(?:text|title|label|contentDescription|stateDescription|subtitle|supporting|""" +
            """supportingText|placeholder|onClickLabel|message|confirmLabel|dismissLabel)\s*=(?!=))""" +
            """\s*(?:[\w.]+,\s*)?(?:if\s*\([^()]*\)\s*(?:null\s+else\s+)?)?"((?:[^"\\\n]|\\.)*)"""",
    )

    private val template = Regex("""\$\{[^}]*\}|\$\w+|\\u[0-9a-fA-F]{4}|\\.""")

    private fun hasWords(literal: String) = template.replace(literal, " ").any { it.isLetter() }

    // Catch default and explicit comma joins in UI modules. Machine strings can use i18n-ok.
    private val commaList = Regex("""\bjoinToString\s*(?:\{|\(\s*(?:\)|(?:separator\s*=\s*)?",\s*"))""")

    /** The user interface text written into the Kotlin source [text]. */
    fun codeProblems(path: String, text: String): List<String> {
        val lines = text.lines()
        // Comment lines are blanked, so that line numbers stay.
        val code = lines.joinToString("\n") {
            val start = it.trimStart()
            if (start.startsWith("//") || start.startsWith("*") || start.startsWith("/*")) "" else it
        }
        val literals = sink.findAll(code).mapNotNull { match ->
            val (call, literal) = match.destructured
            // Animations are named for the tools in lower case, such as "key corner".
            val toolName = call.startsWith("label") && literal.firstOrNull()?.isLowerCase() == true
            val line = code.take(match.range.last).count { it == '\n' }
            val allowed = (line - 1..line).any { lines.getOrNull(it)?.contains(MARKER) == true }
            "$path:${line + 1}: text written into code: \"$literal\"".takeIf {
                hasWords(literal) && !toolName && !allowed
            }
        }.toList()
        if (!path.startsWith("feature/") && !path.startsWith("core/ui/")) return literals
        val lists = commaList.findAll(code).mapNotNull { match ->
            val line = code.take(match.range.first).count { it == '\n' }
            val allowed = (line - 1..line).any { lines.getOrNull(it)?.contains(MARKER) == true }
            "$path:${line + 1}: use listText for a displayed list".takeUnless { allowed }
        }
        return literals + lists
    }

    private val attribute = Regex(
        """android:(?:text|title|label|hint|contentDescription|description|summary)\s*=\s*"([^"@?][^"]*)"""",
    )

    /** The text written into a layout, another XML resource or a manifest. */
    fun xmlProblems(path: String, text: String): List<String> =
        attribute.findAll(text).map { it.groupValues[1] }.filter(::hasWords)
            .map { "$path: text written into XML: \"$it\"" }.toList()
}

abstract class CheckTranslations : DefaultTask() {
    /** The Kotlin and XML sources of the app. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val root: DirectoryProperty

    @TaskAction
    fun check() {
        val base = root.get().asFile
        val files = sources.files.map { it.relativeTo(base).invariantSeparatorsPath to it }.sortedBy { it.first }
        val problems = mutableListOf<String>()
        // A source set's folder, such as feature/calls/src/main, to its two sets of texts.
        val folders = files.filter { (path, _) -> path.endsWith(".xml") && "/res/values" in path }
            .groupBy { (path, _) -> path.substringBefore("/res/values") }
        var checked = 0
        for ((module, values) in folders) {
            fun contents(folder: String) = values.filter { (path, _) -> "/res/$folder/" in path }
                .map { (_, file) -> file.readText() }
            problems += TranslationRules.resourceProblems(module, contents("values"), contents("values-es"))
            checked++
        }
        for ((path, file) in files) {
            if (path.endsWith(".kt")) {
                problems += TranslationRules.codeProblems(path, file.readText())
            } else if ("/res/values" !in path) {
                problems += TranslationRules.xmlProblems(path, file.readText())
            }
        }
        if (checked == 0) problems += "No resource folders were found, so nothing was checked."
        if (problems.isNotEmpty()) {
            throw GradleException(
                "Translation problems (docs/i18n-and-a11y.md section 2):\n" +
                    problems.sorted().joinToString("\n") { "  $it" },
            )
        }
        logger.lifecycle("Translations: ${files.size} files checked, nothing missing.")
    }
}

abstract class TestTranslationRules : DefaultTask() {
    @TaskAction
    fun test() {
        fun xml(body: String) = listOf("<resources>$body</resources>")
        val wrong = mutableListOf<String>()

        fun expect(what: String, count: Int, found: List<String>) {
            if (found.size != count) wrong += "$what: expected $count problems, found $found"
        }

        fun resources(english: String, spanish: String) =
            TranslationRules.resourceProblems("m", xml(english), xml(spanish))

        val plain = """<string name="a">%1${'$'}s calls, 100%%</string>"""
        expect("a match", 0, resources(plain, """<string name="a">100%% de %1${'$'}s</string>"""))
        expect("not translatable", 0, resources("""<string name="a" translatable="false">X</string>""", ""))
        expect("a missing text", 1, resources(plain, ""))
        expect("an extra text", 1, resources("", """<string name="a">X</string>"""))
        expect("a lost placeholder", 1, resources(plain, """<string name="a">llamadas</string>"""))
        expect("an empty text", 1, resources("""<string name="a">X</string>""", """<string name="a"> </string>"""))
        val one = """<item quantity="one">x</item>"""
        val both = """<plurals name="p">$one<item quantity="other">y</item></plurals>"""
        expect("both forms", 0, resources(both, both))
        expect("a missing form", 1, resources(both, """<plurals name="p">$one</plurals>"""))
        val two = """<string-array name="s"><item>a</item><item>b</item></string-array>"""
        expect("a short list", 1, resources(two, """<string-array name="s"><item>a</item></string-array>"""))

        fun code(source: String) = TranslationRules.codeProblems("F.kt", source)
        val written = listOf(
            """Text("Hello")""",
            "Text(\n    \"Hello there\",\n)",
            """contentDescription = if (on) null else "All pages"""",
            """Toast.makeText(context, "Saved", Toast.LENGTH_LONG)""",
            """builder.setContentTitle("Call")""",
            """NotificationChannel(CHANNEL, "Calls", importance)""",
            """ListRow("Open", icon = icon)""",
            """label = "Answer"""",
            """Text("${'$'}count calls")""",
        )
        written.forEach { expect(it, 1, code(it)) }
        val fine = listOf(
            """Text(stringResource(R.string.a))""",
            """Text("${'$'}first · ${'$'}{second.name}")""",
            """label = "key corner"""",
            """// Text("Hello")""",
            "// i18n-ok: invented\nText(\"Hello\")",
            """if (message == "x") send()""",
        )
        fine.forEach { expect(it, 0, code(it)) }

        fun ui(source: String) = TranslationRules.codeProblems("feature/everyday/Contacts.kt", source)
        expect("default comma join", 1, ui("Text(names.joinToString { it.name })"))
        expect("explicit comma join", 1, ui("""Text(names.joinToString(", "))"""))
        expect("localized list", 0, ui("Text(listText(names))"))
        expect("stable key", 0, ui("// i18n-ok: item key\nitems(key = { ids.joinToString() })"))
        expect("a layout", 1, TranslationRules.xmlProblems("l.xml", """<TextView android:text="Hello" />"""))
        expect("a reference", 0, TranslationRules.xmlProblems("l.xml", """<TextView android:text="@string/a" />"""))

        if (wrong.isNotEmpty()) throw GradleException("Translation rules are wrong:\n" + wrong.joinToString("\n"))
        logger.lifecycle("Translation rules: the made-up violations are caught.")
    }
}

val testTranslationRules = tasks.register<TestTranslationRules>("testTranslationRules") {
    group = "verification"
    description = "Tests the translation rules."
}

val checkTranslations = tasks.register<CheckTranslations>("checkTranslations") {
    group = "verification"
    description = "Fails on a missing Spanish translation and on text written into code or layouts."
    dependsOn(testTranslationRules)
    root.set(layout.projectDirectory)
    sources.from(
        allprojects
            // Test fixtures, benchmarks and the throwaway engine check have no screens of their own.
            .filterNot { it.path == ":core:testing" || it.path == ":benchmark" || it.path.startsWith(":checks") }
            .map { module ->
                module.fileTree("src") {
                    include("*/kotlin/**/*.kt", "*/java/**/*.kt", "*/res/**/*.xml", "*/AndroidManifest.xml")
                    exclude("test*/**", "androidTest*/**", "sharedTest/**")
                }
            },
    )
}

subprojects {
    tasks.matching { it.name == "check" || it.name.startsWith("assemble") || it.name.startsWith("bundle") }
        .configureEach { dependsOn(checkTranslations) }
}
