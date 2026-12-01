package dev.smartdialer.features

import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.capability.PauseReason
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
}

/** [DeviceProbes] that look again after each of [changes], on [io]. */
internal class CheckingProbes(
    private val isDefaultDialer: () -> Boolean,
    private val isGranted: (String) -> Boolean,
    /** True once the saved data is open, false when it cannot be. */
    private val saved: Flow<Boolean>,
    private val changes: Flow<*>,
    private val io: CoroutineDispatcher,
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

    private fun probe(check: () -> CapabilityState) =
        CapabilityProbe { changes.map { check() }.distinctUntilChanged().flowOn(io) }
}
