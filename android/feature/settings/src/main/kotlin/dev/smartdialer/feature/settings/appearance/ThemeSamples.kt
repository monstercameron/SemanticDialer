// What the chosen theme looks like. Nothing here makes a call or changes a setting.

package dev.smartdialer.feature.settings.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Pause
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.feature.settings.R
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.LoadingShape
import dev.smartdialer.ui.components.ToggleControl
import java.text.NumberFormat

private data class ColorRole(val name: Int, val color: Color, val content: Color)

@Composable
internal fun ColorRoles() {
    val c = MaterialTheme.colorScheme
    val call = LocalCallColors.current
    val roles = listOf(
        ColorRole(R.string.settings_appearance_role_primary, c.primary, c.onPrimary),
        ColorRole(R.string.settings_appearance_role_primary_container, c.primaryContainer, c.onPrimaryContainer),
        ColorRole(R.string.settings_appearance_role_secondary, c.secondary, c.onSecondary),
        ColorRole(R.string.settings_appearance_role_secondary_container, c.secondaryContainer, c.onSecondaryContainer),
        ColorRole(R.string.settings_appearance_role_tertiary, c.tertiary, c.onTertiary),
        ColorRole(R.string.settings_appearance_role_tertiary_container, c.tertiaryContainer, c.onTertiaryContainer),
        ColorRole(R.string.settings_appearance_role_error, c.error, c.onError),
        ColorRole(R.string.settings_appearance_role_error_container, c.errorContainer, c.onErrorContainer),
        ColorRole(R.string.settings_appearance_role_surface, c.surface, c.onSurface),
        ColorRole(R.string.settings_appearance_role_surface_high, c.surfaceContainerHigh, c.onSurfaceVariant),
        ColorRole(R.string.settings_appearance_role_answer, call.call, call.onCall),
        ColorRole(R.string.settings_appearance_role_warning, call.warnContainer, call.onWarnContainer),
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
                        Text(
                            stringResource(role.name),
                            color = role.content,
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TypeScale() {
    val t = MaterialTheme.typography
    val styles = listOf(
        R.string.settings_appearance_type_display_small to t.displaySmall,
        R.string.settings_appearance_type_headline_medium to t.headlineMedium,
        R.string.settings_appearance_type_title_large to t.titleLarge,
        R.string.settings_appearance_type_title_medium to t.titleMedium,
        R.string.settings_appearance_type_body_large to t.bodyLarge,
        R.string.settings_appearance_type_body_medium to t.bodyMedium,
        R.string.settings_appearance_type_label_large to t.labelLarge,
        R.string.settings_appearance_type_label_small to t.labelSmall,
    )
    val numbers = NumberFormat.getIntegerInstance(LocalConfiguration.current.locales[0])
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceBright, MaterialTheme.shapes.large)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        styles.forEach { (name, style) ->
            Text(
                stringResource(
                    R.string.settings_appearance_type_sample,
                    stringResource(name),
                    numbers.format(style.fontSize.value.toInt()),
                ),
                style = style,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** Live controls to press. */
@Composable
internal fun ShapeSamples() {
    var muted by remember { mutableStateOf(false) }
    var speaker by remember { mutableStateOf(true) }
    var held by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Sample(R.string.settings_appearance_sample_filled, ActionStyle.Filled)
            Sample(R.string.settings_appearance_sample_tonal, ActionStyle.Tonal)
            ActionButton(
                stringResource(R.string.settings_appearance_sample_answer),
                onClick = {},
                icon = Icons.Rounded.Call,
                style = ActionStyle.Call,
                size = ActionSize.Medium,
            )
            ActionButton(
                stringResource(R.string.settings_appearance_sample_decline),
                onClick = {},
                icon = Icons.Rounded.CallEnd,
                style = ActionStyle.End,
                size = ActionSize.Medium,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToggleControl(
                Icons.Rounded.MicOff,
                stringResource(R.string.settings_appearance_sample_mute),
                muted,
                { muted = !muted },
                Modifier.weight(1f),
            )
            ToggleControl(
                Icons.AutoMirrored.Rounded.VolumeUp,
                stringResource(R.string.settings_appearance_sample_speaker),
                speaker,
                { speaker = !speaker },
                Modifier.weight(1f),
            )
            ToggleControl(
                Icons.Rounded.Pause,
                stringResource(R.string.settings_appearance_sample_hold),
                held,
                { held = !held },
                Modifier.weight(1f),
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { LoadingShape() }
    }
}

@Composable
private fun Sample(label: Int, style: ActionStyle) {
    ActionButton(stringResource(label), onClick = {}, style = style, size = ActionSize.Medium)
}
