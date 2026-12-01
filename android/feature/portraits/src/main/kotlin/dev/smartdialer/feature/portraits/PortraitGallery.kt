@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package dev.smartdialer.feature.portraits

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.PICTURE_SCRIM_ALPHA
import dev.smartdialer.model.PersonId
import dev.smartdialer.ui.a11y.orSnap
import dev.smartdialer.ui.a11y.rememberAnimationsRemoved
import dev.smartdialer.ui.components.DialerTopBar

/** Above a tile's words, where its dark ground fades in. */
private val NameFade = 24.dp

/** Everyone's portraits in one place. */
@Composable
internal fun PortraitGallery(
    state: GalleryState,
    pictures: PortraitPictures?,
    onBack: (() -> Unit)?,
    onOpen: (PersonId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val animationsRemoved = rememberAnimationsRemoved()
    BoxWithConstraints(modifier.fillMaxSize()) {
        val short = maxHeight < ShortPage
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DialerTopBar(
                title = stringResource(R.string.portraits_gallery_title),
                modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
                onBack = onBack,
                large = !short,
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f).widthIn(max = PageWidth).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.loading) {
                    item(span = { GridItemSpan(maxLineSpan) }) { Summary(state) }
                }
                items(state.entries, key = { it.portrait.person.value }) { entry ->
                    PortraitTile(entry, pictures, animationsRemoved) { onOpen(entry.portrait.person) }
                }
            }
        }
    }
}

@Composable
private fun Summary(state: GalleryState) {
    val total = state.entries.size
    val text = if (total == 0) {
        stringResource(R.string.portraits_gallery_empty)
    } else {
        stringResource(
            R.string.portraits_gallery_summary,
            pluralStringResource(R.plurals.portraits_gallery_pictured, state.pictured, state.pictured),
            pluralStringResource(R.plurals.portraits_gallery_people, total, total),
        )
    }
    Text(
        text,
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun PortraitTile(
    entry: GalleryEntry,
    pictures: PortraitPictures?,
    animationsRemoved: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>().orSnap(animationsRemoved),
        label = "tile corner",
    )
    Box(
        Modifier
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(
                interaction,
                LocalIndication.current,
                onClickLabel = stringResource(R.string.portraits_gallery_edit_action),
                role = Role.Button,
                onClick = onClick,
            ),
    ) {
        // The label below already names the person.
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            PortraitArtwork(entry.portrait, entry.name, pictures, Modifier.fillMaxSize())
        }
        // White on a dark fade, whatever the theme: the label lies on a picture.
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                // The fade ends above the words, so that they stay readable even on a white picture.
                .drawBehind {
                    val dark = Color.Black.copy(alpha = PICTURE_SCRIM_ALPHA)
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, dark), endY = NameFade.toPx()))
                }
                .padding(start = 12.dp, top = NameFade, end = 12.dp, bottom = 12.dp),
        ) {
            Text(
                entry.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Text(
                stringResource(entry.portrait.type.label),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}
