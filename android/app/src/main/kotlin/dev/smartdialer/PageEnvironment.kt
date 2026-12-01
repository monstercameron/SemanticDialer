package dev.smartdialer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Route

/** Gives one page its route and the data and phone of the route's origin, never of both. */
@Composable
internal fun PageEnvironment(graph: AppGraph, route: Route, content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalRoute provides route,
        LocalRepositories provides graph.repositories(route.origin),
        LocalTelecom provides graph.telecom(route.origin),
        LocalIds provides graph.ids(route.origin),
        content = content,
    )
}
