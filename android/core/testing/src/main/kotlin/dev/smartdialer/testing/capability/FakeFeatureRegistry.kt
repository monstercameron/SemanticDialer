package dev.smartdialer.testing.capability

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A registry whose states the test sets directly, without specs or probes. A feature not listed in
 * [initial] is not enabled.
 */
class FakeFeatureRegistry(initial: Map<FeatureId, CapabilityState> = emptyMap()) : FeatureRegistry {
    private val states = FeatureId.entries.associateWith {
        MutableStateFlow(initial[it] ?: CapabilityState.NotEnabled)
    }

    override fun state(id: FeatureId): StateFlow<CapabilityState> = states.getValue(id).asStateFlow()

    /** Changes the state of feature [id]. */
    fun set(id: FeatureId, state: CapabilityState) {
        states.getValue(id).value = state
    }
}
