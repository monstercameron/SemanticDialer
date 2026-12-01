// The shared portrait components still draw core:ui's PortraitCard (ARCHITECTURE.md wave 7b). This
// is the one place that makes one from the model.

package dev.smartdialer.feature.calls.ui

import dev.smartdialer.model.Portrait
import dev.smartdialer.model.PortraitType
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PresetArt
import dev.smartdialer.ui.data.TypeLayout
import dev.smartdialer.ui.data.PortraitType as CardType

/**
 * [name]'s portrait as the portrait components take it. They draw no files: a file portrait shows as
 * typography unless the app draws it.
 */
internal fun Portrait.toCard(name: String): PortraitCard = PortraitCard(
    name = name,
    type = if (type == PortraitType.Preset) CardType.Preset else CardType.Typography,
    layout = TypeLayout.valueOf(layout.name),
    seed = seedColor,
    preset = PresetArt.valueOf(preset.name),
    letterStyle = letterStyle.ordinal,
    nameAtBottom = nameAtBottom,
    matchColors = matchColors,
    keepDuringCall = keepDuringCall,
    fullScreen = fullScreen,
)
