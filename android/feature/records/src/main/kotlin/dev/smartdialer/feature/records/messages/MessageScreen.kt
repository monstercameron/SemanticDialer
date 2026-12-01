package dev.smartdialer.feature.records.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.OnPageHidden
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import java.time.Duration

/** How long a deletion can be undone, before the system's accessibility settings lengthen it. */
private const val UNDO_MILLIS = 10_000L

@Composable
internal fun MessageScreen(
    viewModel: MessageViewModel,
    navigator: Navigator,
    options: PageOptions,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()
    val inFront = navigator.current == Page.Message
    LaunchedEffect(viewModel, inFront) { viewModel.setFront(inFront) }
    OnPageHidden(viewModel, viewModel::hidden)
    val shown = state.load.valueOrNull
    val accessibility = LocalAccessibilityManager.current

    Column(modifier.fillMaxSize()) {
        DialerTopBar(
            stringResource(R.string.records_message_title),
            onBack = if (navigator.canGoBack) navigator::back else null,
        ) {
            if (shown is Shown.One) {
                IconButton(
                    onClick = {
                        // People who read or act slowly can ask the system for more time.
                        val wait = accessibility?.calculateRecommendedTimeoutMillis(
                            UNDO_MILLIS,
                            containsText = true,
                            containsControls = true,
                        ) ?: UNDO_MILLIS
                        if (viewModel.delete(Duration.ofMillis(wait))) navigator.back()
                    },
                ) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = stringResource(R.string.records_message_delete_description),
                    )
                }
            }
        }
        ReadableList(Modifier.weight(1f)) {
            item(key = "sample") { SampleLabel(options) }
            if (state.capability != CapabilityState.Available) {
                item(key = "capability") {
                    FeatureNotice(FeatureId.TakeMessage, state.capability, Page.Message, navigator, options)
                }
            }
            when (val load = state.load) {
                Load.Loading -> item(key = "loading") { LoadingRow() }

                Load.Failed -> item(key = "failed") { FailedRow(viewModel::retry) }

                is Load.Ready -> when (val value = load.value) {
                    is Shown.One -> item(key = "message-" + value.item.message.id.value) {
                        MessageDetail(value, viewModel, notice, navigator)
                    }

                    // A feature that is switched off has no messages to speak of.
                    Shown.Empty -> if (state.capability != CapabilityState.NotEnabled) {
                        item(key = "empty") { EmptyMessage(R.string.records_messages_empty) }
                    }

                    Shown.Gone -> item(key = "gone") { EmptyMessage(R.string.records_message_gone) }
                }
            }
        }
    }
}

@Composable
private fun EmptyMessage(text: Int) {
    SegmentedGroup { ListRow(stringResource(text), icon = Icons.Rounded.Inbox) }
}
