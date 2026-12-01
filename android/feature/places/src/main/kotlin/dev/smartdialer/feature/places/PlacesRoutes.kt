// Each page's route: what it is about, its ViewModel and where its actions lead.

package dev.smartdialer.feature.places

import android.Manifest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.Fix
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalFix
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.flowOf
import java.util.UUID

/** Asked for together, as Android requires for precise location. */
private val locationPermissions = setOf(
    Manifest.permission.ACCESS_FINE_LOCATION,
    Manifest.permission.ACCESS_COARSE_LOCATION,
)

/** Android has "all the time" asked on its own, after the others. */
private fun permissionsFor(need: BackgroundNeed) = when (need) {
    BackgroundNeed.LocationFirst -> locationPermissions
    BackgroundNeed.AllTheTime -> setOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
}

@Composable
internal fun PlacesRoute(navigator: Navigator, back: (() -> Unit)?, above: @Composable () -> Unit, modifier: Modifier) {
    val route = LocalRoute.current
    val repositories = LocalRepositories.current
    val device = LocalPlacesDevice.current
    val onFix = LocalFix.current
    val viewModel = viewModel(key = route.key) {
        PlacesViewModel(repositories.origin, repositories.places, repositories.settings.places, device)
    }
    val state by viewModel.state.collectAsState()
    // The user may have moved, or allowed location, while the app was away.
    LifecycleResumeEffect(viewModel) {
        viewModel.askAgain()
        onPauseOrDispose {}
    }
    val actions = PlacesActions(
        back = back,
        setTagging = viewModel::setTagging,
        chooseHere = viewModel::chooseHere,
        checkLocation = viewModel::askAgain,
        allowLocation = { onFix(Fix.GrantPermissions(locationPermissions)) },
        edit = { navigator.open(Destination.PlaceEditor(it)) },
        allowBackground = { onFix(Fix.GrantPermissions(permissionsFor(it))) },
    )
    PlacesList(state, actions, modifier, above)
}

@Composable
internal fun PlaceEditorRoute(
    navigator: Navigator,
    back: (() -> Unit)?,
    above: @Composable () -> Unit,
    modifier: Modifier,
) {
    val route = LocalRoute.current
    val repositories = LocalRepositories.current
    val ids = LocalIds.current
    val device = LocalPlacesDevice.current
    val onFix = LocalFix.current
    val sample = route.origin == DataOrigin.Sample
    val location = if (sample) SimulatedLocation else device?.location
    val support = when {
        sample -> LocationSupport.Simulated
        location == null -> LocationSupport.None
        else -> LocationSupport.Phone
    }
    val id = (route.destination as? Destination.PlaceEditor)?.place
    val viewModel = viewModel(key = route.key) {
        PlaceEditorViewModel(createSavedStateHandle(), id, repositories.places, ids, location)
    }
    // Kept while the page is in the back stack, so a new one means the page was opened afresh.
    val visit = rememberSaveable(route.key) { UUID.randomUUID().toString() }
    val states = remember(viewModel, visit) {
        // Before the first frame, so that an old draft is never shown.
        viewModel.begin(visit)
        viewModel.state
    }
    val state by states.collectAsState()

    val finished = state.progress.finished
    LaunchedEffect(finished) {
        if (finished != null) {
            viewModel.finishHandled()
            // Naming the place first keeps an editor that stays beside the list on it.
            navigator.open(Destination.PlaceEditor(finished.place))
            navigator.back()
            if (navigator.current != Page.Places) navigator.open(Destination.Plain(Page.Places))
        }
    }
    val actions = PlaceEditorActions(
        back = back,
        edit = viewModel::edit,
        save = viewModel::save,
        delete = viewModel::delete,
        useLocation = viewModel::useCurrentLocation,
        forgetLocation = viewModel::forgetLocation,
        allowLocation = { onFix(Fix.GrantPermissions(locationPermissions)) },
    )
    PlaceEditor(state, support, actions, modifier, above)
}

@Composable
internal fun RecordingRulesRoute(
    navigator: Navigator,
    back: (() -> Unit)?,
    above: @Composable () -> Unit,
    modifier: Modifier,
) {
    val route = LocalRoute.current
    val repositories = LocalRepositories.current
    val device = LocalPlacesDevice.current
    val onFix = LocalFix.current
    val speech = noticeSpeech(route.origin, device)
    val person = (route.destination as? Destination.RecordingRules)?.person
    val viewModel = viewModel(key = route.key) {
        RecordingRulesViewModel(createSavedStateHandle(), person, repositories, device, speech)
    }
    val state by viewModel.state.collectAsState()
    LifecycleResumeEffect(viewModel) {
        viewModel.askAgain()
        onPauseOrDispose {}
    }
    val actions = RulesActions(
        back = back,
        choose = viewModel::choose,
        setStricter = viewModel::setStricter,
        search = viewModel::search,
        previewSpeech = viewModel::previewSpeech,
        openYourSide = { navigator.open(Destination.Plain(Page.Places)) },
        openTheirSide = person?.let { { navigator.open(Destination.Contact(it)) } },
        allowBackground = { onFix(Fix.GrantPermissions(permissionsFor(it))) },
    )
    RecordingRules(state, actions, modifier, above)
}

/**
 * A real phone can speak the notice only if the app has proved it. The sample pretends, through the
 * shared state that its call pages read too; this goes with that state (ARCHITECTURE.md wave 7).
 */
@Composable
private fun noticeSpeech(origin: DataOrigin, device: PlacesDevice?): NoticeSpeech {
    if (origin == DataOrigin.Real) return NoticeSpeech(device?.canSpeakNotice ?: flowOf(false))
    val sample = LocalAppState.current.places
    return remember(sample) {
        NoticeSpeech(snapshotFlow { sample.canSpeakNotice }) { sample.canSpeakNotice = it }
    }
}
