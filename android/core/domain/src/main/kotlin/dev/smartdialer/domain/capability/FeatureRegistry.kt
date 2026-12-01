package dev.smartdialer.domain.capability

import kotlinx.coroutines.flow.StateFlow

/** The one place that says whether each feature can be used. */
interface FeatureRegistry {
    /** The live state of feature [id]. */
    fun state(id: FeatureId): StateFlow<CapabilityState>
}
