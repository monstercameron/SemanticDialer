package dev.smartdialer.feature.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.ColorSource
import dev.smartdialer.designsystem.ColorStyle
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.designsystem.SeedColor
import dev.smartdialer.designsystem.ThemeMode
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.FilterChipRow
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.ToggleControl
import dev.smartdialer.ui.data.AnswerStyle
import dev.smartdialer.ui.data.FavoritesLayout
import dev.smartdialer.ui.data.InCallLayout
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.nav.Navigator

/** Theme and layout choices, with a preview that shows what the theme does. */
@Composable
internal fun AppearancePage(navigator: Navigator, modifier: Modifier) {
    val app = LocalAppState.current
    val theme = app.theme
    val chosen = theme.source == ColorSource.Seed

    SettingsScaffold("Appearance", navigator, modifier) {
        Labeled("Theme") {
            ConnectedChoice(
                ThemeMode.entries.map { it to it.label },
                theme.mode,
                { app.theme = app.theme.copy(mode = it) },
                Modifier.fillMaxWidth(),
            )
        }
        Labeled("Color source") {
            ConnectedChoice(
                ColorSource.entries.map { it to it.label },
                theme.source,
                { app.theme = app.theme.copy(source = it) },
                Modifier.fillMaxWidth(),
            )
        }
        // Picking a color or a style replaces the wallpaper colors.
        Labeled("Color") {
            Seeds("Color", theme.seed.takeIf { chosen }) {
                app.theme = app.theme.copy(source = ColorSource.Seed, seed = it)
            }
        }
        if (theme.style == ColorStyle.Cmf) {
            Labeled("Second color") {
                Seeds("Second color", theme.secondSeed.takeIf { chosen }) {
                    app.theme = app.theme.copy(source = ColorSource.Seed, secondSeed = it)
                }
            }
        }
        Footnote(
            if (chosen) {
                "Using your chosen color instead of the wallpaper."
            } else {
                "Colors follow your wallpaper. Picking a color or style replaces them."
            },
        )
        Labeled("Color style") {
            val pick = { style: ColorStyle -> app.theme = app.theme.copy(source = ColorSource.Seed, style = style) }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Five segments do not fit a narrow phone, so they become scrolling chips there.
                if (maxWidth >= 480.dp) {
                    ConnectedChoice(
                        ColorStyle.entries.map {
                            it to it.label
                        },
                        theme.style,
                        pick,
                        Modifier.fillMaxWidth(),
                    )
                } else {
                    FilterChipRow(
                        ColorStyle.entries.map { it.label },
                        theme.style.ordinal,
                        { pick(ColorStyle.entries[it]) },
                        Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Labeled("Favorites") {
            ConnectedChoice(
                FavoritesLayout.entries.map { it to it.label },
                app.favoritesLayout,
                { app.favoritesLayout = it },
                Modifier.fillMaxWidth(),
            )
        }
        Labeled("In-call buttons") {
            ConnectedChoice(
                InCallLayout.entries.map { it to it.label },
                app.inCallLayout,
                { app.inCallLayout = it },
                Modifier.fillMaxWidth(),
            )
        }
        Labeled("Answering calls") {
            ConnectedChoice(
                AnswerStyle.entries.map { it to it.label },
                app.answerStyle,
                { app.answerStyle = it },
                Modifier.fillMaxWidth(),
            )
        }
        Labeled("Color roles") { ColorRoles() }
        Labeled("Type scale") { TypeScale() }
        Labeled("Shapes in motion") { ShapeSamples() }
    }
}

/** The five seed colors. The selected one morphs from a circle to a rounded square. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Seeds(title: String, selected: SeedColor?, onSelect: (SeedColor) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeedColor.entries.forEach { seed ->
            val on = seed == selected
            val corner: Dp by animateDpAsState(
                if (on) 16.dp else 28.dp,
                MaterialTheme.motionScheme.fastSpatialSpec(),
                label = "seed corner",
            )
            Box(
                Modifier
                    .size(56.dp)
                    // The spring overshoots, so keep the radius valid.
                    .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
                    .background(Color(seed.argb))
                    .selectable(selected = on, role = Role.RadioButton, onClick = { onSelect(seed) })
                    .semantics { contentDescription = "$title: ${seed.label}" },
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
        }
    }
}

private data class ColorRole(val name: String, val color: Color, val content: Color)

@Composable
private fun ColorRoles() {
    val c = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val roles = listOf(
        ColorRole("Primary", c.primary, c.onPrimary),
        ColorRole("Primary container", c.primaryContainer, c.onPrimaryContainer),
        ColorRole("Secondary", c.secondary, c.onSecondary),
        ColorRole("Secondary container", c.secondaryContainer, c.onSecondaryContainer),
        ColorRole("Tertiary", c.tertiary, c.onTertiary),
        ColorRole("Tertiary container", c.tertiaryContainer, c.onTertiaryContainer),
        ColorRole("Error", c.error, c.onError),
        ColorRole("Error container", c.errorContainer, c.onErrorContainer),
        ColorRole("Surface", c.surface, c.onSurface),
        ColorRole("Surface container high", c.surfaceContainerHigh, c.onSurfaceVariant),
        ColorRole("Answer", call.call, call.onCall),
        ColorRole("Warning", call.warnContainer, call.onWarnContainer),
    )
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        roles.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                pair.forEach { role ->
                    Box(
                        Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .background(role.color, MaterialTheme.shapes.extraSmall)
                            .border(1.dp, c.outlineVariant, MaterialTheme.shapes.extraSmall)
                            .padding(12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Text(role.name, color = role.content, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun TypeScale() {
    val t = MaterialTheme.typography
    val styles = listOf(
        "Display small" to t.displaySmall,
        "Headline medium" to t.headlineMedium,
        "Title large" to t.titleLarge,
        "Title medium" to t.titleMedium,
        "Body large" to t.bodyLarge,
        "Body medium" to t.bodyMedium,
        "Label large" to t.labelLarge,
        "Label small" to t.labelSmall,
    )
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceBright, MaterialTheme.shapes.large)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        styles.forEach { (name, style) ->
            Text("$name · ${style.fontSize.value.toInt()}", style = style, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Live controls to press: nothing here makes a call or changes a setting. */
@Composable
private fun ShapeSamples() {
    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(true) }
    var held by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionButton("Filled", onClick = {}, style = ActionStyle.Filled, size = ActionSize.Medium)
            ActionButton("Tonal", onClick = {}, size = ActionSize.Medium)
            ActionButton("Answer", onClick = {
            }, icon = Icons.Rounded.Call, style = ActionStyle.Call, size = ActionSize.Medium)
            ActionButton("Decline", onClick = {
            }, icon = Icons.Rounded.CallEnd, style = ActionStyle.End, size = ActionSize.Medium)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleControl(Icons.Rounded.MicOff, "Mute", muted, { muted = !muted }, Modifier.weight(1f))
            ToggleControl(Icons.AutoMirrored.Rounded.VolumeUp, "Speaker", speaker, {
                speaker = !speaker
            }, Modifier.weight(1f))
            ToggleControl(Icons.Rounded.Pause, "Hold", held, { held = !held }, Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingShape() }
    }
}
