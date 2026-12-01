package dev.smartdialer.feature.calls

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.MicOff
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.CallRecord
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.NextStep
import dev.smartdialer.ui.data.clock
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

/** What is left after a call: summary, next steps and a note, or why there is nothing to show. */
@Composable
internal fun AfterCallPage(navigator: Navigator, modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val session = rememberCallSession()
    val ended = session.ended
    val name = ended?.name ?: app.person
    val record = app.calls.forName(name)
    val recorded = ended?.recorded ?: true
    // Wide windows show call notes beside this page, so they must belong to this call or not appear.
    val notesId = record?.id?.takeIf { recorded }
    LaunchedEffect(notesId) {
        app.endedCallId = notesId
        if (notesId != null) app.callId = notesId
    }
    val done = {
        session.ended = null
        navigator.switchTab(Page.Home)
    }

    CallSurface(modifier) {
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                Hero(
                    name,
                    if (recorded && record != null) "$name · ${clock(record.seconds)}" else name,
                )
                when {
                    !recorded -> {
                        Banner(
                            "This call was not recorded, so there is no transcript or summary.",
                            Icons.Rounded.MicOff,
                            Modifier.padding(bottom = 16.dp),
                        )
                        Actions {
                            ActionButton(
                                "Recording rules",
                                { navigator.open(Page.RecordingRules) },
                                Modifier.weight(1f),
                                icon = Icons.Rounded.Gavel,
                                size = ActionSize.Medium,
                            )
                            DoneButton(done, Modifier.weight(1f))
                        }
                    }

                    record == null -> {
                        // Only a few sample calls have invented summaries.
                        Banner(
                            "There is no sample summary for this call.",
                            Icons.Rounded.AutoAwesome,
                            Modifier.padding(bottom = 16.dp),
                        )
                        SegmentedGroup(title = "Your notes") {
                            NoteArea(app.calls.looseNotes[name].orEmpty()) { app.calls.looseNotes[name] = it }
                        }
                        Actions { DoneButton(done, Modifier.weight(1f)) }
                    }

                    else -> {
                        Banner(
                            "Summary made on this phone (sample)",
                            Icons.Rounded.AutoAwesome,
                            Modifier.padding(bottom = 16.dp),
                        )
                        SegmentedGroup(title = "What was said") {
                            record.summary.forEach { ListRow(it, icon = Icons.Rounded.ChatBubble) }
                        }
                        NextSteps(record)
                        SegmentedGroup(title = "Your notes") {
                            NoteArea(record.note) { record.note = it }
                        }
                        Actions {
                            ActionButton(
                                "Call notes",
                                {
                                    app.callId = record.id
                                    navigator.open(Page.CallNotes)
                                },
                                Modifier.weight(1f),
                                icon = Icons.Rounded.Description,
                                size = ActionSize.Medium,
                            )
                            ActionButton(
                                "Discard",
                                done,
                                Modifier.weight(1f),
                                icon = Icons.Rounded.Delete,
                                size = ActionSize.Medium,
                            )
                            DoneButton(done, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(name: String, detail: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(name, size = 84.dp, shaped = true)
        Text(
            "Call ended",
            Modifier.padding(top = 12.dp, bottom = 2.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            detail,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun Actions(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun DoneButton(onClick: () -> Unit, modifier: Modifier) {
    ActionButton(
        "Done",
        onClick,
        modifier,
        icon = Icons.Rounded.Check,
        style = ActionStyle.Filled,
        size = ActionSize.Medium,
    )
}

@Composable
private fun NextSteps(record: CallRecord) {
    var draft by rememberSaveable(record.id) { mutableStateOf("") }
    var calendar by rememberSaveable(record.id) { mutableStateOf("") }
    val left = record.steps.count { !it.done }
    val add = {
        val text = draft.trim()
        if (text.isNotEmpty()) {
            record.steps.add(NextStep(text))
            draft = ""
        }
    }
    SegmentedGroup(title = "Next steps · ${if (left > 0) "$left to do" else "all done"}") {
        record.steps.forEachIndexed { index, step ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 8.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconToggleButton(
                    checked = step.done,
                    onCheckedChange = { record.steps[index] = step.copy(done = it) },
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
                IconButton({ calendar = step.text }) {
                    Icon(Icons.Rounded.Event, contentDescription = "Add “${step.text}” to calendar")
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 20.dp, end = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            TextField(
                draft,
                { draft = it },
                Modifier.weight(1f).semantics { contentDescription = "Add a next step" },
                placeholder = { Text("Add a next step") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { add() }),
                colors = quietFieldColors(),
            )
            if (draft.isNotBlank()) {
                FilledIconButton(onClick = add) { Icon(Icons.Rounded.Check, contentDescription = "Add step") }
            }
        }
    }
    if (calendar.isNotEmpty()) {
        Text(
            "On the phone, “$calendar” would open in your calendar.",
            Modifier.fillMaxWidth().padding(bottom = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NoteArea(value: String, onValueChange: (String) -> Unit) {
    TextField(
        value,
        onValueChange,
        Modifier.fillMaxWidth().semantics { contentDescription = "Your notes" },
        placeholder = { Text("Your notes. Saved as you type.") },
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
