package dev.smartdialer.feature.records.recordings

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.common.capabilityOf
import dev.smartdialer.feature.records.common.modelKey
import dev.smartdialer.feature.records.common.rememberPageOptions
import dev.smartdialer.feature.records.notes.DiscardCall
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.flow.map

@Composable
internal fun RecordingsPageEntry(navigator: Navigator, modifier: Modifier = Modifier) {
    val repositories = LocalRepositories.current
    val capability = capabilityOf(FeatureId.Recording)
    val model = viewModel(key = modelKey("recordings")) {
        val calls = RecordedCalls(repositories.recordings, repositories.notes, repositories.callLog)
        val tagging = repositories.settings.places.value.map { it.tagging }
        val discard = DiscardCall(repositories.notes, repositories.transcripts, repositories.recordings)
        RecordingsViewModel(calls, tagging, capability) { discard(it) }
    }
    RecordingsScreen(model, navigator, rememberPageOptions(navigator), modifier)
}
