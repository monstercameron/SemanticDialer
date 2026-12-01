package dev.smartdialer.feature.calls

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.ui.data.RECORDING_NOTICE

/** What recording is doing on this call. There is nothing to tap: the app gives the notice itself. */
@Composable
internal fun ConsentCard(recording: Recording, size: CallSize, onRules: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    when {
        !recording.allowed -> ConsentStatus(
            "Not recording",
            recording.decision.why,
            size,
            modifier,
            icon = Icons.Rounded.MicOff,
        ) { RulesButton(onRules) }

        recording.telling -> {
            val warn = LocalCallColors.current
            ConsentStatus(
                "Telling them",
                if (size.tight) "Recording starts after the notice." else "“$RECORDING_NOTICE” Not recording yet.",
                size,
                modifier,
                icon = Icons.Rounded.Campaign,
                color = warn.warnContainer,
                contentColor = warn.onWarnContainer,
            ) { RulesButton(onRules) }
        }

        !recording.consented -> ConsentStatus(
            "Not recording",
            "Stopped before the notice finished",
            size,
            modifier,
            icon = Icons.Rounded.MicOff,
        ) { RulesButton(onRules) }

        else -> {
            val on = recording.recording
            ConsentStatus(
                if (on) "Recording" else "Recording stopped",
                if (recording.state.told) "notice given; they stayed on the line" else "no notice set for this call",
                size,
                modifier,
                icon = if (on) null else Icons.Rounded.PauseCircle,
                color = if (on) colors.errorContainer else colors.surfaceBright,
                contentColor = if (on) colors.onErrorContainer else colors.onSurface,
            ) { RulesButton(onRules) }
        }
    }
}

/** One line about recording: a red dot while recording, otherwise [icon]. */
@Composable
internal fun ConsentStatus(
    title: String,
    detail: String,
    size: CallSize,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = MaterialTheme.colorScheme.surfaceBright,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
    trailing: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = color,
        contentColor = contentColor,
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = if (size.tight) 0.dp else 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null)
            } else {
                Box(Modifier.size(10.dp).background(contentColor, CircleShape))
            }
            Column(
                Modifier.weight(1f).padding(vertical = 6.dp)
                    .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Text(detail, style = MaterialTheme.typography.bodySmall)
            }
            trailing?.invoke()
        }
    }
}

@Composable
private fun RulesButton(onClick: () -> Unit) {
    IconButton(onClick) { Icon(Icons.Rounded.Info, contentDescription = "Why? Open recording rules") }
}
