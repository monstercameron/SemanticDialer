package dev.smartdialer.feature.records.messages

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.records.LocalSealedAudio
import dev.smartdialer.feature.records.LocalVoicemail
import dev.smartdialer.feature.records.LocalVoicemailSummaries
import dev.smartdialer.feature.records.LocalVoicemailTranscripts
import dev.smartdialer.feature.records.common.capabilityOf
import dev.smartdialer.feature.records.common.modelKey
import dev.smartdialer.feature.records.common.rememberPageOptions
import dev.smartdialer.feature.records.common.systemActions
import dev.smartdialer.feature.records.player.playerFactory
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Navigator

/** One for each origin, shared by the list and the message page. */
@Composable
private fun messageDeletions(): MessageDeletions {
    val messages = LocalRepositories.current.messages
    return viewModel(key = "records/deletions/${LocalRoute.current.origin}") { MessageDeletions(messages) }
}

@Composable
internal fun MessagesPageEntry(navigator: Navigator, modifier: Modifier = Modifier) {
    val repositories = LocalRepositories.current
    val telecom = LocalTelecom.current
    val origin = LocalRoute.current.origin
    val capability = capabilityOf(FeatureId.TakeMessage)
    val deletions = messageDeletions()
    val voicemail = LocalVoicemail.current.takeIf { origin == DataOrigin.Real }
    val model = viewModel(key = modelKey("messages")) {
        MessagesViewModel(
            repositories.messages,
            repositories.contacts,
            telecom,
            deletions,
            capability,
            origin,
            voicemail,
        )
    }
    MessagesScreen(model, deletions, navigator, rememberPageOptions(navigator), modifier)
}

@Composable
internal fun MessagePageEntry(navigator: Navigator, modifier: Modifier = Modifier) {
    val repositories = LocalRepositories.current
    val telecom = LocalTelecom.current
    val route = LocalRoute.current
    val capability = capabilityOf(FeatureId.TakeMessage)
    val deletions = messageDeletions()
    // The application context outlives the page, as the ViewModel does.
    val context = LocalContext.current.applicationContext
    // Messages taken here are encrypted, as recordings are.
    val sealed = LocalSealedAudio.current
    val voicemail = LocalVoicemail.current.takeIf { route.origin == DataOrigin.Real }
    val transcripts = LocalVoicemailTranscripts.current.takeIf { route.origin == DataOrigin.Real }
    val summaries = LocalVoicemailSummaries.current.takeIf { route.origin == DataOrigin.Real }
    val model = viewModel(key = modelKey("message")) {
        MessageViewModel(
            id = (route.destination as? Destination.Message)?.message,
            messages = repositories.messages,
            contacts = repositories.contacts,
            prefs = repositories.personPrefs,
            telecom = telecom,
            actions = systemActions(context, route.origin),
            deletions = deletions,
            capability = capability,
            origin = route.origin,
            players = playerFactory(context, route.origin, sealed),
            voicemail = voicemail,
            transcripts = transcripts,
            summaries = summaries,
        )
    }
    MessageScreen(model, navigator, rememberPageOptions(navigator), modifier)
}
