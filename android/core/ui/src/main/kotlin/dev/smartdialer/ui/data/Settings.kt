package dev.smartdialer.ui.data

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class RuleMatch(val label: String) {
    Prefix("Number starts with"),
    Country("Country"),
    NotInContacts("Not in contacts"),
    Repeat("Repeat caller"),
    Pattern("Number pattern"),
}

enum class RuleTime(val label: String, val note: String?) {
    Any("Any time", null),
    Nights("Nights", "10 PM to 7 AM"),
    Work("Work hours", "9 AM to 5 PM"),
    Custom("Custom", "Custom hours"),
}

enum class RuleAction(val label: String, val verb: String) {
    Block("Block", "Block"),
    Screen("Screen", "Screen"),
    TakeMessage("Take message", "Take a message from"),
    Silence("Silence", "Silence"),
    Allow("Allow", "Allow"),
}

@Immutable
data class CallRule(
    val id: Int,
    val match: RuleMatch,
    /** The prefix or country, for the matches that need one. */
    val value: String,
    val time: RuleTime,
    val action: RuleAction,
) {
    val title: String
        get() {
            val subject = when (match) {
                RuleMatch.Prefix -> "prefix $value"
                RuleMatch.Country -> "calls from $value"
                RuleMatch.NotInContacts -> "unknown callers"
                RuleMatch.Repeat -> "repeat callers"
                RuleMatch.Pattern -> "numbers like $value"
            }
            // "Take a message from calls from X" would repeat itself.
            val short = if (action == RuleAction.TakeMessage) subject.removePrefix("calls from ") else subject
            return "${action.verb} $short"
        }

    val detail: String?
        get() = listOfNotNull("Twice within 5 minutes".takeIf { match == RuleMatch.Repeat }, time.note)
            .joinToString(" · ")
            .ifEmpty { null }
}

enum class UnknownCallers(val label: String) { Screen("Screen"), Ask("Ask me"), Ring("Ring") }

enum class SpamCallers(val label: String) { Screen("Screen"), HangUp("Hang up"), Ring("Ring") }

enum class Greeting { Recording, Spoken }

enum class Retention(val label: String) {
    Never("Never"),
    Month("30 days"),
    Quarter("90 days"),
    Year("1 year"),
}

val assistantVoices = listOf("On-device voice 1", "Android system voice")

/**
 * Choices made on the settings pages. They are saved, except the rule being edited and the
 * simulated statuses (Shizuku, the audio test, imports and the export and import results).
 */
class SettingsState {
    // Setup
    var shizukuRunning by mutableStateOf(false)
    var audioTested by mutableStateOf(false)

    // Spam and blocking
    var warnSpam by mutableStateOf(true)
    var blockSpam by mutableStateOf(true)
    var blockHidden by mutableStateOf(false)
    val rules = mutableStateListOf(
        CallRule(1, RuleMatch.Repeat, "", RuleTime.Any, RuleAction.Allow),
        CallRule(2, RuleMatch.Prefix, "+1 900", RuleTime.Any, RuleAction.Block),
        CallRule(3, RuleMatch.NotInContacts, "", RuleTime.Nights, RuleAction.Screen),
    )
    val blocked = mutableStateListOf("(212) 555-0199")

    /** The rule the editor changes, or a new one when null. */
    var editingRuleId by mutableStateOf<Int?>(null)

    /** The built-in contacts rule counts too. */
    val ruleCount: Int get() = rules.size + 1

    fun saveRule(rule: CallRule) {
        val index = rules.indexOfFirst { it.id == rule.id }
        if (index >= 0) rules[index] = rule else rules.add(rule)
    }

    fun nextRuleId(): Int = (rules.maxOfOrNull { it.id } ?: 0) + 1

    // Call screening
    var unknownCallers by mutableStateOf(UnknownCallers.Ask)
    var spamCallers by mutableStateOf(SpamCallers.HangUp)
    var voice by mutableStateOf(assistantVoices.first())
    var script by mutableStateOf("Hi, this call is being screened and transcribed. Who’s calling, and why?")
    var liveTranscript by mutableStateOf(true)
    var saveScreeningAudio by mutableStateOf(false)

    // Take a message
    var messageOnMissed by mutableStateOf(true)
    var messageOnDeclined by mutableStateOf(true)
    var greeting by mutableStateOf(Greeting.Recording)
    var greetingSeconds by mutableStateOf(9)
    var greetingText by mutableStateOf("")
    var contactsGreetingOn by mutableStateOf(false)
    var contactsGreeting by mutableStateOf(Greeting.Recording)
    var contactsGreetingSeconds by mutableStateOf<Int?>(null)
    var contactsGreetingText by mutableStateOf("")

    // Call recording
    var recordUnknown by mutableStateOf(true)
    var recordContacts by mutableStateOf(false)
    val recordSelected = mutableStateListOf("Ada Okafor", "Hana Sato")
    var transcribe by mutableStateOf(true)
    var summarize by mutableStateOf(true)
    var retention by mutableStateOf(Retention.Never)

    // Offline data
    var speechModelImported by mutableStateOf(false)
    var summaryModelImported by mutableStateOf(false)
    var spamListReimported by mutableStateOf(false)
    var namesImported by mutableStateOf(false)
    var includeRecordings by mutableStateOf(true)
    var exportStatus by mutableStateOf<String?>(null)
    var importStatus by mutableStateOf<String?>(null)

    // Gestures
    var flipToSilence by mutableStateOf(true)
    var pocketProtection by mutableStateOf(true)
}
