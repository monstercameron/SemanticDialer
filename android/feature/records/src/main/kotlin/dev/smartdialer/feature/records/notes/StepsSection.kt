package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.Found
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.model.NextStep
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.a11y.coveredByRow

/** The things to do after the call, each to tick, edit or put in the calendar. */
@Composable
internal fun NextStepsSection(page: NotesPage) {
    val steps = page.shown.notes.nextSteps
    val left = steps.count { !it.done }
    // One more row for adding a step.
    val count = steps.size + 1
    Column(sectionSpacing) {
        SectionTitle(
            if (left > 0) {
                pluralStringResource(R.plurals.records_steps_title_left, left, left)
            } else {
                stringResource(R.string.records_steps_title_done)
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            steps.forEachIndexed { index, step ->
                StepSurface(segmentShape(index, count), start = 4) { StepRow(page, step, index) }
            }
            StepSurface(segmentShape(count - 1, count), start = 16) { AddStepRow(page) }
        }
        val notice by page.model.notice.collectAsStateWithLifecycle()
        notice?.takeIf { it.isAboutCalendar() }?.let {
            Footnote(noticeText(it), Modifier.announceChanges())
        }
    }
}

@Composable
private fun StepSurface(shape: Shape, start: Int, content: @Composable RowScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceBright) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(start = start.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

@Composable
private fun RowScope.StepRow(page: NotesPage, step: NextStep, index: Int) {
    val colors = MaterialTheme.colorScheme
    val text = page.editor.text(Field.Step(page.call, step.id), step.text)
    val name = text.ifBlank { stringResource(R.string.records_steps_placeholder, index + 1) }
    Box(
        Modifier
            .size(48.dp)
            .toggleable(
                value = step.done,
                role = Role.Checkbox,
                onValueChange = { page.editor.setStepDone(page.call, step.id, it) },
            )
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (step.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (step.done) colors.primary else colors.onSurfaceVariant,
        )
    }
    if (page.view.editing) {
        NotesField(
            text,
            { page.editor.setStepText(page.call, step.id, it) },
            placeholder = stringResource(R.string.records_steps_placeholder, index + 1),
            modifier = Modifier.weight(1f),
            singleLine = false,
            container = colors.surfaceContainerHigh,
        )
        IconButton(onClick = { page.editor.removeStep(page.call, step) }) {
            Icon(
                Icons.Rounded.Close,
                contentDescription = stringResource(R.string.records_steps_remove_description, name),
            )
        }
    } else {
        val style = MaterialTheme.typography.bodyLarge
        Found(
            text,
            page.view.find,
            // The checkbox already says the words.
            Modifier.weight(1f).coveredByRow(),
            style = if (step.done) style.copy(textDecoration = TextDecoration.LineThrough) else style,
            color = if (step.done) colors.onSurfaceVariant else colors.onSurface,
        )
        val description = stringResource(R.string.records_steps_calendar_note, page.name)
        IconButton(onClick = { page.model.addToCalendar(text, description) }) {
            Icon(
                Icons.Rounded.Event,
                contentDescription = stringResource(R.string.records_steps_calendar_description, name),
            )
        }
    }
}

@Composable
private fun RowScope.AddStepRow(page: NotesPage) {
    val view = page.view
    val add = {
        page.editor.addStep(page.call, view.stepDraft)
        view.stepDraft = ""
    }
    Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    NotesField(
        view.stepDraft,
        { view.stepDraft = it },
        placeholder = stringResource(R.string.records_steps_add_placeholder),
        modifier = Modifier.weight(1f),
        container = Color.Transparent,
        onDone = add,
    )
    if (view.stepDraft.isNotBlank()) {
        FilledIconButton(onClick = add, Modifier.size(48.dp)) {
            Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.records_steps_add_description))
        }
    }
}
