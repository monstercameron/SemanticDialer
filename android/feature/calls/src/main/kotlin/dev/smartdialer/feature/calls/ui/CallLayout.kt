package dev.smartdialer.feature.calls.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.fold.FoldPanes
import dev.smartdialer.ui.fold.FoldSplit
import dev.smartdialer.ui.fold.rememberFoldArea

/** From this font scale on, controls take more rows and nothing is pinned. */
private const val LARGE_TEXT_SCALE = 1.5f

/** Whether the user's font scale is large enough to change the arrangement of a call page. */
@Composable
internal fun largeText(): Boolean = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE

/** The size of the page, which decides one or two columns and how tall things may be. */
@Immutable
internal data class CallSize(val width: Dp, val height: Dp, val largeText: Boolean = false) {
    val wide: Boolean get() = width >= 600.dp
    val short: Boolean get() = height < 480.dp
    val tight: Boolean get() = height < 560.dp
    val gap: Dp get() = if (short) 8.dp else 12.dp
    val padding: PaddingValues
        get() = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = if (short) 4.dp else 8.dp,
            bottom = if (short) 4.dp else 12.dp,
        )

    /**
     * The caller picture shrinks on small pages so that every control stays visible, and further
     * while [asking], which is while the recording notice is being spoken.
     */
    fun avatar(base: Dp, asking: Boolean = false): Dp = when {
        asking && tight -> 48.dp
        asking -> 72.dp
        short -> 84.dp
        !wide && height <= 700.dp -> 96.dp
        else -> base
    }
}

/** Page background and content color for a call page. */
@Composable
internal fun CallSurface(
    modifier: Modifier = Modifier,
    color: Color = Color.Transparent,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier.fillMaxSize(),
        color = color,
        contentColor = MaterialTheme.colorScheme.onSurface,
        content = content,
    )
}

internal enum class CallerPlacement { Top, Center, Bottom }

/**
 * Who is calling, then the controls. Narrow pages stack them; wide pages put the caller on one side
 * and the controls on the other. [pinned] never scrolls away, except with large text, when it
 * follows the controls so that it cannot cover them. [extra] follows the controls on narrow pages
 * and sits under the caller on wide ones. Screen readers meet the parts in this order.
 *
 * A hinge across the page keeps the caller on one side of it and the controls on the other: side by
 * side on a phone held like a book, or the caller above the controls on a phone standing half open.
 */
@Composable
internal fun CallLayout(
    modifier: Modifier = Modifier,
    placement: CallerPlacement = CallerPlacement.Center,
    caller: @Composable ColumnScope.(CallSize) -> Unit,
    controls: @Composable ColumnScope.(CallSize) -> Unit,
    pinned: (@Composable ColumnScope.(CallSize) -> Unit)? = null,
    extra: (@Composable ColumnScope.(CallSize) -> Unit)? = null,
) {
    val large = largeText()
    val fold = rememberFoldArea()
    BoxWithConstraints(modifier.fillMaxSize().then(fold.tracking)) {
        val size = CallSize(maxWidth, maxHeight, large)
        val spaced = Arrangement.spacedBy(size.gap)
        val fixed = pinned.takeIf { !large }
        val scrolled = pinned.takeIf { large }
        val split = fold.split
        if (split != null) {
            FoldedCall(split, large, placement, caller, controls, fixed, scrolled, extra)
        } else if (size.wide) {
            Row(
                Modifier.fillMaxSize().padding(size.padding),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // Equal columns, so the gap falls on the crease of an unfolded phone.
                CallerSide(Modifier.weight(1f).fillMaxHeight(), size, placement, caller, extra)
                ControlsSide(Modifier.weight(1f).fillMaxHeight(), size, controls, fixed, scrolled)
            }
        } else {
            Column(
                Modifier.fillMaxSize().padding(size.padding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = spaced,
            ) {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val viewport = maxHeight
                    Column(
                        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = viewport),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = if (placement == CallerPlacement.Bottom) {
                            Arrangement.Bottom
                        } else {
                            Arrangement.SpaceBetween
                        },
                    ) {
                        // With equal gaps above and below, the caller sits in the middle of the free space.
                        if (placement == CallerPlacement.Center) Spacer(Modifier)
                        Column(
                            Modifier.fillMaxWidth().padding(bottom = size.gap).readTogether(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            content = { caller(size) },
                        )
                        Column(
                            Modifier.widthIn(max = 480.dp).fillMaxWidth().readTogether(),
                            verticalArrangement = spaced,
                        ) {
                            controls(size)
                            extra?.invoke(this, size)
                            scrolled?.invoke(this, size)
                        }
                    }
                }
                if (fixed != null) {
                    Column(
                        Modifier.widthIn(max = 480.dp).fillMaxWidth().readTogether(),
                        verticalArrangement = spaced,
                        content = { fixed(size) },
                    )
                }
            }
        }
    }
}

/** The two sides of [CallLayout] around a hinge. Each is sized for its own side. */
@Composable
private fun FoldedCall(
    split: FoldSplit,
    large: Boolean,
    placement: CallerPlacement,
    caller: @Composable ColumnScope.(CallSize) -> Unit,
    controls: @Composable ColumnScope.(CallSize) -> Unit,
    fixed: (@Composable ColumnScope.(CallSize) -> Unit)?,
    scrolled: (@Composable ColumnScope.(CallSize) -> Unit)?,
    extra: (@Composable ColumnScope.(CallSize) -> Unit)?,
) {
    // Side by side, the extra part sits under the caller; otherwise it follows the controls.
    val under = extra.takeIf { split.vertical }
    val after = extra.takeIf { !split.vertical }
    FoldPanes(
        split,
        Modifier.fillMaxSize(),
        first = {
            BoxWithConstraints {
                val size = CallSize(maxWidth, maxHeight, large)
                CallerSide(Modifier.fillMaxSize().padding(size.padding), size, placement, caller, under)
            }
        },
        second = {
            BoxWithConstraints {
                val size = CallSize(maxWidth, maxHeight, large)
                val place = Modifier.fillMaxSize().padding(size.padding)
                ControlsSide(place, size, controls, fixed, scrolled, after)
            }
        },
    )
}

/** The caller, with [extra] under it, in a column of its own. */
@Composable
private fun CallerSide(
    modifier: Modifier,
    size: CallSize,
    placement: CallerPlacement,
    caller: @Composable ColumnScope.(CallSize) -> Unit,
    extra: (@Composable ColumnScope.(CallSize) -> Unit)?,
) {
    ScrollingSide(modifier.readTogether(), placement) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = { caller(size) },
        )
        if (extra != null) {
            Column(
                Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(top = size.gap),
                content = { extra(size) },
            )
        }
    }
}

/** The controls in a column of their own: those that scroll, then those that stay in place. */
@Composable
private fun ControlsSide(
    modifier: Modifier,
    size: CallSize,
    controls: @Composable ColumnScope.(CallSize) -> Unit,
    fixed: (@Composable ColumnScope.(CallSize) -> Unit)?,
    scrolled: (@Composable ColumnScope.(CallSize) -> Unit)?,
    extra: (@Composable ColumnScope.(CallSize) -> Unit)? = null,
) {
    val spaced = Arrangement.spacedBy(size.gap)
    Box(modifier.readTogether(), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 420.dp).fillMaxWidth(), verticalArrangement = spaced) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = spaced,
            ) {
                controls(size)
                extra?.invoke(this, size)
                scrolled?.invoke(this, size)
            }
            fixed?.invoke(this, size)
        }
    }
}

/** A column that centers or aligns its content and scrolls when there is not enough height. */
@Composable
private fun ScrollingSide(
    modifier: Modifier,
    placement: CallerPlacement,
    content: @Composable ColumnScope.() -> Unit,
) {
    BoxWithConstraints(modifier) {
        val viewport = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = viewport),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = when (placement) {
                CallerPlacement.Top -> Arrangement.Top
                CallerPlacement.Center -> Arrangement.Center
                CallerPlacement.Bottom -> Arrangement.Bottom
            },
            content = content,
        )
    }
}

/** The caller's name as the page heading. */
@Composable
internal fun CallerName(name: String, size: CallSize, modifier: Modifier = Modifier) {
    Text(
        name,
        modifier.semantics { heading() },
        style = if (size.short) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}

/** A quiet line above or below the caller's name. */
@Composable
internal fun CallerLine(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
    )
}

/** Has a screen reader read this part through before the next, however the parts are placed. */
private fun Modifier.readTogether(): Modifier = semantics { isTraversalGroup = true }
