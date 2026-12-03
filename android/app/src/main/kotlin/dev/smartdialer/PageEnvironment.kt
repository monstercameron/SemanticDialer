package dev.smartdialer

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.smartdialer.aftercall.CallWorkNotice
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.feature.calls.CallPreviewSupport
import dev.smartdialer.feature.calls.LocalCallPreviewSupport
import dev.smartdialer.feature.calls.LocalLiveCallSupport
import dev.smartdialer.feature.everyday.LocalSpamCheck
import dev.smartdialer.feature.everyday.SpamCheck
import dev.smartdialer.feature.portraits.LocalContactPictureSync
import dev.smartdialer.feature.portraits.LocalPortraitMedia
import dev.smartdialer.feature.records.LocalCallWork
import dev.smartdialer.feature.records.LocalSealedAudio
import dev.smartdialer.feature.records.LocalSummaryLabels
import dev.smartdialer.feature.records.LocalVoicemail
import dev.smartdialer.feature.records.LocalVoicemailSummaries
import dev.smartdialer.feature.records.LocalVoicemailTranscripts
import dev.smartdialer.feature.settings.home.LocalHearingPhone
import dev.smartdialer.feature.settings.setup.LocalSetupExtras
import dev.smartdialer.model.CallId
import dev.smartdialer.ui.components.LocalAvatarPictures
import dev.smartdialer.ui.nav.Area
import dev.smartdialer.ui.nav.LocalIds
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.LocalRoute
import dev.smartdialer.ui.nav.LocalTelecom
import dev.smartdialer.ui.nav.Route

/** What a call's notes say about the work on its recordings. */
private fun callWork(graph: AppGraph): @Composable (CallId) -> Unit = { call -> CallWorkNotice(graph.recording, call) }

/** Gives one page its route and the data and phone of the route's origin, never of both. */
@Composable
internal fun PageEnvironment(graph: AppGraph, route: Route, content: @Composable () -> Unit) {
    // Only the pages of real calls look anything up about callers.
    val calls = if (route.origin == DataOrigin.Real && route.page.area == Area.Calls) {
        viewModel(key = "app/calls") { graph.callScreenModel() }.support
    } else {
        null
    }
    // Only real recordings are encrypted or have work waiting.
    val real = route.origin == DataOrigin.Real && route.page.area == Area.Records
    val sealed = if (real) remember(graph) { graph.sealedAudio() } else null
    val work = if (real) remember(graph) { callWork(graph) } else null
    val voicemail = if (real) graph.voicemail else null
    val voicemailText = if (real) graph.voicemailText else null
    // What the app adds to Setup acts on the real phone, so a sample preview does not get it.
    val setupExtras = LocalSetupExtras.current.takeIf { route.origin == DataOrigin.Real }
    // Likewise the TTY and real-time text rows of Settings.
    val hearing = LocalHearingPhone.current.takeIf { route.origin == DataOrigin.Real }
    // Only the call pages preview anything.
    val preview = if (route.page.area == Area.Calls) {
        val appearance by graph.repositories(route.origin).settings.appearance.value.collectAsState()
        remember(graph, route.origin, appearance) { graph.callPreview(route.origin, appearance.theme()) }
    } else {
        remember { CallPreviewSupport() }
    }
    CompositionLocalProvider(
        LocalCallPreviewSupport provides preview,
        LocalAvatarPictures provides graph.avatarPictures(route.origin),
        LocalHearingPhone provides hearing,
        LocalVoicemail provides voicemail,
        LocalVoicemailTranscripts provides voicemailText,
        LocalVoicemailSummaries provides (if (real) graph.recording.voicemailSummaries else null),
        LocalSummaryLabels provides (if (real) graph.recording.summaryLabels else null),
        LocalSetupExtras provides setupExtras,
        LocalSealedAudio provides sealed,
        LocalCallWork provides work,
        LocalRoute provides route,
        LocalRepositories provides graph.repositories(route.origin),
        LocalTelecom provides graph.telecom(route.origin),
        LocalIds provides graph.ids(route.origin),
        LocalPortraitMedia provides graph.portraitMedia(route.origin),
        LocalContactPictureSync provides (if (route.origin == DataOrigin.Real) graph.contactPictures else null),
        LocalLiveCallSupport provides calls,
        LocalSpamCheck provides if (route.origin == DataOrigin.Real) graph.spamCheck else SpamCheck.None,
        content = content,
    )
}
