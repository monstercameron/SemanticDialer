package dev.smartdialer.model

import java.time.Duration
import java.time.Instant
import java.time.LocalTime

/**
 * A daily span of local time, from [start] up to but not including [end]. It runs past midnight
 * when [end] is earlier than [start].
 */
data class TimeWindow(val start: LocalTime, val end: LocalTime) {
    init {
        require(start != end) { "A time window needs different start and end times." }
    }

    operator fun contains(time: LocalTime): Boolean =
        if (start < end) time >= start && time < end else time >= start || time < end
}

/** When a rule applies. Add a subtype for a new kind of schedule. */
sealed interface RuleSchedule {
    /** The hours the rule is limited to, or null for any time. */
    val window: TimeWindow?

    fun includes(time: LocalTime): Boolean = window?.contains(time) ?: true

    /** Any time. */
    data object Always : RuleSchedule {
        override val window: TimeWindow? = null
    }

    /** 22:00 to 07:00. */
    data object Nights : RuleSchedule {
        override val window = TimeWindow(LocalTime.of(22, 0), LocalTime.of(7, 0))
    }

    /** 09:00 to 17:00, every day: which days count as work days is not decided. */
    data object WorkHours : RuleSchedule {
        override val window = TimeWindow(LocalTime.of(9, 0), LocalTime.of(17, 0))
    }

    /** Hours the user chose. */
    data class Custom(override val window: TimeWindow) : RuleSchedule
}

/** Which calls a rule is about. */
sealed interface RuleMatch {
    /** The number starts with [prefix], such as `+1 900`. */
    data class Prefix(val prefix: String) : RuleMatch

    /**
     * The whole number fits [pattern], such as `+1 900 *` or `+44 7[4-5]?? ??????`. The syntax is
     * the rules' `NumberPattern`. Text that is not a pattern matches nothing.
     */
    data class Pattern(val pattern: String) : RuleMatch

    /** The call comes from [country]. */
    data class Country(val country: RegionCode) : RuleMatch

    /** The caller is not a contact. */
    data object NotInContacts : RuleMatch

    /** The same number already called [within] this time. */
    data class Repeat(val within: Duration = Duration.ofMinutes(5)) : RuleMatch
}

/** What to do with a call that a rule matches. */
enum class RuleAction { Block, Screen, TakeMessage, Silence, Allow }

/** One of the user's call rules. */
data class CallRule(
    val id: RuleId,
    val match: RuleMatch,
    val action: RuleAction,
    val schedule: RuleSchedule = RuleSchedule.Always,
)

/**
 * The user's blocking choices. Contacts and emergency callbacks are never blocked, whatever is
 * set here.
 */
data class BlockingConfig(
    /** Checked from first to last. */
    val rules: List<CallRule> = emptyList(),
    val blockedNumbers: List<PhoneNumber> = emptyList(),
    val blockHidden: Boolean = false,
    val warnSpam: Boolean = true,
    val blockSpam: Boolean = true,
)

/** What an imported list of numbers is for. */
enum class NumberListKind {
    Spam,
    CallerNames,

    /**
     * A do-not-call registry: numbers registered as not wanting sales calls. A match is information
     * only. It says nothing about whether a caller is spam, and never changes what happens to a call.
     */
    DoNotCall,
}

/** What is known about an imported list of numbers. */
data class NumberList(
    val kind: NumberListKind,
    /** The name of the imported file. */
    val sourceName: String,
    val importedAt: Instant,
    val entries: Int,
    /** Rows that could not be read and were skipped. */
    val rejected: Int = 0,
)
