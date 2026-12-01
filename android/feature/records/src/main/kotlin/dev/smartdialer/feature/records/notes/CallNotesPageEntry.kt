package dev.smartdialer.feature.records.notes

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.LocalSealedAudio
import dev.smartdialer.feature.records.common.capabilityOf
import dev.smartdialer.feature.records.common.modelKey
import dev.smartdialer.feature.records.common.rememberPageOptions
import dev.smartdialer.feature.records.common.systemActions
import dev.smartdialer.feature.records.player.playerFactory
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

@Composable
internal fun CallNotesPageEntry(navigator: Navigator, modifier: Modifier = Modifier) {
    val repositories = LocalRepositories.current
    val route = LocalRoute.current
    val ids = LocalIds.current
    val summaries = capabilityOf(FeatureId.Summaries)
    val words = capabilityOf(FeatureId.Transcripts)
    val sealed = LocalSealedAudio.current
    // The application context outlives the page, as the ViewModel does.
    val context = LocalContext.current.applicationContext
    val model = viewModel(key = modelKey("notes")) {
        val source = CallNotesSource(
            origin = route.origin,
            notes = repositories.notes,
            transcripts = repositories.transcripts,
            recordings = repositories.recordings,
            callLog = repositories.callLog,
            contacts = repositories.contacts,
            places = repositories.places,
            tagging = repositories.settings.places.value.map { it.tagging },
        )
        CallNotesViewModel(
            id = (route.destination as? Destination.CallNotes)?.call,
            source = source,
            notes = repositories.notes,
            transcripts = repositories.transcripts,
            recordings = repositories.recordings,
            ids = ids,
            actions = systemActions(context, route.origin),
            capability = combine(summaries, words, ::NotesCapability),
            players = playerFactory(context, route.origin, sealed),
        )
    }
    CallNotesScreen(model, navigator, rememberPageOptions(navigator), modifier)
}
