package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** The day something in the sample happened, mostly counted back from today. */
sealed interface SampleDay {
    /** [days] before today; zero is today. */
    data class Ago(val days: Int) : SampleDay

    /** The latest such day of the week that is at least two days ago. */
    data class Last(val weekday: DayOfWeek) : SampleDay

    data class On(val date: LocalDate) : SampleDay

    companion object {
        val Today = Ago(0)
        val Yesterday = Ago(1)
    }
}

/** When something in the sample happened, as values that screens format in the app's language. */
@Immutable
data class SampleTime(val day: SampleDay, val clock: LocalTime = LocalTime.NOON)
