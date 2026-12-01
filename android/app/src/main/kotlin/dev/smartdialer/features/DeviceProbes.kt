package dev.smartdialer.features

import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
import dev.smartdialer.model.ModelKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * Says when to look at the phone again. Android tells an app about neither its permissions nor the
 * phone app role changing, so the app calls [changed] when its screen returns and after asking.
 */
internal class DeviceChanges {
    private val count = MutableStateFlow(0L)

    /** A value now and after each [changed]. */
    val changes: Flow<Long> = count

    fun changed() = count.update { it + 1 }
}

/** The checks of the phone that features need. */
internal interface DeviceProbes {
    /** Whether the app is the default phone app. */
    fun defaultDialer(): CapabilityProbe

    /**
     * Whether every permission in [required] is granted. The fix asks for the missing ones, and
     * with them for any in [alsoAsk] that are missing, so one question covers both.
     */
    fun permissions(required: Set<String>, alsoAsk: Set<String> = emptySet()): CapabilityProbe

    /**
     * Whether the app's saved data can be used. Asking opens it. There is nothing the user can do
     * from a feature's notice; the app explains it on its own.
     */
    fun savedData(): CapabilityProbe

    /** Whether Shizuku is ready to be used for call audio. */
    fun shizuku(): CapabilityProbe

    /** Whether the call audio test has shown that both sides of a call can be captured. */
    fun callCapture(): CapabilityProbe

    /** Whether the call audio test has shown that speech reaches the other person. */
    fun speech(): CapabilityProbe

    /** Whether the call audio test has shown that the caller can be heard. */
    fun hearing(): CapabilityProbe

    /** Whether a model of [kind] has been imported. */
    fun model(kind: ModelKind): CapabilityProbe
}

/** What call audio itself can tell about Shizuku and the tests on this phone. */
internal class CallAudioProbes(
    val shizuku: CapabilityProbe,
    val capture: CapabilityProbe,
    val speech: CapabilityProbe,
    val hearing: CapabilityProbe,
)

/** [DeviceProbes] that look again after each of [changes], on [io]. */
internal class CheckingProbes(
    private val isDefaultDialer: () -> Boolean,
    private val isGranted: (String) -> Boolean,
    /** True once the saved data is open, false when it cannot be. */
    private val saved: Flow<Boolean>,
    private val changes: Flow<*>,
    private val io: CoroutineDispatcher,
    /** The call audio's own checks, made when first asked for. */
    private val audio: () -> CallAudioProbes,
    /** The kinds of model that are imported, now and after each change. */
    private val models: () -> Flow<Set<ModelKind>>,
) : DeviceProbes {
    override fun defaultDialer() = probe {
        if (isDefaultDialer()) {
            CapabilityState.Available
        } else {
            CapabilityState.Paused(PauseReason.NotDefaultDialer, Fix.BecomeDefaultDialer)
        }
    }

    override fun permissions(required: Set<String>, alsoAsk: Set<String>) = probe {
        if (required.all(isGranted)) {
            CapabilityState.Available
        } else {
            val missing = (required + alsoAsk).filterNot(isGranted).toSet()
            CapabilityState.Paused(PauseReason.PermissionMissing, Fix.GrantPermissions(missing))
        }
    }

    override fun savedData() = CapabilityProbe {
        saved.map { usable ->
            if (usable) CapabilityState.Available else CapabilityState.Paused(PauseReason.Unknown)
        }.distinctUntilChanged()
    }

    override fun shizuku() = CapabilityProbe { audio().shizuku.state() }

    override fun callCapture() = CapabilityProbe { audio().capture.state() }

    override fun speech() = CapabilityProbe { audio().speech.state() }

    override fun hearing() = CapabilityProbe { audio().hearing.state() }

    override fun model(kind: ModelKind) = CapabilityProbe {
        models().map { imported ->
            if (kind in imported) {
                CapabilityState.Available
            } else {
                CapabilityState.Paused(PauseReason.ModelMissing, Fix.ImportModel(kind))
            }
        }.distinctUntilChanged()
    }

    private fun probe(check: () -> CapabilityState) =
        CapabilityProbe { changes.map { check() }.distinctUntilChanged().flowOn(io) }
}
