package dev.smartdialer.feature.portraits

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** Widest a single column page grows before it is centred: 600dp of content plus 16dp gutters. */
internal val PageWidth = 632.dp

/** Pages lower than this are short, such as a phone on its side. */
internal val ShortPage = 480.dp

/** Draws every page whose area is Portraits. */
@Composable
fun PortraitsPage(page: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    when (page) {
        Page.Portraits -> PortraitGallery(navigator, modifier)
        Page.PortraitEditor -> PortraitEditor(navigator, modifier)
        else -> Unit
    }
}
