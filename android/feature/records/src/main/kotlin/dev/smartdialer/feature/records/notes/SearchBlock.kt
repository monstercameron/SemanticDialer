package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Notice
import dev.smartdialer.feature.records.common.StatusLine
import dev.smartdialer.feature.records.common.noticeText
import dev.smartdialer.ui.components.SearchField

/** Longer copied text than this is not shown for selecting by hand: a field cannot hold it well. */
private const val SELECTABLE_LIMIT = 100_000

/** A filled text field without an underline. */
@Composable
internal fun NotesField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    readOnly: Boolean = false,
    container: Color = MaterialTheme.colorScheme.surfaceBright,
    onDone: (() -> Unit)? = null,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        readOnly = readOnly,
        placeholder = { Text(placeholder) },
        singleLine = singleLine,
        minLines = minLines,
        shape = RoundedCornerShape(if (singleLine) 28.dp else 16.dp),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (onDone != null) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = onDone?.let { done -> { done() } }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** Search in this call, how many places match, and what happened after copying or sharing. */
@Composable
internal fun SearchBlock(page: NotesPage, inTranscript: Int) {
    val view = page.view
    SearchField(
        view.query,
        { view.query = it },
        stringResource(R.string.records_notes_search),
        Modifier.fillMaxWidth(),
    )
    val find = view.find
    if (find.isNotEmpty()) {
        val inNotes = remember(page.shown.notes, find) { matchesInNotes(page.shown, find) }
        StatusLine(
            stringResource(
                R.string.records_meta_pair,
                pluralStringResource(R.plurals.records_notes_found_transcript, inTranscript, inTranscript),
                pluralStringResource(R.plurals.records_notes_found_notes, inNotes, inNotes),
            ),
        )
    }
    CopyResult(page)
    // The calendar's notice shows beside the next steps instead.
    val notice by page.model.notice.collectAsStateWithLifecycle()
    notice?.takeUnless { it.isAboutCalendar() }?.let { StatusLine(noticeText(it)) }
}

internal fun Notice.isAboutCalendar() = this is Notice.CalendarPreview || this == Notice.NoCalendarApp

@Composable
private fun CopyResult(page: NotesPage) {
    val status by page.model.copyStatus.collectAsStateWithLifecycle()
    when (val copy = status) {
        null -> Unit

        CopyStatus.Copied -> StatusLine(stringResource(R.string.records_notes_copied))

        is CopyStatus.Blocked -> if (copy.text.length > SELECTABLE_LIMIT) {
            StatusLine(stringResource(R.string.records_notes_copy_too_long))
        } else {
            StatusLine(stringResource(R.string.records_notes_copy_blocked))
            NotesField(
                copy.text,
                {},
                placeholder = stringResource(R.string.records_notes_export_field),
                modifier = Modifier.fillMaxWidth().heightIn(max = 160.dp),
                singleLine = false,
                readOnly = true,
            )
        }
    }
}
