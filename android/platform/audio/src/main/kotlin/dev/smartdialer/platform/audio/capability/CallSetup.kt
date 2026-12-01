/*
 * What a test result depends on: everything that changes how the sound of a call travels. A result
 * counts only for exactly the configuration it was made in. While any part of a configuration is
 * unknown, nothing counts for it.
 */
package dev.smartdialer.platform.audio.capability

import dev.smartdialer.model.CallBearer
import dev.smartdialer.platform.audio.AudioCall
import dev.smartdialer.platform.audio.CallOutput
import kotlinx.coroutines.flow.StateFlow
import java.security.MessageDigest

/** The system software, apart from any call. */
internal data class SystemIdentity(
    /** `Build.FINGERPRINT`. */
    val build: String,
    /** `Build.VERSION.SECURITY_PATCH`: an update can change it alone. */
    val securityPatch: String,
)

/** One configuration of a call. Only this module makes one. */
class CallSetup internal constructor(
    /** The system build. */
    val build: String,
    val securityPatch: String,
    /** Which Shizuku server runs the privileged service, and which Shizuku app it came with. */
    val server: String,
    /** A code for the SIM or phone account. It does not give away the account. */
    val sim: String,
    val bearer: CallBearer,
    val output: CallOutput,
    /** A code for the Bluetooth device, and null for any other output. */
    val device: String?,
) {
    /** Whether [other] is the same SIM, network and output, whatever the software was. */
    internal fun sameLine(other: CallSetup): Boolean =
        sim == other.sim && bearer == other.bearer && output == other.output && device == other.device

    private val parts get() = listOf(build, securityPatch, server, sim, bearer, output, device)

    override fun equals(other: Any?): Boolean = other is CallSetup && parts == other.parts

    override fun hashCode(): Int = parts.hashCode()

    override fun toString(): String = parts.toString()
}

/** The parts of a configuration that can be unknown. */
enum class SetupPart {
    /** The system build or its security patch. */
    System,

    /** Which Shizuku is running. */
    Shizuku,

    /** The SIM or phone account of the call. */
    Sim,

    /** The network that carries the call. */
    Network,

    /** Where the call is heard. */
    Output,

    /** Which Bluetooth device. */
    BluetoothDevice,
}

private const val CODE_BYTES = 8

/** Makes the configuration of a call from what is known now. */
internal class CallSetups(
    val system: SystemIdentity,
    /** Which Shizuku is running, or null while that is not known. */
    val server: StateFlow<String?>,
) {
    private val build = system.build.clean()
    private val securityPatch = system.securityPatch.clean()

    /** What keeps [call] from having a configuration. */
    fun missing(call: AudioCall): Set<SetupPart> = buildSet {
        if (!build.known() || !securityPatch.known()) add(SetupPart.System)
        if (server.value?.clean()?.known() != true) add(SetupPart.Shizuku)
        if (call.account.isNullOrBlank()) add(SetupPart.Sim)
        if (call.bearer == CallBearer.Unknown) add(SetupPart.Network)
        if (call.output == CallOutput.Other) add(SetupPart.Output)
        if (call.output == CallOutput.Bluetooth && call.device.isNullOrBlank()) add(SetupPart.BluetoothDevice)
    }

    /** The configuration of [call] now, or null while any part of it is unknown. */
    fun of(call: AudioCall): CallSetup? {
        // Read once: it can change on another thread.
        val running = server.value?.clean()
        if (running == null || missing(call).isNotEmpty()) return null
        return CallSetup(
            build,
            securityPatch,
            running,
            code(checkNotNull(call.account)),
            call.bearer,
            call.output,
            call.device?.takeIf { call.output == CallOutput.Bluetooth }?.let(::code),
        )
    }

    /** Whether [setup] was made on the system and Shizuku of now. */
    fun current(setup: CallSetup): Boolean =
        setup.build == build && setup.securityPatch == securityPatch && setup.server == server.value?.clean()

    private fun String.clean() = replace(Regex("[\\t\\r\\n]"), " ")

    private fun String.known() = isNotBlank() && this != "unknown"

    /** Stands for an identifier without keeping it. */
    private fun code(identifier: String): String = MessageDigest.getInstance("SHA-256")
        .digest(identifier.toByteArray())
        .take(CODE_BYTES)
        .joinToString("") { "%02x".format(it) }
}
