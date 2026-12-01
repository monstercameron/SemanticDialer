package dev.smartdialer.feature.everyday

import androidx.compose.runtime.staticCompositionLocalOf

/** What became of a request made on the keypad. */
sealed interface DialAnswer {
    /** A real call is on its way, and the number is finished with. */
    data object Placed : DialAnswer

    /** The number stays on the keypad. [message], if there is one, says why. */
    data class Stayed(val message: String? = null) : DialAnswer

    /** Calls cannot be placed, so only the sample preview can be shown. [reason] says why. */
    data class Preview(val reason: String? = null) : DialAnswer
}

/**
 * The real phone, as the keypad of a sample page reaches it: the app still starts on sample data,
 * whose telecom gateway only pretends, and a number typed there must still be able to be called. A
 * keypad showing the user's own data uses its telecom gateway and never this. The app provides the
 * implementation that places real calls and keeps the emergency call rules.
 */
interface KeypadDialer {
    /** Calls [number] as typed. */
    fun call(number: String): DialAnswer

    /** Calls the carrier's voicemail. */
    fun voicemail(): DialAnswer
}

/** Used where nothing can place calls, such as design previews. */
private object PreviewDialer : KeypadDialer {
    override fun call(number: String): DialAnswer = DialAnswer.Preview()

    override fun voicemail(): DialAnswer = DialAnswer.Preview()
}

/** The dialer behind the sample keypad's Call button and voicemail key. */
val LocalKeypadDialer = staticCompositionLocalOf<KeypadDialer> { PreviewDialer }
