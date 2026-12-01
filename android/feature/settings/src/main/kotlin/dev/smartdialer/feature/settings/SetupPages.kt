package dev.smartdialer.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Gavel
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonChecked
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Voicemail
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import dev.smartdialer.ui.components.ActionButton
import dev.smartdialer.ui.components.ActionSize
import dev.smartdialer.ui.components.ActionStyle
import dev.smartdialer.ui.components.Banner
import dev.smartdialer.ui.components.ListRow
import dev.smartdialer.ui.components.SegmentedGroup
import dev.smartdialer.ui.data.UnknownCallers
import dev.smartdialer.ui.nav.Navigator
import dev.smartdialer.ui.nav.Page

@Composable
private fun Done() {
    Icon(Icons.Rounded.CheckCircle, contentDescription = "Ready", tint = MaterialTheme.colorScheme.primary)
}

@Composable
internal fun SetupPage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    SettingsScaffold("Set up", navigator, modifier) {
        Banner(
            "No internet permission. Calls, recordings and transcripts stay on this phone.",
            Icons.Rounded.Shield,
            Modifier.padding(bottom = BlockGap),
        )
        SegmentedGroup(title = "Needed to make calls") {
            ListRow("Default phone app", supporting = "Done", icon = Icons.Rounded.Call, trailing = { Done() })
            ListRow("Contacts and call log", supporting = "Allowed", icon = Icons.Rounded.Contacts, trailing = {
                Done()
            })
            ListRow("Notifications", supporting = "Allowed", icon = Icons.Rounded.Notifications, trailing = { Done() })
        }
        SegmentedGroup(title = "Needed for the assistant") {
            ListRow(
                "Shizuku",
                supporting = if (state.shizukuRunning) "Running (simulated)" else "Not running since the last restart",
                icon = Icons.Rounded.Terminal,
                trailing = {
                    if (state.shizukuRunning) {
                        Done()
                    } else {
                        Icon(
                            Icons.Rounded.Error,
                            contentDescription = "Needs attention",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                },
            )
            ListRow(
                "Call audio test",
                supporting = if (state.audioTested) "Sample result: passed. No audio was used." else "Not tested yet",
                icon = Icons.Rounded.GraphicEq,
                trailing = { if (state.audioTested) Done() else Chevron() },
                onClick = { state.audioTested = true },
            )
            ListRow(
                "Speech models",
                supporting = if (state.speechModelImported) "Sample import (simulated)" else "Not imported",
                icon = Icons.Rounded.Download,
                trailing = { Chevron() },
                onClick = { navigator.open(Page.OfflineData) },
            )
        }
        Column(Modifier.padding(bottom = BlockGap), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionButton(
                "Open Shizuku",
                onClick = { state.shizukuRunning = true },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Rounded.PlayArrow,
                style = ActionStyle.Filled,
                size = ActionSize.Medium,
            )
            ActionButton(
                "Skip, just make calls",
                onClick = { navigator.switchTab(Page.Home) },
                modifier = Modifier.fillMaxWidth(),
                size = ActionSize.Medium,
            )
        }
        Footnote("Sample status, for layout only.")
    }
}

@Composable
internal fun SettingsHomePage(navigator: Navigator, modifier: Modifier) {
    val state = rememberSettingsState()
    val screening = "Unknown callers: " + when (state.unknownCallers) {
        UnknownCallers.Screen -> "screen automatically"
        UnknownCallers.Ask -> "ask me"
        UnknownCallers.Ring -> "ring"
    }
    val message = when {
        state.messageOnMissed && state.messageOnDeclined -> "On for missed and declined calls"
        state.messageOnMissed -> "On for missed calls"
        state.messageOnDeclined -> "On for declined calls"
        else -> "Off"
    }
    val recording = when {
        state.recordUnknown && state.recordContacts -> "All calls"
        state.recordContacts -> "All contacts"
        state.recordUnknown -> "Unknown numbers"
        state.recordSelected.isNotEmpty() -> "Selected contacts"
        else -> "Not automatic"
    }

    SettingsScaffold("Settings", navigator, modifier, large = true) {
        SegmentedGroup(title = "Calls") {
            LinkRow(navigator, Page.ScreeningSettings, "Call screening", Icons.Rounded.SupportAgent, screening)
            LinkRow(navigator, Page.TakeMessage, "Take a message", Icons.Rounded.Voicemail, message)
            LinkRow(navigator, Page.RecordingSettings, "Call recording", Icons.Rounded.RadioButtonChecked, recording)
            LinkRow(
                navigator,
                Page.RecordingRules,
                "Recording rules by location",
                Icons.Rounded.Gavel,
                "Notice and consent",
            )
            LinkRow(navigator, Page.Blocking, "Spam and blocking", Icons.Rounded.Block, "${state.ruleCount} rules")
        }
        SegmentedGroup(title = "Phone") {
            LinkRow(navigator, Page.Places, "Places and tags", Icons.Rounded.LocationOn, "Tag calls by where you were")
            LinkRow(
                navigator,
                Page.Sounds,
                "Sounds and vibration",
                Icons.Rounded.NotificationsActive,
                "Ringtones, melodies, per person",
            )
            LinkRow(navigator, Page.Gestures, "Gestures", Icons.Rounded.ScreenRotation, "Flip to silence, answer style")
            LinkRow(
                navigator,
                Page.Portraits,
                "Portraits",
                Icons.Rounded.PhotoLibrary,
                "Photos, GIFs and videos for people",
            )
            LinkRow(navigator, Page.Appearance, "Appearance", Icons.Rounded.Palette, "Theme and favorites")
        }
        SegmentedGroup(title = "System") {
            LinkRow(navigator, Page.OfflineData, "Offline data", Icons.Rounded.Download, "Spam lists and speech models")
            LinkRow(navigator, Page.Setup, "Setup status", Icons.Rounded.CheckCircle, null)
        }
    }
}

@Composable
private fun LinkRow(navigator: Navigator, page: Page, title: String, icon: ImageVector, supporting: String?) {
    ListRow(title, supporting = supporting, icon = icon, trailing = { Chevron() }, onClick = { navigator.open(page) })
}
