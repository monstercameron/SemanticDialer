package dev.smartdialer.feature.settings.common

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.ui.nav.LocalRoute

/**
 * The `ViewModel` of the page being drawn. It is keyed by the page's route, so a sample page and a
 * real one, or two different rules, never share one. [create] must not keep an activity.
 */
@Composable
internal inline fun <reified T : ViewModel> pageViewModel(crossinline create: () -> T): T {
    val route = LocalRoute.current.key
    return viewModel(key = "${T::class.java.name}/$route") { create() }
}
