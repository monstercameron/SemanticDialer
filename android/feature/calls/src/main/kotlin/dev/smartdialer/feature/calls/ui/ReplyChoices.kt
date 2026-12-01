package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.format.isolate

/**
 * The texts a ringing call can be declined with, over the call screen. It is part of that screen,
 * not a window of its own, so that it also shows over the lock screen. A press on one declines the
 * call and sends it; anywhere else goes back to the ringing call.
 */
@Composable
internal fun ReplyChoices(
    replies: List<String>,
    onSend: (String) -> Unit,
    onCancel: () -> Unit,
    /** Keeps the choices clear of the system bars, while the shade behind them covers everything. */
    modifier: Modifier = Modifier,
) {
    val cancel = stringResource(R.string.calls_reply_cancel)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
                .clickable(onClickLabel = cancel, onClick = onCancel),
        )
        Box(Modifier.fillMaxSize().then(modifier), contentAlignment = Alignment.BottomCenter) {
            Surface(
                Modifier.padding(12.dp).widthIn(max = 480.dp).fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.calls_reply_title),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    replies.forEach { reply ->
                        ActionButton(
                            isolate(reply),
                            // The words as written, without the marks added to show them.
                            { onSend(reply) },
                            Modifier.fillMaxWidth(),
                            size = ActionSize.Small,
                        )
                    }
                    TextButton(onCancel) { Text(cancel) }
                }
            }
        }
    }
}
