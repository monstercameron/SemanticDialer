package dev.smartdialer.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.nav.Navigator

private val PageWidth = 632.dp

/** Space under a block that is not a segmented group (groups bring their own). */
internal val BlockGap = 16.dp

/** Top bar and one scrolling column, kept readable on wide panes. */
@Composable
internal fun SettingsScaffold(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    large: Boolean = false,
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
                Modifier.widthIn(
                    max = PageWidth,
                ).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                content = content,
            )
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
internal fun Footnote(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(bottom = BlockGap),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

@Composable
internal fun Chevron() {
    Icon(Icons.Rounded.ChevronRight, contentDescription = null)
}

/** A dialog whose content scrolls, so every control stays reachable on short screens. */
@Composable
internal fun SettingsDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmLabel: String = "Done",
    onConfirm: () -> Unit = onDismiss,
    dismissLabel: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), content = content) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = dismissLabel?.let { label -> { TextButton(onClick = onDismiss) { Text(label) } } },
    )
}

/** Radio rows for picking exactly one option inside a dialog. */
@Composable
internal fun <T> RadioOptions(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.selectableGroup()) {
        options.forEach { (value, label) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .selectable(selected = value == selected, role = Role.RadioButton, onClick = { onSelect(value) }),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Box(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}
