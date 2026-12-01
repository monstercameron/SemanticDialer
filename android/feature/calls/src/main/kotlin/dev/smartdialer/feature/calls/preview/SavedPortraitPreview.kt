// "Preview call" on the user's own portraits: the ringing screen as it would be, with their real
// picture, GIF or video, and their ringing when they ask to hear it. There is no call.

package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.LocalCallPreviewSupport
import dev.smartdialer.feature.calls.NoCall
import dev.smartdialer.feature.calls.R
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.state.CallsView
import dev.smartdialer.feature.calls.ui.CallExtras
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.IncomingScreen
import dev.smartdialer.feature.calls.ui.PortraitThemed
import dev.smartdialer.feature.calls.ui.portraitTheme
import dev.smartdialer.model.AudioRouteId
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PersonId
import dev.smartdialer.model.SimId
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val PREVIEW_CALL = CallId("calls/preview")

/** What was found about the person previewed; a null [info] means that there is nobody to show. */
private class Found(val info: IncomingInfo?)

/** Every control of a previewed call leaves the preview: there is nothing to act on. */
private class LeavingActions(private val leave: () -> Unit) : CallActions {
    override fun answer(call: CallId) = leave()

    override fun decline(call: CallId) = leave()

    override fun replyWithText(call: CallId, message: String): Boolean {
        leave()
        return true
    }

    override fun end(call: CallId) = leave()

    override fun toggleMute() = Unit

    override fun toggleSpeaker() = Unit

    override fun toggleHold(call: CallId) = Unit

    override fun swap(call: CallId) = Unit

    override fun merge(call: CallId) = Unit

    override fun separate(member: CallId) = Unit

    override fun sendTone(call: CallId, key: Char) = Unit

    override fun setRoute(route: AudioRouteId) = Unit

    override fun chooseSim(call: CallId, sim: SimId) = Unit

    override fun continuePostDial(call: CallId, proceed: Boolean) = Unit

    override fun toggleRecording(call: CallId) = Unit
}

/** The ringing screen of a call from [person], of whose data the page is. */
@Composable
internal fun SavedPortraitPreview(navigator: Navigator, person: PersonId, modifier: Modifier = Modifier) {
    val repositories = LocalRepositories.current
    val about = remember(repositories, person) {
        PreviewPeople(repositories).callFrom(person)
            .map { Found(it) }
            .catch { emit(Found(null)) }
    }
    val found by about.collectAsState(null)
    val appearance by repositories.settings.appearance.value.collectAsState()
    val theme = LocalCallPreviewSupport.current.theme
    val shown = found
    val info = shown?.info
    val portrait = info?.portrait
    if (shown == null) {
        CallSurface(modifier) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingShape() }
        }
        return
    }
    if (info == null || portrait == null) {
        NoCall(modifier)
        return
    }
    val number = info.number
    val call = CallerView(
        PREVIEW_CALL,
        CallTitle.Named(info.name ?: number?.raw.orEmpty(), number),
        CallState.Ringing,
    )
    val view = CallsView(front = call)
    val leave: () -> Unit = { navigator.back() }
    PortraitThemed(portraitTheme(theme, portrait)) {
        val extras = CallExtras(
            onScreen = leave,
            onTakeMessage = leave,
            onReply = leave,
            incoming = incomingExtras(view, info, portrait) { ring ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    PreviewNote()
                    RingPreview(ring, person, number)
                }
            },
        )
        IncomingScreen(view, call, LeavingActions(leave), appearance.answerStyle, extras, modifier)
    }
}

/** Says that this is not a call, readable over any picture. */
@Composable
private fun PreviewNote() {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceBright,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Text(
            stringResource(R.string.calls_preview_note),
            Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
