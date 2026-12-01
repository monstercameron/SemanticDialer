package dev.smartdialer.feature.settings.appearance

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.feature.settings.R
import dev.smartdialer.model.SeedColor
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.designsystem.SeedColor as ThemeSeed

private val SeedColor.label: Int
    get() = when (this) {
        SeedColor.Blue -> R.string.settings_appearance_blue
        SeedColor.Green -> R.string.settings_appearance_green
        SeedColor.Violet -> R.string.settings_appearance_violet
        SeedColor.Orange -> R.string.settings_appearance_orange
        SeedColor.Rose -> R.string.settings_appearance_rose
    }

/**
 * The five seed colors, each with its name under it, so that none is told by color alone. The
 * selected one morphs from a circle to a rounded square, shows a check and has its name in bold.
 * [description] says what a swatch sets, with the color's name as its one placeholder.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Seeds(description: Int, selected: SeedColor?, onSelect: (SeedColor) -> Unit) {
    val removed = rememberAnimationsRemoved()
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeedColor.entries.forEach { seed ->
            val on = seed == selected
            val corner: Dp by animateDpAsState(
                if (on) 16.dp else 28.dp,
                MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(removed),
                label = "seed corner",
            )
            val name = stringResource(seed.label)
            val spoken = stringResource(description, name)
            Column(
                Modifier
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(seed) })
                    .semantics { contentDescription = spoken },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(56.dp)
                        // The spring overshoots, so keep the radius valid.
                        .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                        .background(Color(ThemeSeed.valueOf(seed.name).argb)),
                    contentAlignment = Alignment.Center,
                ) {
                    // A themed disc keeps the check readable on every seed.
                    if (on) {
                        Box(
                            Modifier.size(28.dp).background(MaterialTheme.colorScheme.surface, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                Modifier.size(20.dp),
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                // The swatch's description already says the name.
                Text(
                    name,
                    Modifier.widthIn(min = 56.dp).clearAndSetSemantics {},
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (on) FontWeight.Bold else null,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
