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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material3.AssistChip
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.smartdialer.designsystem.LocalCallColors
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.data.ConsentAction

private fun script(action: ConsentAction) =
    if (action == ConsentAction.Announce) "Just so you know, I’m recording this call."
    else "I’d like to record this call. Is that okay?"

/** What recording is doing on this call, with the buttons that note consent. */
@Composable
internal fun ConsentCard(
    recording: Recording,
    speaksNotice: Boolean,
    size: CallSize,
    onRules: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val state = recording.state
    when {
        !recording.allowed -> ConsentStatus(
            "Not recording", recording.decision.why, size, modifier, icon = Icons.Rounded.MicOff,
        ) { RulesButton(onRules) }

        state.answer == ConsentAnswer.Declined && !recording.consented -> ConsentStatus(
            "They declined", "Not recording", size, modifier, icon = Icons.Rounded.MicOff,
        ) { AssistChip(onClick = recording::askAgain, label = { Text("Ask again") }) }

        recording.consented -> {
            val detail = when {
                recording.action == ConsentAction.Quiet -> "no notice set for this call"
                state.answer == ConsentAnswer.Agreed -> "they agreed"
                else -> "notice given"
            }
            val on = recording.recording
            ConsentStatus(
                if (on) "Recording" else "Recording stopped", detail, size, modifier,
                icon = if (on) null else Icons.Rounded.PauseCircle,
                color = if (on) colors.errorContainer else colors.surfaceBright,
                contentColor = if (on) colors.onErrorContainer else colors.onSurface,
            ) { RulesButton(onRules) }
        }

        else -> ConsentQuestion(recording, speaksNotice, size, onRules, modifier)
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
            if (icon != null) Icon(icon, contentDescription = null)
            else Box(Modifier.size(10.dp).background(contentColor, CircleShape))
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

@Composable
private fun ConsentQuestion(
    recording: Recording,
    speaksNotice: Boolean,
    size: CallSize,
    onRules: () -> Unit,
    modifier: Modifier,
) {
    val warn = LocalCallColors.current
    val ask = recording.action != ConsentAction.Announce
    Surface(
        modifier.fillMaxWidth().semantics { contentDescription = "Recording consent" },
        shape = RoundedCornerShape(20.dp),
        color = warn.warnContainer,
        contentColor = warn.onWarnContainer,
    ) {
        Column(
            Modifier.padding(horizontal = 14.dp, vertical = if (size.tight) 4.dp else 10.dp),
            verticalArrangement = Arrangement.spacedBy(if (size.tight) 2.dp else 6.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Campaign, contentDescription = null)
                Column(Modifier.weight(1f)) {
                    Text(
                        if (speaksNotice) "The phone would say" else "Say this first",
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    )
                    Text("“${script(recording.action)}”", style = MaterialTheme.typography.bodySmall)
                }
                RulesButton(onRules)
            }
            if (!size.tight) {
                Text("${recording.decision.why}. Not recording yet.", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ask) {
                    ActionButton(
                        "They declined", recording::decline, Modifier.weight(1f),
                        icon = Icons.Rounded.Close,
                    )
                    ActionButton(
                        "They agreed",
                        {
                            recording.answer(
                                ConsentAnswer.Agreed,
                                if (speaksNotice) "Asked by the phone; they agreed" else "Asked; they agreed",
                            )
                        },
                        Modifier.weight(1f), icon = Icons.Rounded.Check, style = ActionStyle.Filled,
                    )
                } else {
                    ActionButton(
                        if (speaksNotice) "Play notice and record" else "I told them",
                        {
                            recording.answer(
                                ConsentAnswer.Told,
                                if (speaksNotice) "Notice played by the phone" else "Notice given",
                            )
                        },
                        Modifier.weight(1f), icon = Icons.Rounded.Check, style = ActionStyle.Filled,
                    )
                }
            }
        }
    }
}
