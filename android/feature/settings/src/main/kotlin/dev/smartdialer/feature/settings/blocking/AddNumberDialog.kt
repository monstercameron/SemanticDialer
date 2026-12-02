package dev.smartdialer.feature.settings.blocking

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import dev.smartdialer.feature.settings.R
import dev.smartdialer.feature.settings.common.SettingsDialog
import dev.smartdialer.model.PhoneNumber
import dev.smartdialer.ui.components.autoFocusKeyboard

/** Asks for one number to block. */
@Composable
internal fun AddNumberDialog(blocked: List<PhoneNumber>, onDismiss: () -> Unit, onAdd: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val problem = numberProblem(text, blocked)
    // An empty field is not yet a mistake.
    val error = when (problem) {
        NumberProblem.NotANumber -> stringResource(R.string.settings_blocking_number_invalid)
        NumberProblem.AlreadyBlocked -> stringResource(R.string.settings_blocking_number_repeated)
        NumberProblem.Empty, null -> null
    }
    SettingsDialog(
        stringResource(R.string.settings_blocking_add_number),
        onDismiss = onDismiss,
        confirmLabel = stringResource(R.string.settings_blocking_block_action),
        confirmEnabled = problem == null,
        onConfirm = { onAdd(text) },
        dismissLabel = stringResource(R.string.settings_cancel_action),
    ) {
        OutlinedTextField(
            text,
            { text = it },
            Modifier.fillMaxWidth().autoFocusKeyboard(),
            label = { Text(stringResource(R.string.settings_blocking_number_field)) },
            // Phone numbers read left to right in every language.
            textStyle = TextStyle(textDirection = TextDirection.Ltr),
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            singleLine = true,
        )
    }
}
