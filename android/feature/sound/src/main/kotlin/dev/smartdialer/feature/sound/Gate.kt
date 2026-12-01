package dev.smartdialer.feature.sound

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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

/** What a sound page needs, and where its sample preview is. */
internal data class PageGate(val feature: FeatureId, val title: Int, val sample: Destination)

internal fun gateFor(page: Page): PageGate = when (page) {
    Page.Ringtones ->
        PageGate(FeatureId.Ringtones, R.string.sound_ringtones_title, Destination.Ringtones())

    Page.Vibration ->
        PageGate(FeatureId.Vibration, R.string.sound_vibration_title, Destination.Vibration())

    // A real person's sound has no sample of its own, so both preview the list.
    Page.ContactSound ->
        PageGate(FeatureId.Ringtones, R.string.sound_contact_title_unknown, Destination.of(Page.Sounds))

    Page.VibrationEditor ->
        PageGate(FeatureId.Vibration, R.string.sound_editor_title, Destination.Vibration())

    else -> PageGate(FeatureId.Ringtones, R.string.sound_sounds_title, Destination.of(Page.Sounds))
}

/** Sample pages always work. A real page opens unless its feature is not enabled. */
internal fun opens(origin: DataOrigin, state: CapabilityState): Boolean =
    origin == DataOrigin.Sample || state != CapabilityState.NotEnabled

/**
 * Draws [content] when the page can be used, with a notice above it when its feature is paused or
 * the page is a sample preview opened from real data. A real page whose feature is not enabled says
 * so, offers the sample, and creates nothing that would read the data.
 */
@Composable
internal fun FeatureGate(
    page: Page,
    navigator: Navigator,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val gate = gateFor(page)
    val origin = LocalRoute.current.origin
    val state by LocalFeatures.current.state(gate.feature).collectAsState()
    val fix = LocalFix.current
    if (!opens(origin, state)) {
        SoundScaffold(stringResource(gate.title), onBack, modifier) {
            CapabilityNotice(
                gate.feature,
                state,
                fix,
                ordinaryAction = OrdinaryAction(UiR.string.ui_action_see_sample) {
                    navigator.openSample(gate.sample)
                },
            )
        }
        return
    }
    val preview = origin == DataOrigin.Sample && navigator.homeOrigin == DataOrigin.Real
    val paused = origin == DataOrigin.Real && state is CapabilityState.Paused
    val notice: (@Composable () -> Unit)? = when {
        preview -> {
            { Footnote(stringResource(R.string.sound_sample_notice)) }
        }

        paused -> {
            { CapabilityNotice(gate.feature, state, fix) }
        }

        else -> null
    }
    CompositionLocalProvider(LocalPageNotice provides notice, content = content)
}
