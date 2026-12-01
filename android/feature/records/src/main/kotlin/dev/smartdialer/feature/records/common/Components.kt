package dev.smartdialer.feature.records.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.records.R
import dev.smartdialer.ui.a11y.announceChanges
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.SegmentedGroup

/** Text with every place the search words appear marked. */
@Composable
internal fun Found(
    text: String,
    query: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
) {
    val mark = SpanStyle(
        background = MaterialTheme.colorScheme.tertiaryContainer,
        color = MaterialTheme.colorScheme.onTertiaryContainer,
    )
    val marked = buildAnnotatedString {
        append(text)
        if (query.isNotEmpty()) {
            var at = text.indexOf(query, ignoreCase = true)
            while (at >= 0) {
                addStyle(mark, at, at + query.length)
                at = text.indexOf(query, at + query.length, ignoreCase = true)
            }
        }
    }
    Text(marked, modifier, color = color, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

/** Corners of one item in a segmented list: round at the ends, nearly square inside. */
internal fun segmentShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 16.dp else 4.dp
    val bottom = if (index == count - 1) 16.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** The space under item [index] of [count] in a segmented list drawn item by item. */
internal fun Modifier.segmentGap(index: Int, count: Int): Modifier =
    padding(bottom = if (index == count - 1) 16.dp else 2.dp)

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier
            .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
internal fun Footnote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** A line that is read out when it appears or changes. */
@Composable
internal fun StatusLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier.padding(horizontal = 8.dp).announceChanges(),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** A scrolling single column that stays readable in wide panes. */
@Composable
internal fun ReadableList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.widthIn(max = 632.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
            content = content,
        )
    }
}

@Composable
internal fun LoadingRow(modifier: Modifier = Modifier) {
    val description = stringResource(R.string.records_loading_description)
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        LoadingShape(Modifier.semantics { contentDescription = description })
    }
}

@Composable
internal fun FailedRow(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        SegmentedGroup(Modifier.announceChanges()) {
            ListRow(stringResource(R.string.records_load_failed), icon = Icons.Rounded.ErrorOutline)
        }
        TextButton(onClick = onRetry) { Text(stringResource(R.string.records_retry_action)) }
    }
}

/** A bar at the foot of a page offering to take back the last removal. */
@Composable
internal fun UndoBar(text: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 600.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text, Modifier.weight(1f).announceChanges(), style = MaterialTheme.typography.bodyMedium)
            TextButton(
                onClick = onUndo,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.inversePrimary),
            ) { Text(stringResource(R.string.records_undo)) }
        }
    }
}
