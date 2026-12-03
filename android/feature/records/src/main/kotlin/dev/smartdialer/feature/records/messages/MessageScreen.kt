package dev.smartdialer.feature.records.messages

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.feature.records.LocalSealedAudio
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.FailedRow
import dev.smartdialer.feature.records.common.FeatureNotice
import dev.smartdialer.feature.records.common.Load
import dev.smartdialer.feature.records.common.LoadingRow
import dev.smartdialer.feature.records.common.OnPageHidden
import dev.smartdialer.feature.records.common.PageOptions
import dev.smartdialer.feature.records.common.PrivateCopies
import dev.smartdialer.feature.records.common.ReadableList
import dev.smartdialer.feature.records.common.SampleLabel
import dev.smartdialer.feature.records.common.label
import dev.smartdialer.feature.records.common.saveAudioToDownloads
import dev.smartdialer.feature.records.common.valueOrNull
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.rememberPhoneNumberFormat
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.launch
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
    val context = LocalContext.current
    val sealed = LocalSealedAudio.current
    val scope = rememberCoroutineScope()
    val numbers = rememberPhoneNumberFormat()
    var saving by rememberSaveable { mutableStateOf(false) }

    // The voicemail whose deletion is being asked about.
    var asked by rememberSaveable { mutableStateOf<String?>(null) }
    val voicemail = (shown as? Shown.One)?.takeIf { it.voicemail }?.item?.message?.id
    if (voicemail != null && asked == voicemail.value) {
        ConfirmVoicemailDelete(
            onConfirm = {
                asked = null
                viewModel.deleteVoicemail(voicemail) { navigator.back() }
            },
            onDismiss = { asked = null },
        )
    }

    // A transcript copied by hand is marked private on the clipboard.
    PrivateCopies {
        Column(modifier.fillMaxSize()) {
            DialerTopBar(
                stringResource(R.string.records_message_title),
                onBack = if (navigator.canGoBack) navigator::back else null,
            ) {
                if (shown is Shown.One) {
                    if (shown.hasAudio) {
                        val savedText = stringResource(R.string.records_saved_to_downloads)
                        val failedText = stringResource(R.string.records_save_to_downloads_failed)
                        val senderLabel = shown.item.who.label(numbers)
                        IconButton(
                            onClick = {
                                if (saving) return@IconButton
                                saving = true
                                scope.launch {
                                    try {
                                        val audio = viewModel.resolveAudio(shown.item.message)
                                        val saved = audio?.let {
                                            saveAudioToDownloads(
                                                context = context,
                                                audio = it,
                                                sealed = sealed,
                                                baseName = "voicemail_$senderLabel",
                                                timestamp = shown.item.message.receivedAt,
                                            )
                                        }
                                        Toast.makeText(
                                            context,
                                            if (saved != null) savedText else failedText,
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    } finally {
                                        saving = false
                                    }
                                }
                            },
                            enabled = !saving,
                        ) {
                            Icon(
                                Icons.Rounded.Download,
                                contentDescription = stringResource(R.string.records_save_to_downloads_description),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (shown.voicemail) {
                                asked = shown.item.message.id.value
                                return@IconButton
                            }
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
}

/** Voicemail cannot be brought back, so it is asked about first. */
@Composable
private fun ConfirmVoicemailDelete(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.records_voicemail_delete_title)) },
        text = { Text(stringResource(R.string.records_voicemail_delete_text)) },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(stringResource(R.string.records_message_delete_description)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.records_voicemail_delete_keep)) }
        },
    )
}

@Composable
private fun EmptyMessage(text: Int) {
    SegmentedGroup { ListRow(stringResource(text), icon = Icons.Rounded.Inbox) }
}
