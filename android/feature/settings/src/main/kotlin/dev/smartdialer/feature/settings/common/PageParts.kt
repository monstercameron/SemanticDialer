package dev.smartdialer.feature.settings.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.BannerKind
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.nav.Navigator

private val PageWidth = 632.dp

/** Space under a block that is not a segmented group (groups bring their own). */
internal val BlockGap = 16.dp

/**
 * Top bar and one scrolling column, kept readable on wide panes. With a [gate], a feature that is
 * not enabled replaces the content with its notice, and a paused one shows the notice above it.
 * [saveFailed] says that a change could not be kept.
 */
@Composable
internal fun SettingsScaffold(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    gate: Gate? = null,
    saveFailed: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        DialerTopBar(
            title,
            onBack = if (navigator.canGoBack) ({ navigator.back() }) else null,
            large = large,
        )
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier
                    .widthIn(max = PageWidth)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            ) {
                if (saveFailed) {
                    Banner(
                        stringResource(R.string.settings_save_failed),
                        Icons.Rounded.ErrorOutline,
                        Modifier.padding(bottom = BlockGap).announceChanges(),
                        kind = BannerKind.Warning,
                    )
                }
                Gated(gate, navigator) { content() }
            }
        }
    }
}

/** A heading for a control that is not inside a segmented group. */
@Composable
internal fun Label(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(start = 8.dp, top = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
    )
}

/** A label with its control, closer together than separate blocks. */
@Composable
internal fun Labeled(text: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = BlockGap), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(text)
        content()
    }
}

@Composable
internal fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(bottom = BlockGap),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** Marks a row that opens something. It points the other way in right-to-left languages. */
@Composable
internal fun Chevron() {
    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
}
