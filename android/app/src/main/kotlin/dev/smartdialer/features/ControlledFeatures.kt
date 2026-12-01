package dev.smartdialer.features

import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.capability.FeatureRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Test seam. The installed tests have to change what the assistant feature says (as when Shizuku
 * starts or stops), which a test phone cannot be made to do: Shizuku is not installed there, and the
 * models that the rest of the chain needs are not imported. [forced] is null in the app, and then
 * every state is the real registry's. Tests set it to say what [FeatureId.AutoScreening] is, and set
 * it back to null.
 */
internal class ControlledFeatures(
    private val real: FeatureRegistry,
    private val forced: StateFlow<CapabilityState?>,
    scope: CoroutineScope,
) : FeatureRegistry {
    private val assistant = real.state(FeatureId.AutoScreening).let { shown ->
        combine(forced, shown) { say, actual -> say ?: actual }
            .stateIn(scope, SharingStarted.Eagerly, forced.value ?: shown.value)
    }

    override fun state(id: FeatureId): StateFlow<CapabilityState> =
        if (id == FeatureId.AutoScreening) assistant else real.state(id)
}
