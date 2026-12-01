package dev.smartdialer.feature.places

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import kotlin.math.roundToInt

/** What can be done in the place editor. */
internal class PlaceEditorActions(
    val back: (() -> Unit)?,
    val edit: ((PlaceDraft) -> PlaceDraft) -> Unit,
    val save: () -> Unit,
    val delete: () -> Unit,
    val useLocation: () -> Unit,
    val forgetLocation: () -> Unit,
    val allowLocation: () -> Unit,
)

/** How this editor can get a position: not at all, a pretend one, or the phone's. */
internal enum class LocationSupport { None, Simulated, Phone }

/** Edits one saved place, or a new one. */
@Composable
internal fun PlaceEditor(
    state: PlaceEditorState,
    location: LocationSupport,
    actions: PlaceEditorActions,
    modifier: Modifier = Modifier,
    above: @Composable () -> Unit = {},
) {
    val title = if (state.existing) R.string.places_editor_title_edit else R.string.places_editor_title_new
    PageColumn(stringResource(title), actions.back, modifier) {
        above()
        if (state.unreadable) Problem(stringResource(R.string.places_editor_unreadable))
        if (!state.ready) return@PageColumn
        val draft = state.draft
        val edit = actions.edit

        PlaceField(
            value = draft.name,
            onValueChange = { text -> edit { it.copy(name = text) } },
            placeholder = stringResource(R.string.places_editor_name_placeholder),
            label = stringResource(R.string.places_editor_name_description),
        )

        SectionLabel(stringResource(R.string.places_editor_icon))
        KindChoice(draft.kind) { kind -> edit { it.copy(kind = kind) } }

        SectionLabel(stringResource(R.string.places_editor_region))
        RegionPicker(draft.region) { region -> edit { it.copy(region = region) } }

        SectionLabel(stringResource(R.string.places_editor_location))
        PlaceLocation(draft, state.progress.location, location, actions)

        val tagLabel = stringResource(R.string.places_editor_tag)
        SectionLabel(tagLabel)
        PlaceField(
            value = draft.tag,
            onValueChange = { text -> edit { it.copy(tag = text) } },
            placeholder = stringResource(R.string.places_editor_tag_placeholder),
            label = tagLabel,
        )

        SectionLabel(stringResource(R.string.places_editor_size))
        RadiusSlider(draft.radiusMeters) { radius -> edit { it.copy(radiusMeters = radius) } }

        SegmentedGroup {
            SwitchRow(
                title = stringResource(R.string.places_editor_never_record),
                checked = draft.neverRecord,
                onCheckedChange = { on -> edit { it.copy(neverRecord = on) } },
                icon = Icons.Outlined.MicOff,
            )
        }

        SaveFailed(state.progress.saveFailed)
        if (draft.name.isNotBlank()) {
            ActionButton(
                text = stringResource(R.string.places_editor_save),
                onClick = actions.save,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Check,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
                enabled = state.canSave,
            )
        } else {
            Footnote(stringResource(R.string.places_editor_name_needed))
        }
        if (state.existing) {
            ActionButton(
                text = stringResource(R.string.places_editor_delete),
                onClick = actions.delete,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Delete,
                size = ActionSize.Medium,
                enabled = !state.progress.writing,
            )
        }
    }
}

@Composable
private fun PlaceField(value: String, onValueChange: (String) -> Unit, placeholder: String, label: String) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        shape = MaterialTheme.shapes.large,
        colors = TextFieldDefaults.colors(
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RadiusSlider(radius: Int, onRadius: (Int) -> Unit) {
    val range = MIN_RADIUS.toFloat()..MAX_RADIUS.toFloat()
    val slider = rememberSliderState(
        value = radius.toFloat(),
        steps = (MAX_RADIUS - MIN_RADIUS) / RADIUS_STEP - 1,
        trackRange = range,
    )
    // The draft decides where the thumb is.
    slider.value = radius.toFloat().coerceIn(range)
    val label = stringResource(R.string.places_editor_radius_description)
    val spoken = metres(radius, spoken = true)
    val interaction = remember { MutableInteractionSource() }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Radar, contentDescription = null)
        Slider(
            state = slider,
            onValueChange = { onRadius((it / RADIUS_STEP).roundToInt() * RADIUS_STEP) },
            modifier = Modifier.weight(1f).semantics {
                contentDescription = label
                stateDescription = spoken
            },
            interactionSource = interaction,
            // The slider is as tall as its handle, whatever height it is given, so a box this
            // tall around the handle makes the whole slider big enough to touch.
            thumb = {
                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                    SliderDefaults.Thumb(interactionSource = interaction)
                }
            },
        )
        // The slider already says the radius.
        Text(metres(radius), Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.labelLarge)
    }
}
