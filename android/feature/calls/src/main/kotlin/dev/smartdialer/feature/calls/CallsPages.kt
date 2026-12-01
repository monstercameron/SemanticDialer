package dev.smartdialer.feature.calls

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Draws every page whose area is Calls. */
@Composable
fun CallsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Incoming -> IncomingPage(navigator, modifier)
        Page.IncomingPortrait -> IncomingPortraitPage(navigator, modifier)
        Page.Screening -> ScreeningPage(navigator, modifier)
        Page.InCall -> InCallPage(navigator, modifier)
        Page.InCallKeypad -> InCallKeypadPage(navigator, modifier)
        Page.LiveTranscript -> LiveTranscriptPage(navigator, modifier)
        Page.TwoCalls -> TwoCallsPage(navigator, modifier)
        Page.AfterCall -> AfterCallPage(navigator, modifier)
        else -> error("${page.name} is not a call page")
    }
}
