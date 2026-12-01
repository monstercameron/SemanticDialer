package dev.smartdialer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.calls.LocalLiveCallSupport
import dev.smartdialer.feature.everyday.LocalSpamNumbers
import dev.smartdialer.feature.portraits.LocalPortraitMedia
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Sample pages mark no real number. */
private val noSpamNumbers: StateFlow<Set<PhoneNumber>> = MutableStateFlow(emptySet())

/** Gives one page its route and the data and phone of the route's origin, never of both. */
@Composable
internal fun PageEnvironment(graph: AppGraph, route: Route, content: @Composable () -> Unit) {
    // Only the pages of real calls look anything up about callers.
    val calls = if (route.origin == DataOrigin.Real && route.page.area == Area.Calls) {
        viewModel(key = "app/calls") { graph.callScreenModel() }.support
    } else {
        null
    }
    CompositionLocalProvider(
        LocalRoute provides route,
        LocalRepositories provides graph.repositories(route.origin),
        LocalTelecom provides graph.telecom(route.origin),
        LocalIds provides graph.ids(route.origin),
        LocalPortraitMedia provides graph.portraitMedia(route.origin),
        LocalLiveCallSupport provides calls,
        LocalSpamNumbers provides if (route.origin == DataOrigin.Real) graph.spamNumbers else noSpamNumbers,
        content = content,
    )
}
