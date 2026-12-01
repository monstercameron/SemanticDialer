package dev.smartdialer.platform.audio.probe

import dev.smartdialer.model.CallBearer
import dev.smartdialer.platform.audio.AudioFailure
import dev.smartdialer.platform.audio.CallOutput
import dev.smartdialer.platform.audio.capability.CallSetup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
    /** The configuration of the call the test was made on. The result counts for no other. */
    val setup: CallSetup,
    val works: Boolean,
    /** The name of the way that worked. */
    val route: String?,
    /** Why it does not work. */
    val failure: AudioFailure?,
    val testedAt: Instant,
) {
    override fun equals(other: Any?): Boolean = other is AbilityResult && key == other.key

    override fun hashCode(): Int = key.hashCode()

    override fun toString(): String = key.toString()

    private val key get() = listOf(ability, setup, works, route, failure, testedAt)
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
private const val HEADER = "smartdialer-audio-test 2"
private const val SEPARATOR = "\t"
private const val FIELDS = 12

/**
 * The stored results: the latest for each SIM, network, output, device and ability. A file that
 * cannot be read or understood counts as nothing tested.
 *
 * The file is read in [scope], which is to run off the main thread: one of these is made while a
 * call comes in. Until it has been read [all] is empty, so that nothing counts as proven.
 */
internal class ProbeResults(private val file: ProbeFile, scope: CoroutineScope) {
    private val current = MutableStateFlow(emptyList<AbilityResult>())
    private var loaded = false

    val all: StateFlow<List<AbilityResult>> = current.asStateFlow()

    init {
        scope.launch { loadOnce() }
    }

    /**
     * Keeps [result] in place of an earlier one for the same line, whatever the software was then.
     * If it cannot be written, a good result is not taken on, while a bad one still counts until the
     * app stops. Before the file has been read, this first reads it or waits for that, so that no
     * saved result is lost.
     */
    @Synchronized
    fun save(result: AbilityResult) {
        loadOnce()
        val others = current.value.filterNot {
            it.ability == result.ability && it.setup.sameLine(result.setup)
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
    fun disprove(ability: AudioAbility, setup: CallSetup, failure: AudioFailure) {
        loadOnce()
        val old = current.value.firstOrNull { it.setup == setup && it.ability == ability && it.works } ?: return
        runCatching {
            save(AbilityResult(ability, setup, false, null, failure, old.testedAt))
        }
    }

    @Synchronized
    private fun loadOnce() {
        if (loaded) return
        current.value = load()
        loaded = true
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
                    it.setup.build,
                    it.setup.securityPatch,
                    it.setup.server,
                    it.setup.sim,
                    it.setup.bearer.name,
                    it.setup.output.name,
                    it.setup.device.orEmpty(),
                    it.ability.name,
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
        val setup = CallSetup(
            build = fields[0],
            securityPatch = fields[1],
            server = fields[2],
            sim = fields[3],
            bearer = CallBearer.valueOf(fields[4]),
            output = CallOutput.valueOf(fields[5]),
            device = fields[6].ifEmpty { null },
        )
        return AbilityResult(
            ability = AudioAbility.valueOf(fields[7]),
            setup = setup,
            works = fields[8].toBooleanStrict(),
            route = fields[9].ifEmpty { null },
            failure = fields[10].ifEmpty { null }?.let(AudioFailure::valueOf),
            testedAt = Instant.ofEpochMilli(fields[11].toLong()),
        )
    }
}
