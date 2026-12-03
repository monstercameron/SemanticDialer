package dev.smartdialer.feature.everyday

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.AvatarSubject
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/**
 * A scrolling single column. It stays 600dp wide and centered on wide panes. Items bring their own
 * space below them, as SegmentedGroup does.
 */
@Composable
internal fun PageColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val side = if (maxWidth >= 640.dp) (maxWidth - 600.dp) / 2 else 16.dp
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = state,
            contentPadding = PaddingValues(start = side, top = 4.dp, end = side, bottom = 4.dp),
            content = content,
        )
    }
}

/** A top bar above a [PageColumn]. */
@Composable
internal fun TopBarPage(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    actions: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    // A side rail already leads home, so a page opened from Home needs no back arrow beside it.
    val entries = navigator.entries
    val fromHome = entries.getOrNull(entries.lastIndex - 1) == Page.Home
    val showBack = navigator.canGoBack && !(LocalPaneInfo.current.hasRail && fromHome)
    Column(modifier.fillMaxSize()) {
        DialerTopBar(
            title = title,
            onBack = if (showBack) ({ navigator.back() }) else null,
            large = large,
            actions = { actions() },
        )
        PageColumn(Modifier.weight(1f), content = content)
    }
}

/** Says what pressing something does, for a screen reader, keeping the action it has. */
internal fun Modifier.clickLabel(label: String): Modifier = semantics { onClick(label, null) }

/** The small colored heading above a part of a page. */
@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    // The same heading that SegmentedGroup draws.
    Text(
        text,
        modifier.padding(start = 8.dp, top = 4.dp, end = 8.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
    )
}

/**
 * The large picture and name at the top of a page about one person. [name] is what is shown;
 * [avatarName] is the name or unformatted number the picture is made from.
 */
@Composable
internal fun Hero(
    name: String,
    avatarName: String,
    avatarSize: Dp,
    modifier: Modifier = Modifier,
    detail: String? = null,
    spam: Boolean = false,
    avatarSubject: AvatarSubject? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(avatarName, size = avatarSize, shaped = true, spam = spam, subject = avatarSubject)
        Text(
            name,
            Modifier.padding(top = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
        )
        if (detail != null) {
            Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
