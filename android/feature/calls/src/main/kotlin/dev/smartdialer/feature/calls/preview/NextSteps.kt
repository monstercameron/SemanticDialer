package dev.smartdialer.feature.calls.preview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.calls.R
import dev.smartdialer.model.CallNotes
import dev.smartdialer.model.NextStep
import dev.smartdialer.model.StepId
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate

@Composable
internal fun NextSteps(notes: CallNotes, onAdd: (String) -> Unit, onDone: (StepId, Boolean) -> Unit) {
    var calendar by rememberSaveable(notes.id.value) { mutableStateOf("") }
    val left = notes.nextSteps.count { !it.done }
    val title = if (left == 0) {
        stringResource(R.string.calls_after_steps_done)
    } else {
        pluralStringResource(R.plurals.calls_after_steps_left, left, left)
    }
    SegmentedGroup(title = title) {
        notes.nextSteps.forEach { step ->
            Step(step, onDone = { onDone(step.id, it) }, onCalendar = { calendar = step.text })
        }
        AddStep(notes.id.value, onAdd)
    }
    if (calendar.isNotEmpty()) {
        Text(
            stringResource(R.string.calls_after_calendar_note, isolate(calendar)),
            Modifier.fillMaxWidth().padding(bottom = 16.dp).announceChanges(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Step(step: NextStep, onDone: (Boolean) -> Unit, onCalendar: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconToggleButton(
            checked = step.done,
            onCheckedChange = onDone,
            modifier = Modifier.semantics { role = Role.Checkbox },
        ) {
            Icon(
                if (step.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = step.text,
            )
        }
        Text(
            step.text,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge,
            color = with(MaterialTheme.colorScheme) { if (step.done) onSurfaceVariant else onSurface },
            textDecoration = if (step.done) TextDecoration.LineThrough else null,
        )
        val description = stringResource(R.string.calls_after_calendar_description, isolate(step.text))
        IconButton(onCalendar) { Icon(Icons.Rounded.Event, contentDescription = description) }
    }
}

@Composable
private fun AddStep(key: String, onAdd: (String) -> Unit) {
    var draft by rememberSaveable(key) { mutableStateOf("") }
    val add = {
        if (draft.isNotBlank()) {
            onAdd(draft)
            draft = ""
        }
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        val label = stringResource(R.string.calls_after_add_step)
        TextField(
            draft,
            { draft = it },
            Modifier.weight(1f).semantics { contentDescription = label },
            placeholder = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { add() }),
            colors = quietFieldColors(),
        )
        if (draft.isNotBlank()) {
            val action = stringResource(R.string.calls_after_add_step_action)
            FilledIconButton(onClick = add) { Icon(Icons.Rounded.Check, contentDescription = action) }
        }
    }
}

@Composable
internal fun NoteArea(value: String, onValueChange: (String) -> Unit) {
    val label = stringResource(R.string.calls_after_your_notes)
    TextField(
        value,
        onValueChange,
        Modifier.fillMaxWidth().semantics { contentDescription = label },
        placeholder = { Text(stringResource(R.string.calls_after_notes_hint)) },
        minLines = 3,
        shape = RoundedCornerShape(16.dp),
        colors = quietFieldColors(),
    )
}

/** A field that sits on a list background, without its own fill or underline. */
@Composable
private fun quietFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
    focusedIndicatorColor = Color.Transparent,
    unfocusedIndicatorColor = Color.Transparent,
)
