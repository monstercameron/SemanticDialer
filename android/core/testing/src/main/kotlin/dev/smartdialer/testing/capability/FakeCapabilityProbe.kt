package dev.smartdialer.testing.capability

import dev.smartdialer.domain.capability.CapabilityProbe
import dev.smartdialer.domain.capability.CapabilityState
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** A probe the test controls. With [initial] null it stays silent until the first [report]. */
class FakeCapabilityProbe(initial: CapabilityState? = CapabilityState.Available) : CapabilityProbe {
    private val states = MutableSharedFlow<CapabilityState>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** How many collectors are watching now. */
    val collectorCount: Int get() = states.subscriptionCount.value

    init {
        if (initial != null) report(initial)
    }

    /** Sends [state] to every collector, and to later ones until the next report. */
    fun report(state: CapabilityState) {
        states.tryEmit(state)
    }

    override fun state(): Flow<CapabilityState> = states.asSharedFlow()
}
