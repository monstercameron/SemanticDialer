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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.components.PortraitView
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.PortraitCard
import dev.smartdialer.ui.data.PortraitType
import dev.smartdialer.ui.data.SampleData
import dev.smartdialer.ui.nav.LocalPaneInfo
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page
import dev.smartdialer.ui.nav.PaneRole

/** Everyone's portraits in one place. */
@Composable
internal fun PortraitGallery(navigator: Navigator, modifier: Modifier = Modifier) {
    val state = LocalAppState.current
    val pane = LocalPaneInfo.current
    val contacts = SampleData.contacts
    val withPicture = contacts.count { state.portraits.cardFor(it.name).type.isPicture }
    // No back arrow when this is the list beside its detail and the rail already leads away.
    val hideBack = pane.role == PaneRole.List && pane.hasRail

    BoxWithConstraints(modifier.fillMaxSize()) {
        val short = maxHeight < ShortPage
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            DialerTopBar(
                title = "Portraits",
                modifier = Modifier.widthIn(max = PageWidth).fillMaxWidth(),
                onBack = if (hideBack) null else ({ navigator.back() }),
                large = !short,
            )
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                modifier = Modifier.weight(1f).widthIn(max = PageWidth).fillMaxWidth(),
                contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        "$withPicture of ${contacts.size} people have a picture. Everyone else gets typography.",
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(contacts, key = { it.name }) { contact ->
                    PortraitTile(state.portraits.cardFor(contact.name)) {
                        state.person = contact.name
                        navigator.open(Page.PortraitEditor)
                    }
                }
            }
        }
    }
}

/** Whether the card shows a file of the person. None can be chosen until feature B5. */
private val PortraitType.isPicture: Boolean
    get() = when (this) {
        PortraitType.Typography, PortraitType.Preset -> false
    }

private val PortraitType.kindLabel: String
    get() = when (this) {
        PortraitType.Typography -> "Typography"
        PortraitType.Preset -> "Built-in"
    }

@Composable
private fun PortraitTile(card: PortraitCard, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else 28.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "tile corner",
    )
    Box(
        Modifier
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(corner.coerceAtLeast(0.dp)))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .clickable(interaction, LocalIndication.current, role = Role.Button, onClick = onClick),
    ) {
        // The label below already names the person.
        PortraitView(card, Modifier.fillMaxSize().clearAndSetSemantics {}, paused = true)
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
                .padding(start = 12.dp, top = 24.dp, end = 12.dp, bottom = 12.dp),
        ) {
            Text(
                card.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Text(
                card.type.kindLabel,
                style = MaterialTheme.typography.labelMedium,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}
