package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable

// Invented sample data. Numbers use the fictional 555-01xx range.
@Immutable
data class Contact(val name: String, val number: String, val favorite: Boolean)

enum class CallType { Incoming, Outgoing, Missed, Screened, Blocked }

@Immutable
data class RecentCall(
    val day: String,
    val name: String,
    val type: CallType,
    val time: String,
    val note: String? = null,
    val count: Int = 1,
    val placeId: String? = null,
)

@Immutable
data class VoiceMessage(val name: String, val time: String, val length: String, val text: String, val unread: Boolean)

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
        RecentCall("Today", "Ada Okafor", CallType.Incoming, "2:14 PM", "Recorded", placeId = "office"),
        RecentCall(
            "Today",
            "(707) 555-0190",
            CallType.Screened,
            "11:02 AM",
            "Screened: delivery driver",
            placeId = "home",
        ),
        RecentCall("Today", "Likely spam", CallType.Blocked, "9:40 AM", "Blocked (212) 555-0199", placeId = "home"),
        RecentCall("Yesterday", "Mom", CallType.Outgoing, "6:31 PM", count = 2, placeId = "home"),
        RecentCall("Yesterday", "Clinic Front Desk", CallType.Missed, "3:05 PM", "Left a message", placeId = "gym"),
        RecentCall("Older", "Ben Alvarez", CallType.Outgoing, "Sat", placeId = "seattle"),
        RecentCall("Older", "Hana Sato", CallType.Incoming, "Fri", "Recorded", placeId = "home"),
    )

    val messages = listOf(
        VoiceMessage(
            "Clinic Front Desk",
            "Yesterday",
            "0:38",
            "Calling to confirm your visit on Monday at nine. Please call us back.",
            true,
        ),
        VoiceMessage("(707) 555-0190", "Today", "0:14", "I’m outside with a delivery, where should I leave it?", true),
        VoiceMessage("Gus Lindqvist", "Tue", "0:22", "No rush. Ring me when you get a minute.", false),
    )

    fun numberOf(name: String): String = contacts.firstOrNull { it.name == name }?.number ?: name
}
