package dev.smartdialer.domain.capability

import kotlinx.coroutines.flow.Flow

/** Watches one thing a feature needs, such as a permission or a model. */
fun interface CapabilityProbe {
    /**
     * The current state and then every change. It should emit soon after collection starts: until
     * it does, features that use it count as paused. Each such feature collects it separately.
     */
    fun state(): Flow<CapabilityState>
}

/** Everything the registry knows about one feature. Adding a feature needs only one of these. */
class FeatureSpec(
    val id: FeatureId,
    /** The feature's switch in the code. */
    val enabled: Boolean,
    /** Features that must be available first. */
    val requires: Set<FeatureId> = emptySet(),
    /** What else it needs, the most important first. */
    val probes: List<CapabilityProbe> = emptyList(),
)
