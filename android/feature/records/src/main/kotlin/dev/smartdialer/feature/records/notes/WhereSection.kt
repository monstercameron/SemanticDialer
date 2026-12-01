package dev.smartdialer.feature.records.notes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Help
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.InputChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.smartdialer.domain.recording.RecordingRegions
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Footnote
import dev.smartdialer.feature.records.common.SectionTitle
import dev.smartdialer.model.ConsentBasis
import dev.smartdialer.model.ConsentSide
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.format.isolate

/** The place, tags and how consent was handled. */
@Composable
internal fun WhereAndConsentSection(page: NotesPage) {
    val shown = page.shown
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(stringResource(R.string.records_where_title))
        if (shown.tagging) Tags(page)
        SegmentedGroup {
            if (shown.tagging) {
                ListRow(
                    shown.notes.call.place?.name ?: stringResource(R.string.records_where_no_place),
                    supporting = stringResource(R.string.records_where_you_were),
                    icon = Icons.Rounded.LocationOn,
                )
            } else {
                ListRow(stringResource(R.string.records_where_tagging_off), icon = Icons.Rounded.LocationOff)
            }
            Regions(shown.sides)
            if (shown.notes.consent.isEmpty()) {
                ListRow(stringResource(R.string.records_consent_none), icon = Icons.AutoMirrored.Rounded.Help)
            }
            shown.notes.consent.forEach { record ->
                ListRow(
                    stringResource(consentText(record)),
                    supporting = stringResource(R.string.records_consent_at, page.formats.lengths.clock(record.at)),
                    icon = Icons.Rounded.VerifiedUser,
                )
            }
        }
        Footnote(stringResource(R.string.records_consent_footnote))
    }
}

/** Where each side was: yours as the title, the other side under it. */
@Composable
private fun Regions(sides: List<ConsentSide>) {
    if (sides.isEmpty()) return
    val lines = sides.map { it.basis to regionLine(it) }
    val yours = lines.filter { it.first == ConsentBasis.YourPlace }.map { it.second }
    val theirs = lines.filterNot { it.first == ConsentBasis.YourPlace }.map { it.second }
    val title = yours.ifEmpty { theirs }.joinToString("\n")
    ListRow(
        title,
        supporting = theirs.takeIf { yours.isNotEmpty() && it.isNotEmpty() }?.joinToString("\n"),
        icon = Icons.Rounded.Map,
    )
}

@Composable
private fun regionLine(side: ConsentSide): String {
    // The rules table names regions in English: it is legal text, reviewed per language.
    val region = RecordingRegions.byCode(side.region)?.name?.let(::isolate)
    val name = region ?: stringResource(R.string.records_region_unknown)
    return stringResource(
        when (side.basis) {
            ConsentBasis.YourPlace -> R.string.records_region_you

            ConsentBasis.TheirNumber ->
                if (region == null) R.string.records_region_them else R.string.records_region_them_guess

            ConsentBasis.TheirSetRegion -> R.string.records_region_them_set
        },
        name,
    )
}

@Composable
private fun Tags(page: NotesPage) {
    val view = page.view
    val tags = page.shown.notes.tags
    val add = {
        page.editor.addTag(page.call, view.tagDraft)
        view.tagDraft = ""
    }
    if (tags.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tags.forEach { tag ->
                val remove = stringResource(R.string.records_tag_remove_description, tag)
                InputChip(
                    selected = false,
                    onClick = { page.editor.removeTag(page.call, tag) },
                    label = { Text(tag) },
                    modifier = Modifier.semantics { contentDescription = remove },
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
            view.tagDraft,
            { view.tagDraft = it },
            placeholder = stringResource(R.string.records_tag_add),
            modifier = Modifier.weight(1f),
            onDone = add,
        )
        if (view.tagDraft.isNotBlank()) {
            Spacer(Modifier.width(6.dp))
            FilledIconButton(onClick = add, Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.records_tag_save_description))
            }
        }
    }
}
