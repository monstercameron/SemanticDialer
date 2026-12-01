package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.smartdialer.model.ConsentRecord
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime

@Immutable
data class TranscriptLine(val atSeconds: Int, val fromMe: Boolean, val text: String)

data class NextStep(val text: String, val done: Boolean = false)

data class TimedNote(val atSeconds: Int, val text: String)

/** A recorded sample call and everything the user can change about it. */
class CallRecord(
    val id: String,
    val name: String,
    val startedAt: SampleTime,
    val seconds: Int,
    summary: List<String>,
    steps: List<String>,
    val lines: List<TranscriptLine>,
    val placeId: String?,
    consent: ConsentRecord?,
    tags: List<String> = emptyList(),
    /** The record keeps its own copy: Android trims old entries from its call log. */
    val number: String = SampleData.numberOf(name),
    /** The summary as first made, for "restore original". */
    val originalSummary: List<String> = summary,
) {
    val summary = mutableStateListOf<String>().apply { addAll(summary) }
    val steps = mutableStateListOf<NextStep>().apply { addAll(steps.map { NextStep(it) }) }
    var note by mutableStateOf("")
    val timedNotes = mutableStateListOf<TimedNote>()
    val highlights = mutableStateListOf<Int>()

    /** Corrected wording by line index. */
    val fixes = mutableStateMapOf<Int, String>()
    val tags = mutableStateListOf<String>().apply { addAll(tags) }

    /** Why recording was allowed, or null when the call was not recorded. */
    var consent by mutableStateOf(consent)

    val edited: Boolean get() = fixes.isNotEmpty() || summary.toList() != originalSummary

    fun lineText(index: Int): String = fixes[index] ?: lines[index].text

    fun restoreOriginal() {
        summary.clear()
        summary.addAll(originalSummary)
        fixes.clear()
    }
}

fun clock(seconds: Int): String = "%d:%02d".format(seconds / 60, seconds % 60)

class CallStore {
    private fun me(at: Int, text: String) = TranscriptLine(at, true, text)
    private fun them(at: Int, text: String) = TranscriptLine(at, false, text)
    private fun noticeGiven(atSeconds: Long) = ConsentRecord.NoticeGiven(Duration.ofSeconds(atSeconds))

    private val records = mutableStateListOf(
        CallRecord(
            "ada", "Ada Okafor", SampleTime(SampleDay.Today, LocalTime.of(14, 14)), 252,
            listOf(
                "Thursday meeting moved to 3:30 PM",
                "Room is booked until 3:00",
                "Ada wants printed copies of the draft",
            ),
            listOf(
                "Bring printouts on Thursday",
                "Ada sends the address tonight",
                "Confirm the projector with the front desk",
            ),
            listOf(
                them(2, "Hi, it’s Ada. I’m calling about Thursday."), me(9, "Sure, what changed?"),
                them(14, "The room is booked until three. Can we start at three thirty?"),
                me(27, "Three thirty works. Is it still the room on the second floor?"),
                them(36, "Same room. The projector was acting up last week, though."),
                me(48, "I’ll ask the front desk to check it before we get there."),
                them(61, "Great. Could you bring printed copies of the draft?"), me(70, "How many do you need?"),
                them(
                    76,
                    "Five should cover it. Two people are joining late.",
                ),
                me(104, "I’ll print five and one spare."),
                them(
                    131,
                    "Perfect. Parking is easier on the north side now.",
                ),
                me(158, "Good to know. Where exactly is the entrance?"),
                them(
                    179,
                    "I’ll send the address tonight with a photo of the door.",
                ),
                me(226, "Thanks, Ada. See you Thursday."),
                them(241, "See you then."),
            ),
            "office", noticeGiven(6), listOf("Work"),
        ),
        CallRecord(
            "hana", "Hana Sato", SampleTime(SampleDay.Last(DayOfWeek.FRIDAY), LocalTime.of(10, 20)), 767,
            listOf(
                "Trip dates are May 4 to May 11",
                "Shared budget of about 1,800 each",
                "Train preferred over flying for the middle leg",
            ),
            listOf("Hana books the first two nights", "Compare train passes", "Send passport expiry date"),
            listOf(
                them(
                    4,
                    "Did you get a chance to look at the dates?",
                ),
                me(22, "May fourth to the eleventh works for me."),
                them(65, "Then I’ll book the first two nights today."), me(140, "What budget are we thinking?"),
                them(
                    171,
                    "About eighteen hundred each, not counting flights.",
                ),
                me(300, "For the middle leg I’d rather take the train."),
                them(338, "Same. Can you compare the passes?"), them(520, "And send me your passport expiry date."),
                me(745, "Will do. Talk soon."),
            ),
            "home", noticeGiven(11), listOf("Trip planning"),
        ),
        CallRecord(
            "delivery", "(707) 555-0190", SampleTime(SampleDay.Last(DayOfWeek.THURSDAY), LocalTime.of(16, 2)), 65,
            listOf("Package left at the side door"), listOf("Bring the package inside"),
            listOf(
                them(1, "Hi, I have a delivery for you."),
                me(8, "I’m not home. Can you leave it somewhere safe?"),
                them(19, "There’s a side door with a covered step."),
                me(33, "That’s perfect, thank you."),
                them(52, "Done. It’s behind the planter."),
            ),
            "home", noticeGiven(1),
        ),
    )

    val calls: List<CallRecord> get() = records

    /** Notes written during or after a call for people who have no call record. */
    val looseNotes = mutableStateMapOf<String, String>()

    fun byId(id: String): CallRecord = calls.firstOrNull { it.id == id } ?: calls.first()
    fun forName(name: String): CallRecord? = calls.firstOrNull { it.name == name }

    /** Puts a saved record in place of the one with the same id. */
    fun restore(record: CallRecord) {
        val index = records.indexOfFirst { it.id == record.id }
        if (index >= 0) records[index] = record else records.add(record)
    }
}
