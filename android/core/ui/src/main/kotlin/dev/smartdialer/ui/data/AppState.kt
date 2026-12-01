package dev.smartdialer.ui.data

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import dev.smartdialer.designsystem.ThemeSettings

enum class AnswerStyle(val label: String) { Swipe("Swipe"), Tap("Single tap") }
enum class FavoritesLayout(val label: String) { Row("Scrolling row"), Grid("Grid") }
enum class InCallLayout(val label: String) { FourAcross("Four across"), LargePills("Large pills") }

/** All state of the UI stage. It lives in memory only. */
@Stable
class AppState {
    var theme by mutableStateOf(ThemeSettings())
    var answerStyle by mutableStateOf(AnswerStyle.Swipe)
    var favoritesLayout by mutableStateOf(FavoritesLayout.Row)
    var inCallLayout by mutableStateOf(InCallLayout.FourAcross)

    /** The person the current pages are about. */
    var person by mutableStateOf("Ada Okafor")
    var callId by mutableStateOf("ada")
    /** A number another app asked to dial, waiting for the keypad to take it. */
    var dialRequest by mutableStateOf<String?>(null)
    /** The record of the call that just ended, when it left notes to show. */
    var endedCallId by mutableStateOf<String?>(null)
    /** Ringtone and vibration pickers edit this person, or everyone when null. */
    var soundTarget by mutableStateOf<String?>(null)
    var patternId by mutableStateOf<String?>(null)
    var placeId by mutableStateOf<String?>(null)

    val calls = CallStore()
    val portraits = PortraitStore()
    val sounds = SoundStore()
    val places = PlaceStore()
}

val LocalAppState = staticCompositionLocalOf<AppState> { error("No AppState provided") }
