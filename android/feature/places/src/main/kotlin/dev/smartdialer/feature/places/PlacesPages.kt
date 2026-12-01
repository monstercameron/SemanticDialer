// The entry of this module. Only this file reads what the app provides; it hands narrow interfaces
// to the ViewModels and plain state to the screens.

package dev.smartdialer.feature.places

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.components.CapabilityNotice
import dev.smartdialer.ui.components.OrdinaryAction
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFeatures
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.R as UiR

/**
 * Draws every page whose area is Places, from the route and repositories the app provides for it.
 * For the user's own data it also uses [LocalPlacesDevice].
 */
@Composable
fun PlacesPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Places, Page.PlaceEditor, Page.RecordingRules -> GatedPage(page, navigator, modifier)
        else -> Text(stringResource(page.titleRes), modifier)
    }
}

/**
 * The user's own pages say when their feature is not enabled and offer the sample instead; when it
 * is paused they say why above the page. Sample pages always work.
 */
@Composable
private fun GatedPage(page: Page, navigator: Navigator, modifier: Modifier) {
    val route = LocalRoute.current
    val rules = page == Page.RecordingRules
    val feature = if (rules) FeatureId.Recording else FeatureId.Places
    val state by LocalFeatures.current.state(feature).collectAsState()
    val onFix = LocalFix.current
    val back: (() -> Unit)? = if (navigator.canGoBack) ({ navigator.back() }) else null
    val real = route.origin == DataOrigin.Real

    if (real && state == CapabilityState.NotEnabled) {
        val title = when (page) {
            Page.RecordingRules -> R.string.places_rules_title
            Page.PlaceEditor -> R.string.places_editor_title_new
            else -> R.string.places_list_title
        }
        PageColumn(stringResource(title), back, modifier) {
            CapabilityNotice(
                feature,
                state,
                onFix,
                ordinaryAction = OrdinaryAction(UiR.string.ui_action_see_sample) {
                    // A real id means nothing to the sample, so open the page about nothing.
                    navigator.openSample(Destination.of(if (rules) page else Page.Places))
                },
            )
        }
        return
    }

    // Shown above the page: why it is paused, or that this preview was opened from real pages.
    val above: @Composable () -> Unit = {
        if (real) {
            CapabilityNotice(feature, state, onFix)
        } else if (navigator.homeOrigin == DataOrigin.Real) {
            Footnote(stringResource(R.string.places_sample_preview))
        }
    }
    when (page) {
        Page.PlaceEditor -> PlaceEditorRoute(navigator, back, above, modifier)
        Page.RecordingRules -> RecordingRulesRoute(navigator, back, above, modifier)
        else -> PlacesRoute(navigator, back, above, modifier)
    }
}
