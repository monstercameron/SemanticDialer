@file:OptIn(ExperimentalLayoutApi::class)

package dev.smartdialer.feature.portraits

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Avatar
import dev.smartdialer.ui.components.ConnectedChoice
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.components.SwitchRow
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

private val PreviewHeight = 340.dp

/** One screen the portrait has to fit; [ratio] is its width divided by its height. */
private class ScreenShape(val title: String, val ratio: Float)

private val screenShapes = listOf(
    ScreenShape("Phone", 1272f / 2772f),
    ScreenShape("Fold closed", 1248f / 1972f),
    ScreenShape("Fold open", 2448f / 1848f),
)

/** Changes the portrait of the person the app is looking at. Every change is saved at once. */
@Composable
internal fun PortraitEditor(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val person = state.person
    val store = state.portraits
    val card = store.cardFor(person)
    val typography = card.type == PortraitType.Typography
    val save: (PortraitCard) -> Unit = store::save

    BoxWithConstraints(modifier.fillMaxSize()) {
        // On a short page the preview gives up height so the controls are close below it.
        val previewHeight = if (maxHeight < ShortPage) {
            (maxHeight - 120.dp).coerceIn(160.dp, PreviewHeight)
        } else {
            PreviewHeight
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DialerTopBar(
                title = "${firstName(person)}’s portrait",
                modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
                onBack = { navigator.back() },
            )
            // Another person starts at the top again.
            key(person) {
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(
                        Modifier
                            .widthIn(max = PageWidth)
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                    ) {
                        Preview(card, previewHeight, Modifier.align(Alignment.CenterHorizontally))

                        SectionLabel("How it crops")
                        CropShapes(card)

                        ActionButton(
                            text = "Choose photo, GIF or video",
                            onClick = {},
                            modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                            icon = Icons.Rounded.AddPhotoAlternate,
                            style = ActionStyle.Filled,
                            size = ActionSize.Medium,
                            enabled = false,
                        )
                        Footnote("Your own photos, GIFs and videos are not available yet. They come in a later update.")

                        SectionLabel(if (typography) "Typography" else "Or typography, no picture needed")
                        // A preset replaced the person's own color, so typography starts from it again.
                        val typeSeed = if (typography) card.seed else store.defaultFor(person).seed
                        LayoutChoices(card, typeSeed) { layout ->
                            save(card.copy(type = PortraitType.Typography, layout = layout, seed = typeSeed))
                        }
                        if (typography) {
                            SeedChoices(card.seed) { save(card.copy(seed = it)) }
                        }

                        SectionLabel("Or a built-in background")
                        PresetChoices(if (typography) null else card.preset) { preset ->
                            save(card.copy(type = PortraitType.Preset, preset = preset, seed = preset.seed))
                        }

                        SectionLabel(if (typography) "Letter style" else "Name")
                        ConnectedChoice(
                            choices = listOf(0 to "Wide", 1 to "Bold", 2 to "Light"),
                            selected = card.letterStyle,
                            onSelect = { save(card.copy(letterStyle = it)) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (!typography) {
                            ConnectedChoice(
                                choices = listOf(false to "Top", true to "Bottom"),
                                selected = card.nameAtBottom,
                                onSelect = { save(card.copy(nameAtBottom = it)) },
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            )
                        }

                        SegmentedGroup(Modifier.fillMaxWidth().padding(top = 20.dp), title = "When they call") {
                            SwitchRow(
                                title = "Full screen while using the phone",
                                checked = card.fullScreen,
                                onCheckedChange = { save(card.copy(fullScreen = it)) },
                                supporting = "Otherwise a banner appears",
                                icon = Icons.Rounded.Fullscreen,
                            )
                            SwitchRow(
                                title = "Match call colors to the portrait",
                                checked = card.matchColors,
                                onCheckedChange = { save(card.copy(matchColors = it)) },
                                icon = Icons.Rounded.Palette,
                            )
                            SwitchRow(
                                title = "Keep it behind the call",
                                checked = card.keepDuringCall,
                                onCheckedChange = { save(card.copy(keepDuringCall = it)) },
                                icon = Icons.Rounded.Call,
                            )
                        }

                        FlowRow(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ActionButton(
                                text = "Preview call",
                                onClick = { navigator.open(Page.IncomingPortrait) },
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.Visibility,
                                size = ActionSize.Medium,
                            )
                            ActionButton(
                                text = "Contact",
                                onClick = { navigator.open(Page.Contact) },
                                modifier = Modifier.weight(1f),
                                icon = Icons.Rounded.Person,
                                size = ActionSize.Medium,
                            )
                            if (store.isCustom(person)) {
                                ActionButton(
                                    text = "Reset",
                                    onClick = { store.reset(person) },
                                    modifier = Modifier.weight(1f),
                                    icon = Icons.Rounded.RestartAlt,
                                    size = ActionSize.Medium,
                                )
                            }
                        }

                        Row(
                            Modifier.fillMaxWidth().padding(top = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Avatar(person, size = 56.dp)
                            Text(
                                "Contact picture",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun firstName(name: String): String = name.substringBefore(' ')

/** The portrait in the shape of this window, as large as [maxHeight] and the page width allow. */
@Composable
private fun Preview(card: PortraitCard, maxHeight: Dp, modifier: Modifier = Modifier) {
    val window = LocalWindowInfo.current.containerSize
    val ratio = if (window.width > 0 && window.height > 0) window.width.toFloat() / window.height else 0.46f
    val description = "Preview of ${firstName(card.name)}’s portrait"
    BoxWithConstraints(
        modifier
            .widthIn(max = maxHeight * ratio)
            .fillMaxWidth()
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(28.dp))
            .clearAndSetSemantics { contentDescription = description },
    ) {
        PortraitView(card, Modifier.fillMaxSize())
        // Typography artwork already is the name.
        if (card.type != PortraitType.Typography) {
            PreviewName(
                card,
                width = this.maxWidth,
                modifier = Modifier
                    .align(if (card.nameAtBottom) Alignment.BottomCenter else Alignment.TopCenter)
                    .padding(start = 8.dp, top = 20.dp, end = 8.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun PreviewName(card: PortraitCard, width: Dp, modifier: Modifier = Modifier) {
    val size = with(LocalDensity.current) { min(40.dp, width * 0.15f).toSp() }
    val weight = when (card.letterStyle) {
        0 -> FontWeight.ExtraBold
        1 -> FontWeight.Black
        else -> FontWeight.ExtraLight
    }
    // Wide letters are stretched and bold ones narrowed.
    val stretch = when (card.letterStyle) {
        0 -> 1.2f
        1 -> 0.75f
        else -> 1f
    }
    val name = firstName(card.name)
    Text(
        if (card.letterStyle == 0) name.uppercase() else name,
        modifier = modifier.fillMaxWidth(),
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        style = MaterialTheme.typography.displaySmall.copy(
            fontSize = size,
            lineHeight = size * 1.05f,
            fontWeight = weight,
            textGeometricTransform = TextGeometricTransform(scaleX = stretch),
            shadow = Shadow(Color.Black.copy(alpha = 0.55f), Offset(0f, 4f), blurRadius = 28f),
        ),
    )
}

/** How the portrait is cut on the phone and on both screens of the fold. */
@Composable
private fun CropShapes(card: PortraitCard) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.Bottom,
    ) {
        screenShapes.forEach { shape ->
            Column(
                Modifier.semantics(mergeDescendants = true) {},
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .size(width = 96.dp * shape.ratio, height = 96.dp)
                        .clip(RoundedCornerShape(8.dp)),
                ) {
                    PortraitView(card, Modifier.fillMaxSize().clearAndSetSemantics {}, paused = true)
                }
                Text(
                    shape.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        modifier = Modifier
            .padding(start = 8.dp, top = 20.dp, end = 8.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun Footnote(text: String) {
    Text(
        text,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(top = 8.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
