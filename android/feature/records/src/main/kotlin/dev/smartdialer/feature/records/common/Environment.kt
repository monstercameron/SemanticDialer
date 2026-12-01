// What the page entries read from the app (ARCHITECTURE.md section 5). Nothing else in this
// module reads these; screens and `ViewModel`s are handed narrow interfaces.

package dev.smartdialer.feature.records.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

@Composable
internal fun rememberPageOptions(navigator: Navigator): PageOptions {
    val origin = LocalRoute.current.origin
    val fix = LocalFix.current
    val sample = origin == DataOrigin.Sample
    val preview = sample && navigator.homeOrigin == DataOrigin.Real
    return remember(sample, preview, fix) { PageOptions(sample, preview, fix) }
}

/** The state of [feature] for this page. Sample data needs no feature, so it always works. */
@Composable
internal fun capabilityOf(feature: FeatureId): Flow<CapabilityState> =
    if (LocalRoute.current.origin == DataOrigin.Sample) {
        flowOf(CapabilityState.Available)
    } else {
        LocalFeatures.current.state(feature)
    }

/** The key of a `ViewModel` of the page in front of the user, so that no page reuses another's. */
@Composable
internal fun modelKey(name: String): String = "records/$name/${LocalRoute.current.key}"
