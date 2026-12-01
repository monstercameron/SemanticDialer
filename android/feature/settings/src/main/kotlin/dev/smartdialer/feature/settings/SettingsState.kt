package dev.smartdialer.feature.settings

import androidx.compose.runtime.Composable
import dev.smartdialer.ui.data.LocalAppState
import dev.smartdialer.ui.data.SettingsState

internal val replyButtons =
    listOf("Who is this?", "Is it urgent?", "I’ll call you back", "Please leave a message", "Report spam")

@Composable
internal fun rememberSettingsState(): SettingsState = LocalAppState.current.settings
