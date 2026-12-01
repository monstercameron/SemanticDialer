// Whether a real page, or a section of one, can be used (ARCHITECTURE.md section 4). Sample pages
// are previews, so nothing gates them.

package dev.smartdialer.feature.settings.common

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.OrdinaryAction
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.R as UiR

/** A feature a real page needs, and its state now. */
@Immutable
internal data class Gate(val feature: FeatureId, val state: CapabilityState)

/** The gate of [feature] for the page being drawn, or null on a sample page. */
@Composable
internal fun rememberGate(feature: FeatureId): Gate? {
    if (LocalRoute.current.origin != DataOrigin.Real) return null
    val state by LocalFeatures.current.state(feature).collectAsState()
    return Gate(feature, state)
}

/** Whether this is a real page and [feature] is switched off, so that nothing about it is known. */
@Composable
internal fun notEnabledHere(feature: FeatureId): Boolean = rememberGate(feature)?.state == CapabilityState.NotEnabled

/**
 * [content], with the notice of [gate] when there is something to say. A feature that is not enabled
 * shows the notice and a way to the labeled sample preview, and none of the content.
 */
@Composable
internal fun Gated(gate: Gate?, navigator: Navigator, content: @Composable () -> Unit) {
    if (gate != null && gate.state != CapabilityState.Available) {
        val destination = LocalRoute.current.destination
        val sample = OrdinaryAction(UiR.string.ui_action_see_sample) { navigator.openSample(destination) }
        CapabilityNotice(
            gate.feature,
            gate.state,
            LocalFix.current,
            Modifier.padding(bottom = BlockGap),
            ordinaryAction = sample.takeIf { gate.state == CapabilityState.NotEnabled },
        )
    }
    if (gate?.state != CapabilityState.NotEnabled) content()
}
