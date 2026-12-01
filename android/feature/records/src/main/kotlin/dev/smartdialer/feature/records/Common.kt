package dev.smartdialer.feature.records

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import kotlinx.coroutines.delay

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

/** The two tabs inside Messages: the messages themselves and the recordings. */
@Composable
internal fun RecordsTabs(current: Page, navigator: Navigator, modifier: Modifier = Modifier) {
    val selected = if (current == Page.Recordings) 1 else 0
    PrimaryTabRow(selectedTabIndex = selected, modifier = modifier.padding(bottom = 12.dp)) {
        Tab(
            selected = selected == 0,
            onClick = {
                if (selected != 0) {
                    val entries = navigator.entries
                    if (entries.getOrNull(entries.lastIndex - 1) == Page.Messages) {
                        navigator.back()
                    } else {
                        navigator.switchTab(Page.Messages)
                    }
                }
            },
            text = { Text("Messages") },
        )
        Tab(
            selected = selected == 1,
            onClick = { if (selected != 1) navigator.open(Page.Recordings) },
            text = { Text("Recordings") },
        )
    }
}

/** Moves a pretend playback position while [playing]. No audio is involved. */
@Composable
internal fun SimulatedPlayback(playing: Boolean, speed: Float, advance: (seconds: Float) -> Unit) {
    val step by rememberUpdatedState(advance)
    LaunchedEffect(playing, speed) {
        while (playing) {
            delay(250)
            step(0.25f * speed)
        }
    }
}
