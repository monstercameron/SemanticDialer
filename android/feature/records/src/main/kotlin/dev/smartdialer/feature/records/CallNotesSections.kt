package dev.smartdialer.feature.records

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.NextStep
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

internal fun LazyListScope.notesItems(call: CallRecord, ui: CallNotesState, navigator: Navigator) {
    item(key = "person") { PersonSection(call, navigator) }
    item(key = "summary") { SummarySection(call, ui) }
    item(key = "steps") { NextStepsSection(call, ui) }
    item(key = "note") { YourNotesSection(call, ui) }
    item(key = "where") { WhereAndConsentSection(call, ui) }
    if (ui.editing && call.edited) item(key = "restore-notes") { RestoreButton(call) }
}

internal fun LazyListScope.transcriptItems(
    call: CallRecord,
    ui: CallNotesState,
    matching: List<Int>,
    current: () -> Int,
) {
    item(key = "transcript-title") { SectionTitle(if (call.edited) "Transcript · edited" else "Transcript") }
    itemsIndexed(matching, key = { _, line -> "line-$line" }) { position, line ->
        // Only the two lines that change need to redraw as playback moves on.
        val now by remember(line, current) { derivedStateOf { current() == line } }
        TranscriptRow(call, ui, line, now, position, matching.size)
    }
    if (ui.find.isNotEmpty() && matching.isEmpty()) {
        item(key = "no-match") { Footnote("Nothing in the transcript matches.") }
    }
    if (ui.editing && call.edited) item(key = "restore-transcript") { RestoreButton(call) }
}

private val sectionSpacing = Modifier.fillMaxWidth().padding(bottom = 16.dp)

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

@Composable
private fun PersonSection(call: CallRecord, navigator: Navigator) {
    val state = LocalAppState.current
    SegmentedGroup {
        ListRow(
            call.name,
            supporting = "${call.whenText} · ${clock(call.seconds)} · both sides",
            leading = { Avatar(call.name) },
            onClick = {
                state.person = call.name
                navigator.open(Page.Contact)
            },
        )
    }
}

@Composable
private fun SummarySection(call: CallRecord, ui: CallNotesState) {
    val colors = MaterialTheme.colorScheme
    Column(sectionSpacing) {
        SectionTitle("Summary")
        if (call.summary.isNotEmpty()) {
            Surface(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceBright,
            ) {
                Column(
                    Modifier.padding(horizontal = if (ui.editing) 8.dp else 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    call.summary.forEachIndexed { i, point ->
                        if (ui.editing) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                NotesField(
                                    point,
                                    { call.summary[i] = it },
                                    placeholder = "Summary point ${i + 1}",
                                    modifier = Modifier.weight(1f),
                                    singleLine = false,
                                    container = colors.surfaceContainerHigh,
                                )
                                IconButton(onClick = { call.summary.removeAt(i) }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove point ${i + 1}")
                                }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("•", color = colors.primary, style = MaterialTheme.typography.bodyLarge)
                                Found(point, ui.find, Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        if (ui.editing) {
            AssistChip(
                onClick = { call.summary.add("") },
                label = { Text("Add point") },
                leadingIcon = {
                    Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize))
                },
            )
        }
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Rounded.AutoAwesome,
                contentDescription = null,
                Modifier.size(16.dp),
                tint = colors.onSurfaceVariant,
            )
            Text(
                "Sample summary. Check it against the transcript.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun NextStepsSection(call: CallRecord, ui: CallNotesState) {
    val colors = MaterialTheme.colorScheme
    val left = call.steps.count { !it.done }
    val count = call.steps.size + 1
    val add = {
        if (ui.stepDraft.isNotBlank()) {
            call.steps.add(NextStep(ui.stepDraft.trim()))
            ui.stepDraft = ""
        }
    }
    Column(sectionSpacing) {
        SectionTitle("Next steps · " + if (left > 0) "$left to do" else "all done")
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            call.steps.forEachIndexed { i, step ->
                Surface(Modifier.fillMaxWidth(), shape = segmentShape(i, count), color = colors.surfaceBright) {
                    Row(
                        Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .toggleable(
                                    value = step.done,
                                    role = Role.Checkbox,
                                    onValueChange = { call.steps[i] = step.copy(done = it) },
                                )
                                .semantics { contentDescription = step.text },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                if (step.done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (step.done) colors.primary else colors.onSurfaceVariant,
                            )
                        }
                        if (ui.editing) {
                            NotesField(
                                step.text,
                                { call.steps[i] = step.copy(text = it) },
                                placeholder = "Next step ${i + 1}",
                                modifier = Modifier.weight(1f),
                                singleLine = false,
                                container = colors.surfaceContainerHigh,
                            )
                            IconButton(onClick = { call.steps.removeAt(i) }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Remove step")
                            }
                        } else {
                            Found(
                                step.text,
                                ui.find,
                                Modifier.weight(1f),
                                style = if (step.done) {
                                    MaterialTheme.typography.bodyLarge.copy(textDecoration = TextDecoration.LineThrough)
                                } else {
                                    MaterialTheme.typography.bodyLarge
                                },
                                color = if (step.done) colors.onSurfaceVariant else colors.onSurface,
                            )
                            IconButton(onClick = { ui.calendar = step.text }) {
                                Icon(Icons.Rounded.Event, contentDescription = "Add to calendar")
                            }
                        }
                    }
                }
            }
            Surface(Modifier.fillMaxWidth(), shape = segmentShape(count - 1, count), color = colors.surfaceBright) {
                Row(
                    Modifier.heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = colors.onSurfaceVariant)
                    NotesField(
                        ui.stepDraft,
                        { ui.stepDraft = it },
                        placeholder = "Add a next step",
                        modifier = Modifier.weight(1f),
                        container = Color.Transparent,
                        onDone = add,
                    )
                    if (ui.stepDraft.isNotBlank()) {
                        FilledIconButton(onClick = add, Modifier.size(48.dp)) {
                            Icon(Icons.Rounded.Check, contentDescription = "Add step")
                        }
                    }
                }
            }
        }
        if (ui.calendar.isNotEmpty()) {
            Footnote(
                "On the phone, “${ui.calendar}” would open in your calendar.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** Typed notes, then notes pinned to a time and highlighted lines. */
@Composable
private fun YourNotesSection(call: CallRecord, ui: CallNotesState) {
    val colors = MaterialTheme.colorScheme
    Column(sectionSpacing) {
        SectionTitle("Your notes")
        NotesField(
            call.note,
            { call.note = it },
            placeholder = "Your notes. Saved as you type.",
            modifier = Modifier.fillMaxWidth(),
            singleLine = false,
            minLines = 3,
        )
        val count = call.timedNotes.size + call.highlights.size
        if (count > 0) {
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                call.timedNotes.forEachIndexed { i, note ->
                    Moment(
                        time = clock(note.atSeconds),
                        index = i,
                        count = count,
                        onClick = { ui.playFrom(note.atSeconds) },
                        text = { Found(note.text, ui.find) },
                    ) {
                        IconButton(onClick = { call.timedNotes.removeAt(i) }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Delete note")
                        }
                    }
                }
                call.highlights.forEachIndexed { i, line ->
                    Moment(
                        time = clock(call.lines[line].atSeconds),
                        index = call.timedNotes.size + i,
                        count = count,
                        onClick = { ui.jumpTo(line, call) },
                        text = {
                            Text(
                                "“${call.lineText(line)}”",
                                style = MaterialTheme.typography.bodyLarge,
                                fontStyle = FontStyle.Italic,
                            )
                        },
                    ) {
                        IconButton(onClick = { call.toggleHighlight(line) }) {
                            Icon(Icons.Rounded.Star, contentDescription = "Remove highlight", tint = colors.tertiary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Moment(
    time: String,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    text: @Composable () -> Unit,
    action: @Composable () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = segmentShape(index, count),
        color = MaterialTheme.colorScheme.surfaceBright,
    ) {
        Row(Modifier.padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .clickable(onClickLabel = "Play from $time", role = Role.Button, onClick = onClick)
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    time,
                    Modifier.padding(top = 4.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Box(Modifier.weight(1f)) { text() }
            }
            action()
        }
    }
}

/** The place, tags and how consent was handled. */
@Composable
private fun WhereAndConsentSection(call: CallRecord, ui: CallNotesState) {
    val places = LocalAppState.current.places
    val addTag = {
        val tag = ui.tagDraft.trim()
        if (tag.isNotEmpty() && tag !in call.tags) call.tags.add(tag)
        ui.tagDraft = ""
    }
    Column(Modifier.fillMaxWidth()) {
        SectionTitle("Where and consent")
        if (places.tagging) {
            if (call.tags.isNotEmpty()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    call.tags.forEach { tag ->
                        InputChip(
                            selected = false,
                            onClick = { call.tags.remove(tag) },
                            label = { Text(tag) },
                            modifier = Modifier.semantics { contentDescription = "Remove tag $tag" },
                            trailingIcon = {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = null,
                                    Modifier.size(InputChipDefaults.IconSize),
                                )
                            },
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                NotesField(
                    ui.tagDraft,
                    { ui.tagDraft = it },
                    placeholder = "Add a tag",
                    modifier = Modifier.weight(1f),
                    onDone = addTag,
                )
                if (ui.tagDraft.isNotBlank()) {
                    Spacer(Modifier.width(6.dp))
                    FilledIconButton(onClick = addTag, Modifier.size(48.dp)) {
                        Icon(Icons.Rounded.Check, contentDescription = "Save tag")
                    }
                }
            }
        }
        SegmentedGroup {
            if (places.tagging) {
                ListRow(
                    places.byId(call.placeId)?.name ?: "No saved place",
                    supporting = "Where you were",
                    icon = Icons.Rounded.LocationOn,
                )
            } else {
                ListRow("Place tagging is off", icon = Icons.Rounded.LocationOff)
            }
            if (call.consent.isNotBlank()) {
                val (you, them) = regionLines(call, places)
                val (outcome, at) = consentParts(call.consent)
                ListRow(you, supporting = them, icon = Icons.Rounded.Map)
                ListRow(outcome, supporting = at?.let { "At $it in the call" }, icon = Icons.Rounded.VerifiedUser)
            } else {
                ListRow("No consent record", icon = Icons.AutoMirrored.Rounded.Help)
            }
        }
        Footnote("A record of what the app did, not proof of consent or legal advice.")
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun TranscriptRow(call: CallRecord, ui: CallNotesState, index: Int, now: Boolean, position: Int, count: Int) {
    val colors = MaterialTheme.colorScheme
    val line = call.lines[index]
    val time = clock(line.atSeconds)
    val marked = index in call.highlights
    val container by animateColorAsState(
        if (now) colors.secondaryContainer else colors.surfaceBright,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "line",
    )
    val content = if (now) colors.onSecondaryContainer else colors.onSurface
    val bar = colors.tertiary
    val play = { if (ui.find.isEmpty()) ui.playFrom(line.atSeconds) else ui.jumpTo(index, call) }
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 2.dp),
        shape = if (now) RoundedCornerShape(16.dp) else segmentShape(position, count),
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier
                .drawWithContent {
                    drawContent()
                    if (marked) drawRect(bar, size = Size(4.dp.toPx(), size.height))
                }
                .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .widthIn(min = 56.dp)
                    .heightIn(min = 48.dp)
                    .clickable(role = Role.Button, onClick = play)
                    .semantics { contentDescription = "Play from $time" }
                    .padding(top = 4.dp),
                contentAlignment = Alignment.TopCenter,
            ) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (now) content else colors.primary,
                )
            }
            Column(Modifier.weight(1f).padding(top = 4.dp, bottom = 4.dp)) {
                Text(
                    call.speaker(line.fromMe) + if (index in call.fixes) " · corrected" else "",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        now -> content
                        line.fromMe -> colors.onSurfaceVariant
                        else -> colors.tertiary
                    },
                )
                if (ui.editing) {
                    NotesField(
                        call.lineText(index),
                        { call.correct(index, it) },
                        placeholder = "Line at $time",
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        singleLine = false,
                        container = colors.surfaceContainerHigh,
                    )
                } else {
                    Found(
                        call.lineText(index),
                        ui.find,
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClickLabel = "Play from $time", onClick = play)
                            .padding(vertical = 2.dp),
                    )
                }
            }
            IconToggleButton(checked = marked, onCheckedChange = { call.toggleHighlight(index) }) {
                Icon(
                    if (marked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = if (marked) "Remove highlight" else "Highlight line",
                    tint = if (now) content else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RestoreButton(call: CallRecord) {
    ActionButton(
        "Restore the original summary and transcript",
        onClick = call::restoreOriginal,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        icon = Icons.AutoMirrored.Rounded.Undo,
        size = ActionSize.Medium,
    )
}
