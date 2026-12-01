package dev.smartdialer.feature.places

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalHospital
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.DialerTopBar
import dev.smartdialer.ui.nav.Navigator

/** The values [dev.smartdialer.ui.data.Place.kind] can take, with the icon and spoken name of each. */
internal enum class PlaceKind(val id: String, val label: String, val icon: ImageVector) {
    Home("home", "Home", Icons.Outlined.Home),
    Work("work", "Work", Icons.Outlined.Work),
    Gym("gym", "Gym", Icons.Outlined.FitnessCenter),
    School("school", "School", Icons.Outlined.School),
    Hospital("hospital", "Hospital", Icons.Outlined.LocalHospital),
    Flight("flight", "Flight", Icons.Outlined.Flight),
    Travel("travel", "Travel", Icons.Outlined.TravelExplore),
    Other("other", "Other place", Icons.Outlined.LocationOn),
}

internal fun placeIcon(kind: String): ImageVector =
    (PlaceKind.entries.firstOrNull { it.id == kind } ?: PlaceKind.Other).icon

/** Top bar over a scrolling column that stays readable on wide panes. */
@Composable
internal fun PageColumn(
    title: String,
    navigator: Navigator,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize()) {
        val back: (() -> Unit)? = if (navigator.canGoBack) ({ navigator.back() }) else null
        DialerTopBar(title, onBack = back)
        Box(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                Modifier.widthIn(max = 632.dp).fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
}

@Composable
internal fun Footnote(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
        textAlign = TextAlign.Center,
    )
}
