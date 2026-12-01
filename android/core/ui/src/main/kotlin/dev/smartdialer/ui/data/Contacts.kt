package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import dev.smartdialer.model.MessageOrigin
import java.time.DayOfWeek
import java.time.LocalTime

// Invented sample data. Numbers use the fictional 555-01xx range.
@Immutable
data class Contact(val name: String, val number: String, val favorite: Boolean)

enum class CallType { Incoming, Outgoing, Missed, Screened, Blocked }

@Immutable
data class RecentCall(
    val at: SampleTime,
    val name: String,
    val type: CallType,
    /** The call has the sample record of the person called. */
    val recorded: Boolean = false,
    /** The number of a blocked caller who has no name of their own. */
    val blockedNumber: String? = null,
    val count: Int = 1,
    val placeId: String? = null,
)

@Immutable
data class VoiceMessage(
    val name: String,
    val at: SampleTime,
    val seconds: Int,
    val text: String,
    val unread: Boolean,
    val origin: MessageOrigin,
)

private fun today(hour: Int, minute: Int) = SampleTime(SampleDay.Today, LocalTime.of(hour, minute))

private fun yesterday(hour: Int, minute: Int) = SampleTime(SampleDay.Yesterday, LocalTime.of(hour, minute))

private fun last(weekday: DayOfWeek) = SampleTime(SampleDay.Last(weekday))

object SampleData {
    val contacts = listOf(
        Contact("Ada Okafor", "(415) 555-0112", true),
        Contact("Ben Alvarez", "(415) 555-0134", true),
        Contact("Clinic Front Desk", "(628) 555-0150", false),
        Contact("Dana Whitfield", "(510) 555-0121", true),
        Contact("Eli Brandt", "(510) 555-0166", false),
        Contact("Farah Nasser", "(408) 555-0178", true),
        Contact("Gus Lindqvist", "(408) 555-0143", false),
        Contact("Hana Sato", "(650) 555-0189", true),
        Contact("Mom", "(503) 555-0107", true),
    )

    val recents = listOf(
        RecentCall(today(14, 14), "Ada Okafor", CallType.Incoming, recorded = true, placeId = "office"),
        RecentCall(today(11, 2), "(707) 555-0190", CallType.Screened, placeId = "home"),
        RecentCall(
            today(9, 40),
            "Likely spam",
            CallType.Blocked,
            blockedNumber = "(212) 555-0199",
            placeId = "home",
        ),
        RecentCall(yesterday(18, 31), "Mom", CallType.Outgoing, count = 2, placeId = "home"),
        RecentCall(yesterday(15, 5), "Clinic Front Desk", CallType.Missed, placeId = "gym"),
        RecentCall(last(DayOfWeek.SATURDAY), "Ben Alvarez", CallType.Outgoing, placeId = "seattle"),
        RecentCall(last(DayOfWeek.FRIDAY), "Hana Sato", CallType.Incoming, recorded = true, placeId = "home"),
    )

    val messages = listOf(
        VoiceMessage(
            "Clinic Front Desk",
            yesterday(15, 5),
            38,
            "Calling to confirm your visit on Monday at nine. Please call us back.",
            true,
            MessageOrigin.TakenHere,
        ),
        VoiceMessage(
            "(707) 555-0190",
            today(11, 2),
            14,
            "I’m outside with a delivery, where should I leave it?",
            true,
            MessageOrigin.Screened,
        ),
        VoiceMessage(
            "Gus Lindqvist",
            last(DayOfWeek.TUESDAY),
            22,
            "No rush. Ring me when you get a minute.",
            false,
            MessageOrigin.CarrierVoicemail,
        ),
    )

    fun numberOf(name: String): String = contacts.firstOrNull { it.name == name }?.number ?: name
}
