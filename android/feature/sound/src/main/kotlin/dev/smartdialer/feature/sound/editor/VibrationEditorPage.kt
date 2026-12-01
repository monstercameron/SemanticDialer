package dev.smartdialer.feature.sound.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.feature.sound.FollowPage
import dev.smartdialer.feature.sound.rememberSoundDevices
import dev.smartdialer.model.PersonId
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTimeSource
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Route

/**
 * Whom the editor [editor] makes a melody for: the person of the melody list it was opened from,
 * or null for everyone.
 */
internal fun editedFor(routes: List<Route>, editor: Route): PersonId? {
    val list = routes.lastOrNull { it.origin == editor.origin && it.destination is Destination.Vibration }
    return (list?.destination as? Destination.Vibration)?.person
}

/** The melody editor's entry. */
@Composable
internal fun VibrationEditorPage(navigator: Navigator, onBack: (() -> Unit)?, modifier: Modifier) {
    val data = LocalRepositories.current
    val ids = LocalIds.current
    val time = LocalTimeSource.current
    val route = LocalRoute.current
    val devices = rememberSoundDevices()
    val source = (route.destination as? Destination.VibrationEditor)?.pattern
    val person = remember(route) { editedFor(navigator.routes, route) }
    val model = viewModel(key = "${route.key}/$person") {
        VibrationEditorViewModel(
            source,
            person,
            data.sounds,
            data.personPrefs,
            data.settings.ring,
            ids,
            time,
            devices.playback,
            createSavedStateHandle(),
        )
    }
    // The draft outlives folding and rotation, and is thrown away once the page is left.
    DisposableEffect(model) {
        onDispose {
            if (navigator.routes.none { it == route }) model.discard()
        }
    }
    FollowPage(model)
    val state by model.state.collectAsState()
    LaunchedEffect(state == null) {
        if (state == null) model.enter()
    }
    LaunchedEffect(state?.finished) {
        if (state?.finished == true) {
            if (navigator.canGoBack) navigator.back() else navigator.open(Destination.Vibration(person))
            model.discard()
        }
    }
    VibrationEditorScreen(state, model, onBack, modifier)
}
