// What Android lets an ordinary default phone app know about TTY and real-time text, and the system
// screens where they are changed. The app asks Android: a page has no way to the phone of its own.

package dev.smartdialer.feature.settings.home

import androidx.compose.runtime.staticCompositionLocalOf

/** Whether the phone reports that it can do something. */
enum class Support { Yes, No, Unknown }

/**
 * What the phone reports. There is no TTY mode here: Android gives it only to apps built into the
 * system, and no app of this kind can change it.
 */
data class HearingState(val tty: Support = Support.Unknown, val rtt: Support = Support.Unknown)

/** A system screen to open. */
enum class HearingScreen { CallAccessibility, Accessibility }

interface HearingPhone {
    /** Asks the phone. Safe to call from the main thread. */
    suspend fun read(): HearingState

    /** Opens the system's [screen], or the nearest one there is. False when none opens. */
    fun open(screen: HearingScreen): Boolean
}

/** The real phone, provided by the app to its real pages. Without it Settings says nothing of it. */
val LocalHearingPhone = staticCompositionLocalOf<HearingPhone?> { null }
