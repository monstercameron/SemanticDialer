package dev.smartdialer.feature.settings.gestures

import dev.smartdialer.domain.data.SettingsStore
import dev.smartdialer.feature.settings.common.SettingsViewModel
import dev.smartdialer.model.AnswerStyle
import dev.smartdialer.model.AppearanceSettings
import dev.smartdialer.model.GestureSettings
import kotlinx.coroutines.flow.StateFlow

/** The movement switches, and how a call is answered, which is kept with the appearance. */
internal class GesturesViewModel(
    private val gestureStore: SettingsStore<GestureSettings>,
    private val appearanceStore: SettingsStore<AppearanceSettings>,
) : SettingsViewModel() {
    val gestures: StateFlow<GestureSettings> = gestureStore.value
    val appearance: StateFlow<AppearanceSettings> = appearanceStore.value

    fun setFlipToSilence(on: Boolean) = save { gestureStore.update { it.copy(flipToSilence = on) } }

    fun setPocketProtection(on: Boolean) = save { gestureStore.update { it.copy(pocketProtection = on) } }

    fun setAnswerStyle(style: AnswerStyle) = save { appearanceStore.update { it.copy(answerStyle = style) } }
}
