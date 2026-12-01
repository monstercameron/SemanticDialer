@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package dev.smartdialer.feature.portraits

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.model.PresetArt
import dev.smartdialer.model.TypeLayout
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.PortraitView

/** The typography layouts side by side, each drawn with this person's name. */
@Composable
internal fun LayoutChoices(portrait: Portrait, name: String, seed: Long, onSelect: (TypeLayout) -> Unit) {
    val removed = rememberAnimationsRemoved()
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        TypeLayout.entries.forEach { layout ->
            val selected = portrait.type == PortraitType.Typography && portrait.layout == layout
            val corner = selectionCorner(selected, selectedCorner = 28.dp, otherCorner = 12.dp, removed)
            val label = movingLabel(stringResource(layout.label), layout == TypeLayout.Flow)
            Box(
                Modifier
                    .weight(1f)
                    // Room for the selection ring, so neighbours never touch.
                    .padding(5.dp)
                    .aspectRatio(3f / 5f)
                    .selectionRing(selected, corner, MaterialTheme.colorScheme.primary)
                    .clip(RoundedCornerShape(corner))
                    .selectable(selected, role = Role.RadioButton) { onSelect(layout) }
                    .semantics { contentDescription = label },
            ) {
                PortraitView(
                    portrait.copy(type = PortraitType.Typography, layout = layout, seedColor = seed).card(name),
                    Modifier.fillMaxSize().clearAndSetSemantics {},
                    paused = true,
                )
            }
        }
    }
}

/** Colors for the typography artwork. */
@Composable
internal fun SeedChoices(selectedSeed: Long, onSelect: (Long) -> Unit) {
    val removed = rememberAnimationsRemoved()
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeedColor.entries.forEach { seed ->
            val selected = seed.argb == selectedSeed
            val corner = selectionCorner(selected, selectedCorner = 16.dp, otherCorner = 28.dp, removed)
            val label = stringResource(seed.nameRes)
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(corner))
                    .background(Color(seed.argb))
                    .selectable(selected, role = Role.RadioButton) { onSelect(seed.argb) }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                // White on the fixed seed colors, whatever the theme. The shape changes too.
                if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White)
            }
        }
    }
}

/** The built-in backgrounds; [selected] is null while something else is in use. */
@Composable
internal fun PresetChoices(selected: PresetArt?, onSelect: (PresetArt) -> Unit) {
    val removed = rememberAnimationsRemoved()
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PresetArt.entries.forEach { preset ->
            val on = preset == selected
            val corner = selectionCorner(on, selectedCorner = 16.dp, otherCorner = 28.dp, removed)
            val label = movingLabel(stringResource(preset.label), preset.art.moving)
            Box(
                Modifier
                    .size(56.dp)
                    .selectionRing(on, corner, MaterialTheme.colorScheme.primary)
                    .clip(RoundedCornerShape(corner))
                    .background(Brush.verticalGradient(preset.art.colors.map { Color(it) }))
                    .selectable(on, role = Role.RadioButton) { onSelect(preset) }
                    .semantics { contentDescription = label },
            )
        }
    }
}

@Composable
private fun movingLabel(name: String, moving: Boolean): String =
    if (moving) stringResource(R.string.portraits_moving_description, name) else name

/** The corner of a choice, springing to its new shape when the selection changes. */
@Composable
private fun selectionCorner(selected: Boolean, selectedCorner: Dp, otherCorner: Dp, animationsRemoved: Boolean): Dp {
    val corner by animateDpAsState(
        targetValue = if (selected) selectedCorner else otherCorner,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(animationsRemoved),
        label = "choice corner",
    )
    return corner.coerceAtLeast(0.dp)
}

/** A 3dp outline drawn 2dp outside the selected choice. */
private fun Modifier.selectionRing(selected: Boolean, corner: Dp, color: Color): Modifier = if (!selected) {
    this
} else {
    drawBehind {
        val stroke = 3.dp.toPx()
        val out = 2.dp.toPx() + stroke / 2
        drawRoundRect(
            color = color,
            topLeft = Offset(-out, -out),
            size = Size(size.width + out * 2, size.height + out * 2),
            cornerRadius = CornerRadius(corner.toPx() + out),
            style = Stroke(stroke),
        )
    }
}
