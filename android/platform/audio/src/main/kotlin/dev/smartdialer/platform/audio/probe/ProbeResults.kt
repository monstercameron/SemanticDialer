package dev.smartdialer.platform.audio.probe

import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant

/** The things a phone may or may not do with the audio of a call. */
enum class AudioAbility { HearCaller, CaptureOwn, SpeakToCaller }

/**
 * What one test found. Only this module makes one, so that nothing else can claim a phone is able.
 * It holds no phone number and no sound.
 */
class AbilityResult internal constructor(
    val ability: AudioAbility,
    /** Where the call was heard during the test. */
    val output: CallOutput,
    val works: Boolean,
    /** The name of the way that worked. */
    val route: String?,
    /** Why it does not work. */
    val failure: AudioFailure?,
    val testedAt: Instant,
    /** The system build the test ran on. */
    val build: String,
) {
    override fun equals(other: Any?): Boolean = other is AbilityResult && key == other.key

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = key.toString()

    private val key get() = listOf(ability, output, works, route, failure, testedAt, build)
}

/** Where the results are kept, in the app's private storage. */
internal interface ProbeFile {
    /** The saved text, or null when there is none. Throws when it cannot be read. */
    fun read(): String?

    fun write(text: String)
}

internal class DiskProbeFile(private val file: File) : ProbeFile {
    override fun read(): String? = if (file.exists()) file.readText() else null

    override fun write(text: String) {
        val next = File(file.path + ".next")
        next.parentFile?.mkdirs()
        FileOutputStream(next).use {
            it.write(text.toByteArray())
            it.fd.sync()
        }
        Files.move(next.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE)
    }
}

/** Raise it when a change to the tests makes earlier results worthless. */
private const val HEADER = "smartdialer-audio-test 1"
private const val SEPARATOR = "\t"
private const val FIELDS = 7

/**
 * The stored results: the latest for each build, output and ability. A file that cannot be read or
 * understood counts as nothing tested.
 */
internal class ProbeResults(private val file: ProbeFile, build: String) {
    /** The running system's build. */
    val build: String = build.replace(Regex("[\\t\\r\\n]"), " ")

    private val current = MutableStateFlow(load())

    val all: StateFlow<List<AbilityResult>> = current.asStateFlow()

    /**
     * Keeps [result] in place of an earlier one. If it cannot be written, a good result is not
     * taken on, while a bad one still counts until the app stops.
     */
    @Synchronized
    fun save(result: AbilityResult) {
        val others = current.value.filterNot {
            it.build == result.build && it.output == result.output && it.ability == result.ability
        }
        val next = others + result
        try {
            file.write(text(next))
        } catch (failed: IOException) {
            if (!result.works) current.value = next
            throw failed
        }
        current.value = next
    }

    /** Marks a proven ability as not working. Nothing happens to one that was not proven. */
    @Synchronized
    fun disprove(ability: AudioAbility, output: CallOutput, failure: AudioFailure) {
        val old = current.value.firstOrNull {
            it.build == build && it.output == output && it.ability == ability && it.works
        } ?: return
        runCatching {
            save(AbilityResult(ability, output, false, null, failure, old.testedAt, build))
        }
    }

    private fun load(): List<AbilityResult> = try {
        val lines = file.read()?.lines()?.filter { it.isNotEmpty() }.orEmpty()
        if (lines.firstOrNull() != HEADER) emptyList() else lines.drop(1).map(::parse)
    } catch (_: Exception) {
        emptyList()
    }

    private fun text(results: List<AbilityResult>): String = buildString {
        appendLine(HEADER)
        for (it in results) {
            appendLine(
                listOf(
                    it.build,
                    it.ability.name,
                    it.output.name,
                    it.works.toString(),
                    it.route.orEmpty(),
                    it.failure?.name.orEmpty(),
                    it.testedAt.toEpochMilli().toString(),
                ).joinToString(SEPARATOR),
            )
        }
    }

    private fun parse(line: String): AbilityResult {
        val fields = line.split(SEPARATOR)
        require(fields.size == FIELDS)
        return AbilityResult(
            ability = AudioAbility.valueOf(fields[1]),
            output = CallOutput.valueOf(fields[2]),
            works = fields[3].toBooleanStrict(),
            route = fields[4].ifEmpty { null },
            failure = fields[5].ifEmpty { null }?.let(AudioFailure::valueOf),
            testedAt = Instant.ofEpochMilli(fields[6].toLong()),
            build = fields[0],
        )
    }
}
