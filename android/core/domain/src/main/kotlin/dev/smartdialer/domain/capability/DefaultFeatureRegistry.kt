package dev.smartdialer.domain.capability

import dev.smartdialer.domain.capability.CapabilityState.Available
import dev.smartdialer.domain.capability.CapabilityState.NotEnabled
import dev.smartdialer.domain.capability.CapabilityState.Paused
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn

/** Features require each other in a circle. [cycle] starts and ends with the same feature. */
class FeatureCycleException(val cycle: List<FeatureId>) :
    IllegalArgumentException("Features require each other: ${cycle.joinToString(" -> ")}")

/**
 * The registry built from a list of [specs].
 *
 * A feature is [NotEnabled] if it, or anything it requires directly or indirectly, is switched off
 * or has no spec. Otherwise its requirements are looked at in [FeatureId] order, then its probes in
 * list order, and the first that is not available decides. A paused requirement shows as
 * [PauseReason.DependencyPaused] and keeps that requirement's fix. A probe that has not answered,
 * or has failed, counts as [PauseReason.Unknown], so nothing is available before it is checked.
 *
 * A feature's probes are collected in [scope] from the first time its state, or the state of a
 * feature that requires it, is asked for. A switched-off feature's probes are never collected.
 *
 * @throws IllegalArgumentException if a feature has two specs.
 * @throws FeatureCycleException if features require each other, whether or not they are enabled.
 */
class DefaultFeatureRegistry(specs: Collection<FeatureSpec>, private val scope: CoroutineScope) : FeatureRegistry {
    private val specs: Map<FeatureId, FeatureSpec> = index(specs)

    private val states: Map<FeatureId, Lazy<StateFlow<CapabilityState>>>

    init {
        checkForCycles()
        // Each value locks only itself and then what it requires. Without cycles that cannot deadlock.
        states = FeatureId.entries.associateWith { lazy { build(it) } }
    }

    override fun state(id: FeatureId): StateFlow<CapabilityState> = states.getValue(id).value

    private fun build(id: FeatureId): StateFlow<CapabilityState> {
        val spec = specs[id]
        if (spec == null || !isEnabled(id)) return fixed(NotEnabled)

        val required = spec.requires.sorted().map { it to state(it) }
        val requirements = required.map { (feature, state) -> state.map { asRequirement(feature, it) } }
        val probes = spec.probes.map(::watch)
        val parts: List<Flow<CapabilityState>> = requirements + probes
        if (parts.isEmpty()) return fixed(Available)

        val initial = decide(
            required.map { (feature, state) -> asRequirement(feature, state.value) } +
                probes.map { UNKNOWN },
        )
        return combine<CapabilityState, CapabilityState>(parts) { decide(it.asList()) }
            .stateIn(scope, SharingStarted.Eagerly, initial)
    }

    private fun isEnabled(id: FeatureId): Boolean {
        val spec = specs[id] ?: return false
        return spec.enabled && spec.requires.all(::isEnabled)
    }

    private fun checkForCycles() {
        val cleared = mutableSetOf<FeatureId>()
        val path = mutableListOf<FeatureId>()

        fun visit(id: FeatureId) {
            if (id in cleared) return
            val seenAt = path.indexOf(id)
            if (seenAt >= 0) throw FeatureCycleException(path.drop(seenAt) + id)
            path.add(id)
            specs[id]?.requires?.sorted()?.forEach(::visit)
            path.removeAt(path.lastIndex)
            cleared.add(id)
        }

        FeatureId.entries.forEach(::visit)
    }

    private companion object {
        val UNKNOWN = Paused(PauseReason.Unknown)

        fun index(specs: Collection<FeatureSpec>): Map<FeatureId, FeatureSpec> {
            val repeated = specs.groupingBy { it.id }.eachCount().filterValues { it > 1 }.keys
            require(repeated.isEmpty()) { "More than one spec for: ${repeated.joinToString()}" }
            return specs.associateBy { it.id }
        }

        fun fixed(state: CapabilityState): StateFlow<CapabilityState> = MutableStateFlow(state).asStateFlow()

        fun watch(probe: CapabilityProbe): Flow<CapabilityState> =
            // Asking for the flow may fail too, so that happens inside the guarded part.
            flow { emitAll(probe.state()) }
                .onStart { emit(UNKNOWN) }
                .catch { emit(UNKNOWN) }

        /** What a requirement's [state] means for the feature that requires it. */
        fun asRequirement(feature: FeatureId, state: CapabilityState): CapabilityState = when {
            state !is Paused || state.reason == PauseReason.Unknown -> state
            else -> Paused(PauseReason.DependencyPaused(feature), state.fix)
        }

        fun decide(states: List<CapabilityState>): CapabilityState = states.firstOrNull { it != Available } ?: Available
    }
}
