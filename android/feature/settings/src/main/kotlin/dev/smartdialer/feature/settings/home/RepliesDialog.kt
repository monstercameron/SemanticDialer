package dev.smartdialer.feature.settings.home

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsDialog

/** More replies than this do not fit the choice shown during a call. */
private const val MOST_REPLIES = 6

private val listOfTexts = listSaver<SnapshotStateList<String>, String>(
    save = { it.toList() },
    restore = { saved -> mutableStateListOf<String>().apply { addAll(saved) } },
)

/** Writes the text replies offered when declining a call. */
@Composable
internal fun RepliesDialog(replies: List<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val drafts = rememberSaveable(saver = listOfTexts) { mutableStateListOf<String>().apply { addAll(replies) } }
    SettingsDialog(
        stringResource(R.string.settings_replies_title),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_save_action),
        onConfirm = { onSave(drafts.toList()) },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        drafts.forEachIndexed { index, text ->
            key(index) {
                val number = index + 1
                Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        text,
                        { drafts[index] = it },
                        Modifier.weight(1f),
                        label = { Text(stringResource(R.string.settings_replies_field, number)) },
                    )
                    IconButton(onClick = { drafts.removeAt(index) }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.settings_replies_remove_description, number),
                        )
                    }
                }
            }
        }
        if (drafts.size < MOST_REPLIES) {
            TextButton(onClick = { drafts.add("") }, Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Add, contentDescription = null, Modifier.padding(end = 8.dp))
                Text(stringResource(R.string.settings_replies_add_action))
            }
        }
        Text(stringResource(R.string.settings_replies_hint))
    }
}
