package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.SmartDialerTheme
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.feature.calls.CallerPicture
import dev.smartdialer.feature.calls.NoCall
import dev.smartdialer.feature.calls.state.CallActions
import dev.smartdialer.feature.calls.state.CallTitle
import dev.smartdialer.feature.calls.state.CallViewModel
import dev.smartdialer.feature.calls.state.CallerView
import dev.smartdialer.feature.calls.ui.CallAppearance
import dev.smartdialer.feature.calls.ui.CallScreens
import dev.smartdialer.feature.calls.ui.CallSurface
import dev.smartdialer.feature.calls.ui.PortraitBackdrop
import dev.smartdialer.feature.calls.ui.PortraitPauseButton
import dev.smartdialer.feature.calls.ui.matchedTheme
import dev.smartdialer.model.CallId
import dev.smartdialer.model.CallState
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.model.Portrait
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.LocalRepositories
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.flow.flowOf

/** The number the title shows, when it shows one person. */
internal val CallerView.number: PhoneNumber?
    get() = when (val title = title) {
        is CallTitle.Named -> title.number
        is CallTitle.Number -> title.number
        CallTitle.Hidden, CallTitle.Conference -> null
    }

/** Goes back to the call screen if it is underneath, otherwise opens it. */
internal fun Navigator.returnToCall() {
    val under = entries.getOrNull(entries.lastIndex - 1)
    if (under == Page.InCall || under == Page.TwoCalls) back() else open(Page.InCall)
}

/** [actions], and from a ringing page answering also opens the call page, as a phone would. */
private class PreviewActions(private val actions: CallActions, private val onAnswered: (CallId) -> Unit) :
    CallActions by actions {
    override fun answer(call: CallId) {
        actions.answer(call)
        onAnswered(call)
    }
}

/** The sample ringing, in-call, keypad and two-call pages: the real screens, with the extras. */
@Composable
internal fun PreviewCalls(
    page: Page,
    navigator: Navigator,
    preview: PreviewViewModel,
    model: CallViewModel,
    hooks: SampleHooks,
    modifier: Modifier = Modifier,
) {
    val view by model.view.collectAsState()
    val appearance by LocalRepositories.current.settings.appearance.value.collectAsState()
    val front = view.front
    if (front == null) {
        NoCall(modifier)
        return
    }
    val number = front.number
    val info by remember(number) { number?.let(preview.people::incoming) ?: flowOf(null) }.collectAsState(null)
    val ringing = front.state == CallState.Ringing
    val artwork = info?.portrait?.takeIf { ringing && page == Page.IncomingPortrait }
    // A portrait that stays during calls shows faintly behind the call screen.
    val backdrop = info?.portrait?.takeIf { !ringing && page == Page.InCall && it.keepDuringCall }
    val extras = previewExtras(navigator, preview, model, view, info, artwork)
    val ringingPage = page == Page.Incoming || page == Page.IncomingPortrait
    val actions = PreviewActions(model) { call ->
        if (ringingPage) {
            val person = number?.let { preview.support.names.value[it]?.person }
            navigator.open(Destination.DuringCall(Page.InCall, person, call))
        }
    }
    val look = CallAppearance(appearance.answerStyle, appearance.inCallLayout)
    // The shell leaves the portrait page full bleed; without artwork it stays clear of the bars.
    val inset = if (page == Page.IncomingPortrait && artwork == null) Modifier.safeDrawingPadding() else Modifier

    val name = info?.name.orEmpty()
    val behind = previewPicture(backdrop, name) ?: backdrop?.let { CallerPicture(it, name) }
    // Movement behind the call, stopped by the user.
    var still by rememberSaveable(front.id.value) { mutableStateOf(false) }

    PortraitTheme(page, artwork ?: backdrop, dark = artwork != null, hooks) {
        CallSurface(
            modifier,
            color = if (backdrop != null) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent,
        ) {
            Box(Modifier.fillMaxSize()) {
                if (behind != null) PortraitBackdrop(behind, playing = !still, Modifier.matchParentSize())
                CallScreens(
                    view,
                    actions,
                    look,
                    keypad = page == Page.InCallKeypad,
                    onKeypad = { open -> if (open) navigator.open(Page.InCallKeypad) else navigator.returnToCall() },
                    modifier = Modifier.fillMaxSize().then(inset),
                    extras = extras,
                )
                if (behind?.draw != null) {
                    PortraitPauseButton(
                        behind.portrait,
                        playing = !still,
                        onToggle = { still = !still },
                        modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(4.dp),
                    )
                }
            }
        }
    }
}

/**
 * The theme of a page that can show [portrait]: dark over artwork, and in its colors if it asks.
 * The page is wrapped either way, so nothing on it starts over when the portrait arrives.
 */
@Composable
private fun PortraitTheme(
    page: Page,
    portrait: Portrait?,
    dark: Boolean,
    hooks: SampleHooks,
    content: @Composable () -> Unit,
) {
    if (page != Page.InCall && page != Page.IncomingPortrait) {
        content()
        return
    }
    val base = hooks.theme.let { if (dark) it.copy(mode = ThemeMode.Dark) else it }
    val theme = matchedTheme(base, portrait)
    SmartDialerTheme(theme.settings, theme.tint, content)
}
