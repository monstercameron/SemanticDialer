package dev.smartdialer.designsystem

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Answer green and warning amber: custom colors harmonized with the seed. */
@Immutable
data class CallColors(
    val call: Color,
    val onCall: Color,
    val callContainer: Color,
    val onCallContainer: Color,
    val warn: Color,
    val onWarn: Color,
    val warnContainer: Color,
    val onWarnContainer: Color,
)

internal fun schemeKey(style: ColorStyle, seed: SeedColor, second: SeedColor, dark: Boolean): String {
    val colors = if (style == ColorStyle.Cmf) "${seed.name}-${second.name}" else seed.name
    return "${style.key}-${colors.lowercase()}-${if (dark) "dark" else "light"}"
}

private fun lookup(key: String): (String) -> Color {
    val packed = requireNotNull(GeneratedColors.schemes[key]) { "No generated scheme $key" }
    return { role ->
        val index = GeneratedColors.roles.indexOf(role)
        require(index >= 0) { "No role $role" }
        Color(0xFF000000 or packed.substring(index * 6, index * 6 + 6).toLong(16))
    }
}

internal fun generatedScheme(key: String, dark: Boolean): ColorScheme {
    val c = lookup(key)
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c("primary"),
        onPrimary = c("on-primary"),
        primaryContainer = c("primary-container"),
        onPrimaryContainer = c("on-primary-container"),
        inversePrimary = c("inverse-primary"),
        secondary = c("secondary"),
        onSecondary = c("on-secondary"),
        secondaryContainer = c("secondary-container"),
        onSecondaryContainer = c("on-secondary-container"),
        tertiary = c("tertiary"),
        onTertiary = c("on-tertiary"),
        tertiaryContainer = c("tertiary-container"),
        onTertiaryContainer = c("on-tertiary-container"),
        background = c("background"),
        onBackground = c("on-background"),
        surface = c("surface"),
        onSurface = c("on-surface"),
        onSurfaceVariant = c("on-surface-variant"),
        inverseSurface = c("inverse-surface"),
        inverseOnSurface = c("inverse-on-surface"),
        error = c("error"),
        onError = c("on-error"),
        errorContainer = c("error-container"),
        onErrorContainer = c("on-error-container"),
        outline = c("outline"),
        outlineVariant = c("outline-variant"),
        surfaceBright = c("surface-bright"),
        surfaceDim = c("surface-dim"),
        surfaceContainer = c("surface-container"),
        surfaceContainerHigh = c("surface-container-high"),
        surfaceContainerHighest = c("surface-container-highest"),
        surfaceContainerLow = c("surface-container-low"),
        surfaceContainerLowest = c("surface-container-lowest"),
        primaryFixed = c("primary-fixed"),
        primaryFixedDim = c("primary-fixed-dim"),
        onPrimaryFixed = c("on-primary-fixed"),
        onPrimaryFixedVariant = c("on-primary-fixed-variant"),
        secondaryFixed = c("secondary-fixed"),
        secondaryFixedDim = c("secondary-fixed-dim"),
        onSecondaryFixed = c("on-secondary-fixed"),
        onSecondaryFixedVariant = c("on-secondary-fixed-variant"),
        tertiaryFixed = c("tertiary-fixed"),
        tertiaryFixedDim = c("tertiary-fixed-dim"),
        onTertiaryFixed = c("on-tertiary-fixed"),
        onTertiaryFixedVariant = c("on-tertiary-fixed-variant"),
        surfaceVariant = c("surface-container-highest"),
        surfaceTint = c("primary"),
        scrim = Color.Black,
    )
}

internal fun callColors(key: String): CallColors {
    val c = lookup(key)
    return CallColors(
        c("call"),
        c("on-call"),
        c("call-container"),
        c("on-call-container"),
        c("warn"),
        c("on-warn"),
        c("warn-container"),
        c("on-warn-container"),
    )
}
