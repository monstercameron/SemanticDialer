@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.records.notes

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.feature.records.common.Found
import dev.smartdialer.feature.records.common.segmentShape
import dev.smartdialer.model.Speaker
import dev.smartdialer.model.TranscriptLine
import dev.smartdialer.ui.a11y.coveredByRow
import dev.smartdialer.ui.a11y.orSnap

/** One line: when it was said, who said it, its words, and a button to highlight it. */
@Composable
internal fun TranscriptRow(page: NotesPage, line: TranscriptLine, now: Boolean, index: Int, count: Int) {
    val colors = MaterialTheme.colorScheme
    val marked = line.id in page.shown.notes.highlights
    val container by animateColorAsState(
        if (now) colors.secondaryContainer else colors.surfaceBright,
        MaterialTheme.motionScheme.defaultEffectsSpec<Color>().orSnap(page.still),
        label = "line",
    )
    val content = if (now) colors.onSecondaryContainer else colors.onSurface
    val bar = colors.tertiary
    // Without audio for this moment there is nothing to play from here.
    val play: (() -> Unit)? = if (!page.shown.canPlay(line.at)) {
        null
    } else {
        {
            page.model.playFrom(line.at)
            if (page.view.find.isNotEmpty()) page.view.showLine(line.id)
        }
    }
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 2.dp),
        shape = if (now) RoundedCornerShape(16.dp) else segmentShape(index, count),
        color = container,
        contentColor = content,
    ) {
        Row(
            Modifier
                .drawWithContent {
                    drawContent()
                    if (marked) {
                        val width = 4.dp.toPx()
                        // The bar is on the side the line starts from.
                        val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                        drawRect(bar, Offset(left, 0f), Size(width, size.height))
                    }
                }
                .padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            LineTime(page, line, if (now) content else colors.primary, play)
            LineWords(page, line, now, content, play, Modifier.weight(1f))
            IconToggleButton(checked = marked, onCheckedChange = { page.editor.setHighlight(page.call, line.id, it) }) {
                Icon(
                    if (marked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = stringResource(
                        if (marked) {
                            R.string.records_transcript_unhighlight_description
                        } else {
                            R.string.records_transcript_highlight_description
                        },
                    ),
                    tint = if (now) content else colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LineTime(page: NotesPage, line: TranscriptLine, color: Color, play: (() -> Unit)?) {
    val label = stringResource(R.string.records_yours_play_action, page.formats.lengths.spoken(line.at))
    // While reading, the words offer the same action, so a screen reader meets it once.
    val semantics = if (page.view.editing && play != null) {
        Modifier.semantics { contentDescription = label }
    } else {
        Modifier.coveredByRow()
    }
    val press = if (play == null) Modifier else Modifier.clickable(role = Role.Button, onClick = play)
    Box(
        Modifier
            .widthIn(min = 56.dp)
            .heightIn(min = 48.dp)
            .then(semantics)
            .then(press)
            .padding(top = 4.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Text(
            page.formats.lengths.clock(line.at),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = color,
        )
    }
}

@Composable
private fun LineWords(
    page: NotesPage,
    line: TranscriptLine,
    now: Boolean,
    content: Color,
    play: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val editing = page.view.editing
    val text = page.editor.text(Field.Line(page.call, line.id), line.shownText)
    val spokenTime = page.formats.lengths.spoken(line.at)
    val label = stringResource(R.string.records_yours_play_action, spokenTime)
    val press = when {
        editing -> Modifier

        play == null -> Modifier.semantics(mergeDescendants = true) { stateDescription = spokenTime }

        else ->
            Modifier
                .clickable(onClickLabel = label, role = Role.Button, onClick = play)
                .semantics { stateDescription = spokenTime }
    }
    Column(modifier.heightIn(min = 48.dp).then(press).padding(top = 4.dp, bottom = 4.dp)) {
        val speaker = speakerName(line.speaker, page.shown)
        Text(
            if (line.correction != null) {
                stringResource(R.string.records_transcript_corrected, speaker)
            } else {
                speaker
            },
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = when {
                now -> content
                line.speaker == Speaker.Me -> colors.onSurfaceVariant
                else -> colors.tertiary
            },
        )
        if (editing) {
            NotesField(
                text,
                { page.editor.correct(page.call, line.id, it) },
                placeholder = stringResource(
                    R.string.records_transcript_line_field,
                    page.formats.lengths.clock(line.at),
                ),
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                singleLine = false,
                container = colors.surfaceContainerHigh,
            )
        } else {
            Found(text, page.view.find, Modifier.fillMaxWidth().padding(vertical = 2.dp))
        }
    }
}
