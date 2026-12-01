// The lower half of the contact page: choices for the person, notes and blocking.

package dev.smartdialer.feature.everyday

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.StickyNote2
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArtTrack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.smartdialer.domain.capability.CapabilityState
import dev.smartdialer.domain.capability.FeatureId
import dev.smartdialer.domain.data.DataOrigin
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.model.Contact
import dev.smartdialer.model.NumberKind
import dev.smartdialer.model.Person
import dev.smartdialer.model.RingMode
import dev.smartdialer.model.Sim
import dev.smartdialer.model.SimId
import dev.smartdialer.model.UnknownCallerAction
import dev.smartdialer.ui.components.CapabilityNoticeText
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.capabilityNoticeText
import dev.smartdialer.ui.nav.Destination
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@get:StringRes
internal val NumberKind.label: Int
    get() = when (this) {
        NumberKind.Mobile -> R.string.everyday_contact_kind_mobile
        NumberKind.Home -> R.string.everyday_contact_kind_home
        NumberKind.Work -> R.string.everyday_contact_kind_work
        NumberKind.Other -> R.string.everyday_contact_kind_other
    }

/** The name of the SIM [id], or null when no SIM is chosen. The sample names only the position. */
@Composable
internal fun simLabel(id: SimId?, sims: List<Sim>, origin: DataOrigin): String? {
    if (id == null) return null
    val sim = sims.firstOrNull { it.id == id }
    return if (sim == null) stringResource(R.string.everyday_contact_sim_other) else sim.label(origin)
}

@Composable
internal fun Sim.label(origin: DataOrigin): String {
    val position = slot
    val given = name
    return when {
        position == null -> given ?: stringResource(R.string.everyday_contact_sim_other)

        given == null || origin == DataOrigin.Sample ->
            stringResource(R.string.everyday_contact_sim, position + 1)

        else -> stringResource(R.string.everyday_contact_sim_named, position + 1, given)
    }
}

/** A row's second line, or why the feature behind the row cannot be used. */
@Composable
private fun ContactState.unless(feature: FeatureId, detail: String): String {
    val state = features[feature] ?: CapabilityState.Available
    if (state.unchecked) return detail
    val notice: CapabilityNoticeText = capabilityNoticeText(feature, state) ?: return detail
    return if (state == CapabilityState.NotEnabled) {
        stringResource(R.string.everyday_not_enabled)
    } else {
        stringResource(notice.title, stringResource(notice.feature))
    }
}

@Composable
private fun SoundSummary.words(): String = when {
    mode == RingMode.Silent -> stringResource(R.string.everyday_contact_sound_silent)
    tone != null && vibration != null -> stringResource(R.string.everyday_contact_sound_both, tone, vibration)
    tone != null -> tone
    vibration != null -> stringResource(R.string.everyday_contact_sound_vibration, vibration)
    else -> stringResource(R.string.everyday_contact_sound_same)
}

/** Where they are: what the user set, or a guess from the number. */
@Composable
internal fun regionGuess(state: ContactState): String {
    val name = RecordingRegions.byCode(state.guess)?.name
    return if (name == null) {
        stringResource(R.string.everyday_contact_region_guess_unknown)
    } else {
        stringResource(R.string.everyday_contact_region_guess, name)
    }
}

@Composable
internal fun ContactSettings(
    person: Person,
    state: ContactState,
    origin: DataOrigin,
    navigator: Navigator,
    onDialog: (ContactDialog) -> Unit,
) {
    val chevron: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null)
    }
    val dropDown: @Composable () -> Unit = { Icon(Icons.Rounded.ArrowDropDown, contentDescription = null) }
    val contact = person is Contact
    val title = if (contact) R.string.everyday_contact_settings else R.string.everyday_contact_settings_number

    SegmentedGroup(title = stringResource(title)) {
        val portrait = if (state.customPortrait) {
            R.string.everyday_contact_portrait_shown
        } else {
            R.string.everyday_contact_portrait_add
        }
        ListRow(
            stringResource(R.string.everyday_contact_portrait),
            supporting = state.unless(FeatureId.Portraits, stringResource(portrait)),
            icon = Icons.Rounded.ArtTrack,
            trailing = chevron,
            onClick = { navigator.open(Destination.PortraitEditor(person.id)) },
        )
        ListRow(
            stringResource(R.string.everyday_contact_sound),
            supporting = state.unless(FeatureId.Ringtones, state.sound.words()),
            icon = Icons.Rounded.MusicNote,
            trailing = chevron,
            onClick = { navigator.open(Destination.ContactSound(person.id)) },
        )
        val sim = state.sims.firstOrNull { it.id == state.sim }
        ListRow(
            stringResource(R.string.everyday_contact_sim_title),
            supporting = when {
                state.sims.isEmpty() -> stringResource(R.string.everyday_contact_sim_none)
                state.sim == null -> stringResource(R.string.everyday_contact_sim_default)
                sim == null -> stringResource(R.string.everyday_contact_sim_other)
                else -> sim.label(origin)
            },
            icon = Icons.Rounded.SimCard,
            trailing = dropDown,
            onClick = if (state.sims.isEmpty()) null else ({ onDialog(ContactDialog.Sim) }),
        )
        ListRow(
            stringResource(R.string.everyday_contact_region),
            supporting = stringResource(
                R.string.everyday_contact_region_detail,
                RecordingRegions.byCode(state.prefs?.region)?.name ?: regionGuess(state),
            ),
            icon = Icons.Rounded.Public,
            trailing = dropDown,
            onClick = { onDialog(ContactDialog.Region) },
        )
        val record = if (state.alwaysRecord) {
            R.string.everyday_contact_record_on
        } else {
            R.string.everyday_contact_record_off
        }
        ListRow(
            stringResource(R.string.everyday_contact_record),
            supporting = state.unless(FeatureId.Recording, stringResource(record)),
            icon = Icons.Rounded.RadioButtonChecked,
            onClick = { navigator.open(Page.RecordingSettings) },
        )
        val screening = when {
            contact -> R.string.everyday_contact_screening_never
            state.unknownCallers == UnknownCallerAction.Screen -> R.string.everyday_contact_screening_screen
            state.unknownCallers == UnknownCallerAction.Ring -> R.string.everyday_contact_screening_ring
            else -> R.string.everyday_contact_screening_ask
        }
        ListRow(
            stringResource(R.string.everyday_contact_screening),
            supporting = state.unless(FeatureId.ManualScreening, stringResource(screening)),
            icon = Icons.Rounded.SupportAgent,
            onClick = { navigator.open(Page.ScreeningSettings) },
        )
    }
}

@Composable
internal fun ContactNotes(state: ContactState, onEdit: () -> Unit) {
    val note = state.prefs?.note.orEmpty()
    SegmentedGroup(title = stringResource(R.string.everyday_contact_notes)) {
        ListRow(
            note.ifEmpty { stringResource(R.string.everyday_contact_note_add) },
            supporting = if (note.isNotEmpty() && state.noteEdited) {
                stringResource(R.string.everyday_contact_note_edited)
            } else {
                null
            },
            icon = Icons.AutoMirrored.Rounded.StickyNote2,
            trailing = {
                Icon(
                    Icons.Rounded.Edit,
                    contentDescription = stringResource(R.string.everyday_contact_note_edit_description),
                )
            },
            onClick = onEdit,
        )
    }
}

@Composable
internal fun BlockRow(person: Person, onClick: () -> Unit) {
    if (person.numbers.isEmpty()) return
    SegmentedGroup {
        ListRow(
            stringResource(R.string.everyday_contact_block),
            icon = Icons.Rounded.Block,
            danger = true,
            onClick = onClick,
        )
    }
}
