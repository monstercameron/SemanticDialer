package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.calls.preview.AfterCallPreview
import dev.smartdialer.feature.calls.preview.LiveTranscriptPreview
import dev.smartdialer.feature.calls.preview.PretendPhone
import dev.smartdialer.feature.calls.preview.PreviewCalls
import dev.smartdialer.feature.calls.preview.PreviewViewModel
import dev.smartdialer.feature.calls.preview.SampleHooks
import dev.smartdialer.feature.calls.preview.SavedPortraitPreview
import dev.smartdialer.feature.calls.preview.ScreeningPreview
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.ui.LocalCallClock
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * Draws every page whose area is Calls. A sample page shows simulated calls and sets them up; a
 * page of real data only shows the real calls, with the screens real calls always have.
 */
@Composable
fun CallsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    require(page.area == Area.Calls) { "${page.name} is not a call page" }
    val route = LocalRoute.current
    val gateway = LocalTelecom.current
    val time = LocalTimeSource.current
    val phone = gateway as? PretendPhone
    if (route.origin != DataOrigin.Sample || phone == null) {
        // A portrait page asked for with a person and no call is the editor's preview.
        val previewed = (route.destination as? Destination.DuringCall)
            ?.takeIf { page == Page.IncomingPortrait && it.call == null }
            ?.person
        when {
            gateway.calls.collectAsState().value.isNotEmpty() -> LiveCallScreen(gateway, time, modifier)
            previewed != null -> SavedPortraitPreview(navigator, previewed, modifier)
            else -> NoCall(modifier)
        }
        return
    }
    val repositories = LocalRepositories.current
    val ids = LocalIds.current
    val app = LocalAppState.current
    val hooks = remember(app) { SampleHooks(app) }
    val preview = viewModel(key = "calls/preview") {
        PreviewViewModel(gateway, phone, repositories, ids, time, hooks.speaking, hooks.canSpeakNotice())
    }
    val model = viewModel(key = "calls/sample") { CallViewModel(gateway, preview.support) }

    if (page != Page.AfterCall) {
        val target = route.destination as? Destination.DuringCall
        LaunchedEffect(route.key) { preview.enter(page, target?.person, target?.call) }
        // The user ended the last call here, so what is left of it is shown.
        LaunchedEffect(model, preview) {
            model.finished.collect {
                val done = model.takeFinished() ?: return@collect
                navigator.open(Destination.AfterCall(preview.finish(done)))
            }
        }
    }
    CompositionLocalProvider(LocalCallClock provides time) {
        when (page) {
            Page.Screening -> ScreeningPreview(navigator, preview, model, modifier)
            Page.LiveTranscript -> LiveTranscriptPreview(navigator, preview, model, modifier)
            Page.AfterCall -> AfterCallPreview(navigator, preview, hooks, modifier)
            else -> PreviewCalls(page, navigator, preview, model, hooks, modifier)
        }
    }
}
